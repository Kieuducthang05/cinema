# Booking walkthrough

English | [Tiếng Việt](booking-walkthrough.vi.md)

An Admin creates a showtime. A verified customer holds two seats and opens checkout. Use a test mailbox that receives messages from the configured SMTP sender. Default in-memory delivery has no user-facing inbox. [Mail configuration](phase-2/C-bao-mat/van-hanh-va-kiem-thu.md)

Follow it in Swagger UI (good for a live demo) or run it as one bash script with `curl`. Either way the service must be running, for example with `docker compose up --build` from the [README](../README.md#getting-started). Log in as the Admin with the `ADMIN_EMAIL` and `ADMIN_PASSWORD` the service was started with.

## In Swagger UI

Open `/swagger-ui.html` on the running service (locally http://localhost:8080/swagger-ui.html). For each step, expand the operation, click **Try it out**, paste the body, click **Execute**, and copy the `id` you need from the response.

Swagger UI keeps one token at a time. Steps 1 to 2 use the Admin token, steps 3 to 6 the Customer token, and step 8 the Admin token again.

### 1. Admin logs in

`POST /api/auth/login`

```json
{"email": "admin@cinema.local", "password": "<ADMIN_PASSWORD>"}
```

Copy `accessToken`, click **Authorize** at the top of the page, paste it, and close the dialog. Operations with a lock icon now send it.

### 2. Admin builds the catalogue

`POST /api/cinemas` → copy `id` as `CINEMA`

```json
{"name": "Central Cinema", "address": "1 Example Street"}
```

`POST /api/cinemas/{id}/auditoriums` with `id` = `CINEMA` → copy `id` as `AUDITORIUM`. This makes 5 rows of 8 Seats: rows A to C Standard, D VIP, E Couple.

```json
{"name": "Screen 1", "rows": 5, "seatsPerRow": 8, "vipRows": ["D"], "coupleRows": ["E"]}
```

`POST /api/movies` → copy `id` as `MOVIE`

```json
{"title": "The Example", "description": "A story about cinema.", "durationMinutes": 120, "genre": "Drama",
 "ageRating": "T13", "releaseDate": "2026-05-01", "posterUrl": "https://example.com/poster.jpg"}
```

`POST /api/showtimes` → copy `id` as `SHOWTIME`. `startsAt` must be in the future. The response shows `endsAt` = start + 120 min + 15 min cleaning.

```json
{"movieId": "<MOVIE>", "auditoriumId": "<AUDITORIUM>", "startsAt": "2030-01-01T19:30:00+07:00", "basePrice": 100000}
```

### 3. A Customer registers and logs in

`POST /api/auth/register` (returns `409` if the email is already registered; just log in)

```json
{"email": "bob@example.com", "password": "password123", "fullName": "Bob"}
```

`POST /api/auth/login` with the same email and password, then **Authorize** again with the new `accessToken` (log out of the Admin token first).

Read the token from the registration email and submit `POST /api/auth/email-verification` with `{"token":"<token>"}`. Expect 204. Check `GET /api/me` for `emailVerified: true`. If a fresh token is needed, call `POST /api/me/email-verification/resend` with the customer token.

### 4. The Customer opens the seat map

`GET /api/showtimes/{id}/seats` with `id` = `SHOWTIME`. Every Seat is `AVAILABLE`, with its `label` (`A1`), `type` and `price`: Standard 100,000, VIP 120,000, Couple 210,000. Copy the `id` of `A1` and `A2`.

### 5. The Customer holds two Seats

`POST /api/bookings` → copy `id` as `BOOKING`

```json
{"showtimeId": "<SHOWTIME>", "seatIds": ["<A1 id>", "<A2 id>"]}
```

The response is `201` with `status` `PENDING`, `expiresAt` 10 minutes from now and `totalPrice` 200000. Re-open the seat map: `A1` and `A2` are now `HELD`.

### 6. The Customer pays

Call `POST /api/bookings/{id}/payment`. With the default fake provider the first call returns 201, `bookingStatus=PENDING` and `paymentStatus=PENDING`. A retry reuses the attempt (200). A successful verified callback on a live hold changes the booking to CONFIRMED and the seats to SOLD. Read the result with `GET /api/bookings/{id}/payment`.

### 7. Optional: a seat conflict

Using a second verified customer with no active hold, `POST /api/bookings` with `A2` and `A3`. The response is `409` in `application/problem+json`, listing the id of `A2` as taken. Nothing is held, not even `A3`.

### 8. Optional: cancelling the Showtime

Authorize as the Admin again, then `POST /api/showtimes/{id}/cancellation` with `id` = `SHOWTIME`:

```json
{"reason": "EQUIPMENT_FAILURE", "note": "Projector broke"}
```

The showtime and booking now read CANCELLED, and the seat map returns 409. If the gateway payment succeeded before cancellation, read `refund.status` from `GET /api/bookings/{id}/payment` to track the refund.

### If something fails

| Response | Likely cause |
|---|---|
| `401` | No token, or it expired after 1 hour: log in and **Authorize** again |
| `403` | Wrong role: catalogue writes need the Admin token, bookings the Customer token |
| `409` on `POST /showtimes` | The time overlaps another Showtime in that Auditorium: pick another `startsAt` |
| `409` on `POST /bookings` | The Customer already has a live Pending Booking: pay or `DELETE` it first |
| `409` on payment | The 10-minute Hold lapsed: book again |

## As a bash script

Paste this into a bash shell from the repository root. It needs `curl` and `jq` and covers steps 1 to 6.

```bash
set -a; source .env; set +a                  # ADMIN_EMAIL and ADMIN_PASSWORD
API=${API:-http://localhost:8080/api}
read -r -p "Test mailbox address: " CUSTOMER_EMAIL
credentials=$(jq -n --arg email "$CUSTOMER_EMAIL" '{email:$email,password:"password123",fullName:"Bob"}')
JSON='Content-Type: application/json'

# 1. Admin logs in
ADMIN=$(jq -n --arg email "$ADMIN_EMAIL" --arg password "$ADMIN_PASSWORD" '{email: $email, password: $password}' |
  curl -s -X POST $API/auth/login -H "$JSON" -d @- | jq -r .accessToken)

# 2. Admin creates a cinema, an auditorium (5 rows x 8 seats), a movie and a showtime
CINEMA=$(curl -s -X POST $API/cinemas -H "$JSON" -H "Authorization: Bearer $ADMIN" \
  -d '{"name":"Central Cinema","address":"1 Example Street"}' | jq -r .id)

AUDITORIUM=$(curl -s -X POST $API/cinemas/$CINEMA/auditoriums -H "$JSON" -H "Authorization: Bearer $ADMIN" \
  -d '{"name":"Screen 1","rows":5,"seatsPerRow":8,"vipRows":["D"],"coupleRows":["E"]}' | jq -r .id)

MOVIE=$(curl -s -X POST $API/movies -H "$JSON" -H "Authorization: Bearer $ADMIN" \
  -d '{"title":"The Example","description":"A story about cinema.","durationMinutes":120,"genre":"Drama",
       "ageRating":"T13","releaseDate":"2026-05-01","posterUrl":"https://example.com/poster.jpg"}' | jq -r .id)

# startsAt must be in the future
SHOWTIME=$(curl -s -X POST $API/showtimes -H "$JSON" -H "Authorization: Bearer $ADMIN" \
  -d "{\"movieId\":\"$MOVIE\",\"auditoriumId\":\"$AUDITORIUM\",\"startsAt\":\"2030-01-01T19:30:00+07:00\",\"basePrice\":100000}" |
  jq -r .id)

# 3. A customer registers and logs in (on a second run, registering returns 409 and the rest still works)
curl -s -X POST $API/auth/register -H "$JSON" \
  -d "$credentials" | jq -c .
CUSTOMER=$(curl -s -X POST $API/auth/login -H "$JSON" \
  -d "$(jq 'del(.fullName)' <<< "$credentials")" | jq -r .accessToken)

if ! curl -fsS "$API/me" -H "Authorization: Bearer $CUSTOMER" | jq -e '.emailVerified' >/dev/null; then
  curl -fsS -X POST "$API/me/email-verification/resend" -H "Authorization: Bearer $CUSTOMER" || exit 1
  read -r -p "Token from the latest verification email: " mail_token
  jq -n --arg token "$mail_token" '{token:$token}' |
    curl -fsS -X POST "$API/auth/email-verification" -H "$JSON" -d @- || exit 1
fi

# 4-5. The customer picks two available seats and holds them for 10 minutes
SEATS=$(curl -s $API/showtimes/$SHOWTIME/seats | jq -c '[.[] | select(.status == "AVAILABLE") | .id][:2]')
BOOKING=$(curl -s -X POST $API/bookings -H "$JSON" -H "Authorization: Bearer $CUSTOMER" \
  -d "{\"showtimeId\":\"$SHOWTIME\",\"seatIds\":$SEATS}" | jq -r .id)

# 6. Checkout
curl -fsS -X POST "$API/bookings/$BOOKING/payment" -H "Authorization: Bearer $CUSTOMER" |
  jq '{bookingStatus, paymentStatus, amount, attemptId}'
curl -fsS "$API/bookings/$BOOKING/payment" -H "Authorization: Bearer $CUSTOMER" |
  jq '{bookingStatus, paymentStatus, refund}'
```

With the fake provider, the example ends with a pending checkout for 200000 VND. To run the complete verification, signed callback, cancellation and refund scenario against disposable PostgreSQL, run

```bash
./mvnw '-Dtest=Phase2CSecurityAcceptanceTest#integratedVerifiedHoldCheckoutWebhookCancellationAndRefundPreserveQuotaHistory' test
```
