# Cinema Booking API

[English](README.md) | Tiếng Việt

[![CI](https://github.com/Kieuducthang05/cinema/actions/workflows/ci.yml/badge.svg)](https://github.com/Kieuducthang05/cinema/actions/workflows/ci.yml)
[![OpenAPI 3.1](https://img.shields.io/badge/OpenAPI-3.1-6BA539?logo=openapiinitiative&logoColor=white)](docs/openapi.json)

API REST cho chuỗi rạp chiếu phim, thuộc đồ án học phần Kiến trúc phần mềm tại Trường Đại học Công nghệ, ĐHQGHN (UET). Quản trị viên quản lý danh mục và lịch chiếu. Khách hàng xem sơ đồ ghế, giữ chỗ và thanh toán vé.

## Mục lục

[Tính năng](#tính-năng) · [Bắt đầu](#bắt-đầu) · [Vòng đời đơn đặt vé](#vòng-đời-đơn-đặt-vé) · [Tổng quan API](#tổng-quan-api) · [Mô hình miền](#mô-hình-miền) · [Kiến trúc](#kiến-trúc) · [Kiểm thử và CI](#kiểm-thử-và-ci) · [Hiệu năng](#hiệu-năng) · [Hạn chế hiện tại](#hạn-chế-hiện-tại) · [Tài liệu](#tài-liệu) · [Giấy phép](#giấy-phép)

## Tính năng

- **Danh mục.** Quản trị viên quản lý rạp, phòng, phim và suất chiếu. Lịch chiếu trong một phòng không được chồng giờ, kể cả 15 phút dọn phòng sau mỗi suất.
- **Sơ đồ ghế.** Khách lọc theo phim, rạp và ngày. Hệ thống lưu sơ đồ tĩnh theo phòng, còn giá và tình trạng ghế được xác định theo suất.
- **Đặt vé.** Khách đã xác minh email có thể giữ 1–8 ghế trong 10 phút. Mặc định mỗi khách chỉ có một đơn đang giữ ghế và tối đa 3 lần giữ thành công trong 30 phút gần nhất.
- **Quyền truy cập.** API dùng JWT để xác thực và phân quyền. Đăng nhập, gửi lại mã xác minh và tạo đơn có giới hạn yêu cầu riêng.
- **Thanh toán.** Mặc định hệ thống dùng cổng giả lập. SePay Sandbox hỗ trợ thanh toán QR, webhook có chữ ký, đối soát và hoàn tiền khi hủy suất.

## Bắt đầu

Cần Docker và Docker Compose. Sau khi tải mã nguồn, tạo tệp cấu hình từ mẫu.

```bash
git clone https://github.com/Kieuducthang05/cinema.git
cd cinema
cp .env.example .env
```

Đặt `DB_PASSWORD`, `ADMIN_PASSWORD` và `JWT_SECRET` trong `.env`. Để nhận mã xác minh trên máy, thêm các biến sau vào `.env` rồi khởi động Mailpit cùng ứng dụng.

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

Đăng ký tài khoản khách trong [Swagger UI](http://localhost:8080/swagger-ui.html). Mở [Mailpit](http://localhost:8025) để lấy mã rồi gửi `{"token":"..."}` tới `POST /api/auth/email-verification`. Sau khi nhận `204`, đăng nhập hoặc dùng lại JWT hiện tại để đặt vé.

[Kiểm tra dịch vụ](http://localhost:8080/actuator/health) · [OpenAPI](http://localhost:8080/v3/api-docs) · [Hướng dẫn phát triển](docs/development.vi.md)

## Vòng đời đơn đặt vé

Mở trang thanh toán vẫn giữ đơn ở trạng thái `PENDING`. Hệ thống chỉ xác nhận vé khi đã ghi nhận tiền, đơn còn hạn và giữ đủ ghế, suất chiếu chưa bắt đầu và chưa bị hủy.

```mermaid
stateDiagram-v2
    [*] --> PENDING: Giữ ghế thành công
    PENDING --> CONFIRMED: Đã thu và còn đủ điều kiện
    PENDING --> EXPIRED: Hết hạn giữ ghế
    PENDING --> CANCELLED: Khách bỏ đơn hoặc quản trị viên hủy suất
    CONFIRMED --> CANCELLED: Hủy suất với đơn qua cổng
    CONFIRMED --> REFUNDED: Hủy suất với đơn giả lập cũ
```

<details>
<summary>Trạng thái giao dịch và vòng đời hoàn tiền</summary>

`POST /api/bookings/{id}/payment` trả `201` khi tạo giao dịch mới và `200` khi dùng lại giao dịch cũ. Hệ thống xác định kết quả qua webhook có chữ ký hoặc đối soát. Dùng `GET /api/bookings/{id}/payment` để xem cùng lúc trạng thái đơn, thanh toán và hoàn tiền.

| Trạng thái thanh toán | Ảnh hưởng đến đơn |
|---|---|
| `CREATED`, `PENDING`, `UNKNOWN` | Chưa có kết quả cuối cùng. Gọi lại vẫn dùng giao dịch cũ và không gia hạn giữ ghế. |
| `FAILED`, `EXPIRED` | Khách có thể thử lại nếu đơn vẫn đủ điều kiện thanh toán. |
| `SUCCEEDED` | Xác nhận đơn đủ điều kiện. Nếu ghi nhận tiền quá muộn hoặc sau khi hủy, hệ thống yêu cầu hoàn đủ tiền và không lấy lại ghế. |

### Hoàn tiền khi hủy suất

Khi quản trị viên hủy suất, đơn đã thanh toán qua cổng chuyển sang `CANCELLED` và ghế được nhả. Giao dịch thu vẫn là `SUCCEEDED`. Yêu cầu hoàn tiền có vòng đời riêng.

```mermaid
stateDiagram-v2
    [*] --> REQUESTED
    REQUESTED --> PROCESSING: Tác vụ nền nhận xử lý
    PROCESSING --> REQUESTED: Thử lại hoặc đối soát tiếp
    PROCESSING --> SUCCEEDED: Cổng xác nhận hoàn tiền
    PROCESSING --> FAILED: Không thể tiếp tục
```

Khi hoàn tiền thành công, đơn vẫn là `CANCELLED`. Trạng thái đơn `REFUNDED` chỉ dùng cho đơn cũ thanh toán giả lập.

</details>

### Giá ghế

Mỗi ghế trong đơn giữ nguyên giá tại thời điểm đặt.

| Loại ghế | Giá |
|---|---|
| Standard | giá gốc |
| VIP | giá gốc + 20.000 VND |
| Couple | 2 × giá gốc + 10.000 VND |

[Hướng dẫn đặt vé](docs/booking-walkthrough.vi.md)

## Tổng quan API

Các đường dẫn có tiền tố `/api`. Sau khi đăng nhập, gửi `Authorization: Bearer <token>`. Token có hiệu lực một giờ.

| Tài nguyên | Endpoint | Quyền truy cập |
|---|---|---|
| **Tài khoản** | `POST /auth/register` | Công khai |
| | `POST /auth/login` | Công khai |
| | `POST /auth/email-verification` | Công khai |
| | `POST /me/email-verification/resend` | Khách hàng |
| | `GET /me` | Đã đăng nhập |
| **Rạp** | `GET /cinemas`, `GET /cinemas/{id}` | Công khai |
| | `POST /cinemas`, `PUT /cinemas/{id}`, `DELETE /cinemas/{id}` | Quản trị viên |
| **Phòng chiếu** | `GET /cinemas/{id}/auditoriums`, `GET /auditoriums/{id}` | Công khai |
| | `POST /cinemas/{id}/auditoriums`, `DELETE /auditoriums/{id}` | Quản trị viên |
| **Phim** | `GET /movies`, `GET /movies/{id}` | Công khai |
| | `POST /movies`, `PUT /movies/{id}`, `DELETE /movies/{id}` | Quản trị viên |
| **Suất chiếu** | `GET /showtimes?date=&cinemaId=&movieId=` | Công khai |
| | `GET /showtimes/{id}`, `GET /showtimes/{id}/seats` | Công khai |
| | `POST /showtimes`, `DELETE /showtimes/{id}` | Quản trị viên |
| | `POST /showtimes/{id}/cancellation` | Quản trị viên |
| **Đặt vé** | `GET /bookings`, `GET /bookings/{id}` | Khách hàng |
| | `POST /bookings` | Khách hàng đã xác minh email |
| | `DELETE /bookings/{id}` | Khách hàng |
| | `POST /bookings/{id}/payment`, `GET /bookings/{id}/payment` | Khách hàng |
| | `GET /bookings/{id}/payment/qr` | Chủ đơn đang chờ thanh toán · PNG |
| | `POST /payments/webhook/{provider}` | SePay API v2 / fake · HMAC-SHA256 |

<details>
<summary>Mã lỗi HTTP và định dạng dữ liệu</summary>

Lỗi có định dạng Problem Details theo [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457).

| Status | Ý nghĩa |
|---|---|
| `400` | Body hoặc tham số của request không hợp lệ |
| `401` | Thiếu token, token sai hoặc đã hết hạn |
| `403` | Thiếu quyền hoặc chưa xác minh email khi giữ ghế (`EMAIL_NOT_VERIFIED`) |
| `404` | Không tìm thấy tài nguyên (kể cả đơn đặt vé của khách hàng khác) |
| `409` | Vi phạm quy tắc nghiệp vụ, ví dụ ghế đã có người lấy, suất chiếu chồng giờ, Hold đã hết hạn |
| `429` | Vượt giới hạn request hoặc quota giữ ghế. Xem header `Retry-After`. |
| `503` | Không truy cập được kho bộ đếm giới hạn yêu cầu (`SECURITY_STORE_UNAVAILABLE`) |

Tiền là số nguyên tính bằng VND. Thời gian theo ISO-8601 có offset. Service chạy theo múi giờ `Asia/Ho_Chi_Minh`, và `?date=` lấy trọn ngày đó theo giờ Việt Nam.

</details>

## Mô hình miền

Mỗi ghế trong đơn có hai bản ghi. `booking_item` lưu ghế và giá lúc đặt, kể cả sau khi hủy. `booked_seat` ghi nhận ghế đang bị chiếm trong suất chiếu. Khi nhả ghế, hệ thống chỉ xóa bản ghi chiếm chỗ.

```mermaid
erDiagram
    CINEMA ||--o{ AUDITORIUM : "gồm"
    AUDITORIUM ||--|{ SEAT : "có"
    AUDITORIUM ||--o{ SHOWTIME : "tổ chức"
    MOVIE ||--o{ SHOWTIME : "được chiếu"
    SHOWTIME ||--o{ BOOKING : "nhận đơn"
    ACCOUNT ||--o{ BOOKING : "đặt vé"
    BOOKING ||--|{ BOOKING_ITEM : "lưu chi tiết"
    SEAT ||--o{ BOOKING_ITEM : "có trong"
    BOOKING ||--o{ BOOKED_SEAT : "chiếm chỗ"
    SEAT ||--o{ BOOKED_SEAT : "được giữ"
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
<summary>Xác minh tài khoản và hạn mức giữ ghế</summary>

Mỗi tài khoản có tối đa một mã xác minh. Tác vụ nền gửi thư từ `verification_outbox`. Mỗi lần giữ ghế thành công thêm một bản ghi `hold_created`. Khi khách bỏ đơn, lượt này vẫn được tính vào hạn mức.

```mermaid
erDiagram
    ACCOUNT ||--o| EMAIL_VERIFICATION_TOKEN : "xác minh bằng"
    ACCOUNT ||--o{ VERIFICATION_OUTBOX : "nhận thư"
    ACCOUNT ||--o{ HOLD_CREATED : "tính hạn mức"
    ACCOUNT {
        timestamptz email_verified_at
    }
```

</details>

<details>
<summary>Thanh toán và hoàn tiền</summary>

Một đơn có thể có nhiều lần thử thanh toán. Mỗi lần thử có tối đa một yêu cầu hoàn tiền. Hệ thống ghi nhận mỗi sự kiện của cổng một lần và lưu được cả sự kiện chưa khớp giao dịch để kiểm tra.

```mermaid
erDiagram
    BOOKING ||--o{ PAYMENT_ATTEMPT : "khởi tạo"
    PAYMENT_ATTEMPT |o--o{ PAYMENT_EVENT : "đối chiếu"
    PAYMENT_ATTEMPT ||--o| REFUND_REQUEST : "có thể cần"
    BOOKING ||--o{ REFUND_REQUEST : "liên quan"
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

- `booked_seat` có `UNIQUE(showtime_id, seat_id)`, nên trong một suất chiếu mỗi ghế chỉ được đặt tối đa một lần.
- Chỉ mục duy nhất có điều kiện chỉ cho phép mỗi khách hàng có một đơn `PENDING`.
- Ràng buộc loại trừ chặn các suất chiếu chồng giờ trong cùng một phòng chiếu, không tính các suất đã bị hủy.

[`GLOSSARY.vi.md`](GLOSSARY.vi.md) định nghĩa từng thuật ngữ (Hold, Pending, Refunded và các thuật ngữ khác).

## Kiến trúc

Ứng dụng chạy dưới dạng một dịch vụ Spring Boot. Tầng nghiệp vụ dùng Java thuần và định nghĩa các giao diện truy cập dữ liệu. ArchUnit kiểm tra quy tắc phụ thuộc giữa các tầng.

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
<summary>Cách xử lý hai khách cùng đặt một ghế</summary>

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
<summary>Công nghệ sử dụng</summary>

| Mảng | Công nghệ |
|---|---|
| Ngôn ngữ và runtime | Java 21 |
| Framework | Spring Boot 4.1 (Web MVC, Validation, Actuator) |
| Bảo mật | Spring Security 7, OAuth2 Resource Server (HS256 JWT), BCrypt |
| Persistence | Spring Data JPA / Hibernate 7, PostgreSQL 17, Flyway |
| Tài liệu API | springdoc-openapi, Swagger UI |
| Kiểm thử | JUnit 6, Testcontainers, ArchUnit |
| Build và phân phối | Maven Wrapper, Docker, GitHub Actions, GHCR |
| Load test | k6 |
| Thanh toán và email | Cổng giả lập, SePay Sandbox, Redis tùy chọn, SMTP và Mailpit |

</details>

## Kiểm thử và CI

Chạy `./mvnw verify` hoặc `.\mvnw.cmd verify` trên Windows với Java 21 và Docker đang chạy. Bộ kiểm thử bao gồm quy tắc nghiệp vụ, tích hợp PostgreSQL qua Testcontainers, phân lớp và hợp đồng OpenAPI.

[GitHub Actions](.github/workflows/ci.yml) kiểm tra pull request và các lần push lên `main`. Khi bản build trên `main` đạt, hệ thống đưa Docker image lên GHCR. Thay đổi chỉ liên quan đến tài liệu sẽ bỏ qua quy trình này.

## Hiệu năng

Mỗi notebook Kaggle chạy Phase 1 (`9358af1`) và một bản cần đo trên cùng máy. Mỗi cặp có số liệu gốc riêng cho bốn kịch bản `browse`, `book`, `contention` và `race`.

| So sánh | Phạm vi | Kết quả |
|---|---|---|
| Phase 1 và phần A độc lập (`44d86f1`) | Tối ưu truy vấn và lưu sơ đồ ghế vào bộ nhớ đệm. Cả hai bản dùng 2 yêu cầu HTTP để giữ ghế và thanh toán giả lập. | [Biểu đồ](docs/loadtest/a-only/comparison.vi.svg) · [Báo cáo](docs/loadtest/a-only/comparison.vi.md) |
| Phase 1 và bản tích hợp A+B+C (`1abd201`) | Bản tích hợp dùng 4 yêu cầu HTTP, cổng giả lập và webhook có chữ ký. Đã tắt giới hạn yêu cầu và hạn mức giữ ghế khi đo. | [Biểu đồ](docs/loadtest/pair/comparison.vi.svg) · [Báo cáo](docs/loadtest/pair/comparison.vi.md) |

Thông lượng đo với 12 người dùng đồng thời. P95 HTTP, số lệnh SQL mỗi luồng và tỷ lệ lỗi đo ở mục tiêu 100 luồng/giây. Phản hồi `409` hợp lệ được tính là lượt thử đã xử lý. Biểu đồ ghi riêng số lượt giữ thành công và lượt k6 bỏ qua.

<details>
<summary>Xem biểu đồ · Phase 1 và phần A độc lập</summary>

![Phase 1 và phần A độc lập](docs/loadtest/a-only/comparison.vi.svg)

</details>

<details>
<summary>Xem biểu đồ · Phase 1 và bản tích hợp A+B+C</summary>

![Phase 1 và bản tích hợp A+B+C](docs/loadtest/pair/comparison.vi.svg)

</details>

## Hạn chế hiện tại

- Token truy cập có hiệu lực đến khi hết hạn. API chưa hỗ trợ đăng xuất hoặc thu hồi token.
- Khách qua cùng proxy có thể dùng chung hạn mức IP. Cần kiểm tra cấu hình mạng khi chọn ngưỡng.
- Danh sách phim, rạp và đơn đặt vé chưa hỗ trợ phân trang.

## Tài liệu

- [Hướng dẫn đặt vé](docs/booking-walkthrough.vi.md)
- [Cấu hình và phát triển](docs/development.vi.md)
- [Thuật ngữ nghiệp vụ](GLOSSARY.vi.md)
- [Quyết định kiến trúc](docs/adr/)
- [Kịch bản kiểm thử tải](loadtest/README.vi.md)
- [Tài liệu Phase 2](docs/phase-2/README.md)

## Giấy phép

Phát hành theo [giấy phép MIT](LICENSE).
