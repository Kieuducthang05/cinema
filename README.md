# Cinema Booking API

English | [Tiếng Việt](README.vi.md)

[![CI](https://github.com/Kieuducthang05/cinema/actions/workflows/ci.yml/badge.svg)](https://github.com/Kieuducthang05/cinema/actions/workflows/ci.yml)
[![OpenAPI 3.1](https://img.shields.io/badge/OpenAPI-3.1-6BA539?logo=openapiinitiative&logoColor=white)](docs/openapi.json)

A REST API for a cinema chain, built for the Software Architecture course at VNU University of Engineering and Technology (UET). Admins manage the catalogue and showtimes. Customers browse live seat maps, hold seats and pay for tickets.

## Table of contents

[Features](#features) · [Getting started](#getting-started) · [Booking lifecycle](#booking-lifecycle) · [API overview](#api-overview) · [Domain model](#domain-model) · [Architecture](#architecture) · [Testing and CI](#testing-and-ci) · [Performance](#performance) · [Known limitations](#known-limitations) · [Documentation](#documentation) · [License](#license)

## Features

- **Catalogue.** Manage cinemas, auditoriums, movies and showtimes. Each screening includes 15 minutes for cleaning. Screenings in one auditorium cannot overlap.
- **Seats.** Filter by movie, cinema and date. The service caches each auditorium’s layout and reads prices and availability for the selected showtime.
- **Booking.** A customer with a verified email may hold 1–8 seats for 10 minutes. The default limit is one active hold and three successful holds in any 30 minutes.
- **Access.** JWT authentication protects customer and admin operations. Login, verification resends and new booking requests have separate rate limits.
- **Payments.** Local checkout uses a simulator by default. SePay Sandbox supports QR checkout, signed webhooks, reconciliation and refunds after showtime cancellation.

## Getting started

Install Docker with Compose. From a fresh clone, copy the environment template.

```bash
git clone https://github.com/Kieuducthang05/cinema.git
cd cinema
cp .env.example .env
```

Set `DB_PASSWORD`, `ADMIN_PASSWORD` and `JWT_SECRET` in `.env`. To receive verification emails locally, add these settings to `.env` and start the Mailpit service with the app.

```dotenv
APP_EMAIL_DELIVERY=smtp
SMTP_HOST=mailpit
SMTP_PORT=1025
SMTP_AUTH=false
SMTP_STARTTLS=false
```

```bash
docker compose --profile dev-mail up --build
```

Register a customer in [Swagger UI](http://localhost:8080/swagger-ui.html). Open [Mailpit](http://localhost:8025), then send `{"token":"..."}` to `POST /api/auth/email-verification`. After `204`, log in or reuse your existing JWT to book seats.

[Health check](http://localhost:8080/actuator/health) · [OpenAPI](http://localhost:8080/v3/api-docs) · [Development guide](docs/development.md)

## Booking lifecycle

Opening checkout leaves the booking `PENDING`. A verified payment confirms the booking only if the hold is still valid, the showtime is scheduled and has not started, and the booking still holds every seat.

```mermaid
stateDiagram-v2
    [*] --> PENDING: Seats held
    PENDING --> CONFIRMED: Payment verified while eligible
    PENDING --> EXPIRED: Hold expires
    PENDING --> CANCELLED: Customer releases or showtime cancelled
    CONFIRMED --> CANCELLED: Showtime cancelled for gateway booking
    CONFIRMED --> REFUNDED: Showtime cancelled for legacy booking
```

<details>
<summary>Payment attempts and refund states</summary>

`POST /api/bookings/{id}/payment` returns `201` for a new attempt and `200` when it reuses one. A signed webhook or reconciliation can confirm the payment. Use `GET /api/bookings/{id}/payment` to check the booking, payment and refund together.

| Payment status | Effect on the booking |
|---|---|
| `CREATED`, `PENDING`, `UNKNOWN` | The result is unresolved. Repeating checkout reuses the attempt and does not extend the hold. |
| `FAILED`, `EXPIRED` | The customer may try again while the booking is still payable. |
| `SUCCEEDED` | Confirm an eligible booking. If payment arrives too late or after cancellation, request a full refund without reclaiming seats. |

### Refunds after cancellation

When an admin cancels a paid gateway booking by cancelling the showtime, the booking becomes `CANCELLED` and seats are released. The payment remains `SUCCEEDED`. The refund request has its own lifecycle.

```mermaid
stateDiagram-v2
    [*] --> REQUESTED
    REQUESTED --> PROCESSING: Worker claims refund
    PROCESSING --> REQUESTED: Retry or check again
    PROCESSING --> SUCCEEDED: Refund confirmed
    PROCESSING --> FAILED: Terminal failure
```

After a successful refund, the booking remains `CANCELLED`. The booking status `REFUNDED` applies only to legacy simulated bookings.

</details>

### Seat prices

Each booking item keeps the price at the time of booking.

| Seat type | Price |
|---|---|
| Standard | base price |
| VIP | base price + 20,000 VND |
| Couple | 2 × base price + 10,000 VND |

[Booking walkthrough](docs/booking-walkthrough.md)

## API overview

All paths start with `/api`. Send `Authorization: Bearer <token>` after login. Tokens expire after one hour.

| Resource | Endpoint | Access |
|---|---|---|
| **Auth** | `POST /auth/register` | Public |
| | `POST /auth/login` | Public |
| | `POST /auth/email-verification` | Public |
| | `POST /me/email-verification/resend` | Customer |
| | `GET /me` | Authenticated |
| **Cinemas** | `GET /cinemas`, `GET /cinemas/{id}` | Public |
| | `POST /cinemas`, `PUT /cinemas/{id}`, `DELETE /cinemas/{id}` | Admin |
| **Auditoriums** | `GET /cinemas/{id}/auditoriums`, `GET /auditoriums/{id}` | Public |
| | `POST /cinemas/{id}/auditoriums`, `DELETE /auditoriums/{id}` | Admin |
| **Movies** | `GET /movies`, `GET /movies/{id}` | Public |
| | `POST /movies`, `PUT /movies/{id}`, `DELETE /movies/{id}` | Admin |
| **Showtimes** | `GET /showtimes?date=&cinemaId=&movieId=` | Public |
| | `GET /showtimes/{id}`, `GET /showtimes/{id}/seats` | Public |
| | `POST /showtimes`, `DELETE /showtimes/{id}` | Admin |
| | `POST /showtimes/{id}/cancellation` | Admin |
| **Bookings** | `GET /bookings`, `GET /bookings/{id}` | Customer |
| | `POST /bookings` | Customer with verified email |
| | `DELETE /bookings/{id}` | Customer |
| | `POST /bookings/{id}/payment`, `GET /bookings/{id}/payment` | Customer |
| | `GET /bookings/{id}/payment/qr` | Pending booking owner · PNG |
| | `POST /payments/webhook/{provider}` | SePay API v2 / fake · HMAC-SHA256 |

<details>
<summary>HTTP errors and data formats</summary>

Errors use [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) Problem Details.

| Status | Meaning |
|---|---|
| `400` | Invalid request body or parameters |
| `401` | Missing, invalid or expired token |
| `403` | Missing role or unverified email when placing a hold (`EMAIL_NOT_VERIFIED`) |
| `404` | Resource not found (including another customer's booking) |
| `409` | Business rule violation, e.g. seat already taken, overlapping showtime, hold expired |
| `429` | Request limit or hold quota exceeded. See the `Retry-After` header. |
| `503` | Security counter store unavailable (`SECURITY_STORE_UNAVAILABLE`) |

Money is an integer amount in VND. Timestamps are ISO-8601 with an offset. The service runs on `Asia/Ho_Chi_Minh`, and `?date=` covers that calendar day in Vietnam time.

</details>

## Domain model

A booking keeps two records for each seat. `booking_item` preserves the seat and its price even after cancellation. `booked_seat` tracks occupancy for a showtime. Releasing a seat removes only its occupancy record.

```mermaid
erDiagram
    CINEMA ||--o{ AUDITORIUM : "contains"
    AUDITORIUM ||--|{ SEAT : "has"
    AUDITORIUM ||--o{ SHOWTIME : "hosts"
    MOVIE ||--o{ SHOWTIME : "screens in"
    SHOWTIME ||--o{ BOOKING : "receives"
    ACCOUNT ||--o{ BOOKING : "places"
    BOOKING ||--|{ BOOKING_ITEM : "preserves"
    SEAT ||--o{ BOOKING_ITEM : "appears in"
    BOOKING ||--o{ BOOKED_SEAT : "occupies"
    SEAT ||--o{ BOOKED_SEAT : "allocated as"
    BOOKING {
        string status
        timestamptz expires_at
        string payment_source
    }
    BOOKING_ITEM {
        uuid seat_id
        bigint price
    }
```

<details>
<summary>Account verification and hold quota</summary>

An account has at most one verification token. The mail worker sends queued verification messages. Each successful hold adds a `hold_created` record that still counts after the customer releases the seats.

```mermaid
erDiagram
    ACCOUNT ||--o| EMAIL_VERIFICATION_TOKEN : "verifies with"
    ACCOUNT ||--o{ VERIFICATION_OUTBOX : "receives"
    ACCOUNT ||--o{ HOLD_CREATED : "counts toward quota"
    ACCOUNT {
        timestamptz email_verified_at
    }
```

</details>

<details>
<summary>Payments and refunds</summary>

A booking can have several payment attempts. Each attempt can have at most one refund request. The system records each provider event once and can retain unmatched events for review.

```mermaid
erDiagram
    BOOKING ||--o{ PAYMENT_ATTEMPT : "starts"
    PAYMENT_ATTEMPT |o--o{ PAYMENT_EVENT : "matched to"
    PAYMENT_ATTEMPT ||--o| REFUND_REQUEST : "may require"
    BOOKING ||--o{ REFUND_REQUEST : "references"
    PAYMENT_ATTEMPT {
        string provider
        string merchant_reference
        bigint amount
        string status
    }
    PAYMENT_EVENT {
        string event_id
        string processing_outcome
    }
    REFUND_REQUEST {
        string reason
        string status
        int attempt_count
    }
```

</details>

- `booked_seat` has `UNIQUE(showtime_id, seat_id)`, so a seat is booked at most once per showtime.
- A partial unique index allows one `PENDING` booking per customer.
- An exclusion constraint rejects overlapping showtimes in the same auditorium, ignoring cancelled ones.

[`GLOSSARY.md`](GLOSSARY.md) defines each term (Hold, Pending, Refunded and the rest).

## Architecture

The application runs as a single Spring Boot service. The business layer uses plain Java and owns its repository interfaces. ArchUnit checks these dependencies.

```mermaid
flowchart LR
    client([HTTP client]) --> api
    subgraph app [Cinema service]
        api["<b>api</b><br/>controllers, DTOs,<br/>error mapping"]
        business["<b>business</b><br/>domain models, services,<br/>repository interfaces"]
        persistence["<b>persistence</b><br/>JPA entities, Spring Data,<br/>repository adapters"]
        config["<b>config</b><br/>security, wiring, OpenAPI"]
        api --> business
        persistence -- implements --> business
        config -.-> api & business & persistence
    end
    persistence --> db[(PostgreSQL)]
```

<details>
<summary>How concurrent seat requests are resolved</summary>

```mermaid
sequenceDiagram
    actor A as Customer A
    actor B as Customer B
    participant S as Cinema service
    participant DB as PostgreSQL
    A->>S: POST /bookings (Seat A2)
    B->>S: POST /bookings (Seat A2)
    S->>DB: tx A: Showtime FOR SHARE, own account FOR UPDATE
    S->>DB: tx B: Showtime FOR SHARE, own account FOR UPDATE
    Note over DB: expire lapsed holds and check A2 in each transaction
    S->>DB: tx A: insert Booking + booked_seat(A2)
    S->>DB: tx B: insert Booking + booked_seat(A2)
    Note over DB: tx B waits on UNIQUE(showtime_id, seat_id)
    DB-->>S: tx A commits
    S-->>A: 201 Pending, Hold for 10 min
    DB-->>S: tx B: unique violation, rolled back
    S->>DB: read occupied Seats
    S-->>B: 409 Problem Details, seatIds: [A2]
    Note over S,DB: a transaction that loses a deadlock<br/>is retried once, then gets a 409 asking to retry
```

</details>

<details>
<summary>Technology stack</summary>

| Area | Technology |
|---|---|
| Language & runtime | Java 21 |
| Framework | Spring Boot 4.1 (Web MVC, Validation, Actuator) |
| Security | Spring Security 7, OAuth2 Resource Server (HS256 JWT), BCrypt |
| Persistence | Spring Data JPA / Hibernate 7, PostgreSQL 17, Flyway |
| API documentation | springdoc-openapi, Swagger UI |
| Testing | JUnit 6, Testcontainers, ArchUnit |
| Build & delivery | Maven Wrapper, Docker, GitHub Actions, GHCR |
| Load testing | k6 |
| Payments and email | Local simulator, SePay Sandbox, optional Redis, SMTP and Mailpit |

</details>

## Testing and CI

Run `./mvnw verify` or `.\mvnw.cmd verify` on Windows with Java 21 and Docker running. Tests cover business rules, PostgreSQL integration through Testcontainers, layer boundaries and the OpenAPI contract.

[GitHub Actions](.github/workflows/ci.yml) checks pull requests and pushes to `main`. On a successful push to `main`, the image job publishes to GHCR. Documentation-only changes skip this workflow.

## Performance

Each Kaggle notebook runs Phase 1 (`9358af1`) and one candidate on the same machine. Compare each build with its own baseline. Both runs cover `browse`, `book`, `contention` and `race`.

| Comparison | Scope | Results |
|---|---|---|
| Phase 1 vs A only (`44d86f1`) | Seat lookup and layout caching. Both builds use the same two-request simulated checkout. | [Chart](docs/loadtest/a-only/comparison.svg) · [Report (VI)](docs/loadtest/a-only/comparison.vi.md) |
| Phase 1 vs integrated A+B+C (`1abd201`) | Four-request checkout with a simulated gateway and signed webhook. Rate limits and hold quotas disabled. | [Chart](docs/loadtest/pair/comparison.svg) · [Report (VI)](docs/loadtest/pair/comparison.vi.md) |

Throughput uses 12 concurrent users. HTTP p95, SQL calls per workflow and HTTP errors use a target of 100 workflows/s. Expected `409` responses count as completed attempts. The charts show successful holds and dropped starts separately.

<details>
<summary>View chart · Phase 1 vs A only</summary>

![Phase 1 vs A only](docs/loadtest/a-only/comparison.svg)

</details>

<details>
<summary>View chart · Phase 1 vs integrated A+B+C</summary>

![Phase 1 vs integrated A+B+C](docs/loadtest/pair/comparison.svg)

</details>

## Known limitations

- Access tokens remain valid until expiry. There is no logout or token revocation endpoint.
- Users behind a shared proxy can share an IP limit. Check the deployment topology before setting limits.
- The catalogue and booking lists do not support pagination.

## Documentation

- [Booking walkthrough](docs/booking-walkthrough.md)
- [Configuration and development](docs/development.md)
- [Domain glossary](GLOSSARY.md)
- [Architecture decisions](docs/adr/)
- [Load test scenarios](loadtest/README.md)
- [Phase 2 documentation](docs/phase-2/README.md)

## License

Released under the [MIT License](LICENSE).
