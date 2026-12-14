# Tổng hợp & Đánh giá Kiến trúc Phase 2/B: Thanh toán và Hoàn tiền thực

> Tài liệu đánh giá bản cũ. Từ 14/12/2026, xem [hợp đồng SePay API v2](payment-provider-contract.md) và [kết quả hoàn tiền trên Sandbox](../../2026-12-14-sepay.vi.md) để biết cách tích hợp hiện tại.

> **Phạm vi tài liệu:** Tài liệu này đánh giá kiến trúc nền tảng ở **Phase 1** (baseline `17e6b66`) và tổng hợp kiến trúc đã thiết kế, triển khai, kiểm chứng trong **Phase 2 — Nhánh B (`thanh-toan-hoan-tien`, `B1`–`B5` + mở rộng tài nguyên tùy chọn)**.
>
> **Đối chiếu nguồn chuẩn:** [ADR 0001](../../../adr/0001-framework-free-business-layer.vi.md), [ADR 0004](../../../adr/0004-seat-contention-via-unique-constraint-and-lazy-holds.vi.md), [ADR 0005](../../../adr/0005-showtime-cancellation-in-one-adapter-transaction.vi.md), [ADR 0006](../../../adr/0006-delete-guards-in-business-and-database.vi.md), [Quyết định chung A/C–B](../../07-quyet-dinh-chung-ac-b.md), [Hợp đồng Payment Provider](payment-provider-contract.md), [Báo cáo thực hiện B](../bao-cao-thuc-hien.md).

---

## 1. Bối cảnh và Phạm vi thay đổi

Hệ thống đặt vé xem phim (`vn.edu.uet.cinema`) được xây dựng trên **Java 21, Spring Boot 4.1.1, PostgreSQL 17, Flyway (`V1`–`V9`)**, với cơ chế kiểm soát kiến trúc tự động qua **ArchUnit (`ArchitectureTest`)** và hợp đồng API qua **OpenAPI (`OpenApiContractTest`)**.

Ở **Phase 1**, toàn bộ bài toán đặt vé dừng ở mức đồng bộ nội bộ: thanh toán và hoàn tiền được mô phỏng bằng các câu lệnh `UPDATE`/`DELETE` trực tiếp trong PostgreSQL. Khi bước sang **Phase 2/B**, hệ thống phải vận hành được luồng thanh toán và hoàn tiền bất đồng bộ (asynchronous) với cổng thanh toán bên ngoài (**Payment Service Provider — PSP**) mà vẫn giữ trọn vẹn:

- Tính toàn vẹn kiến trúc 4 tầng không phụ thuộc framework ở tầng nghiệp vụ (**ADR 0001**).
- Bất biến chống bán trùng ghế (**ADR 0004**), hủy suất chiếu nguyên tử (**ADR 0005**), bảo toàn khóa ngoại lịch sử (**ADR 0006**).
- Bất biến không chỉnh sửa các migration lịch sử `V1`–`V9` và tương thích ngược với dữ liệu Phase 1.

---

## 2. Đánh giá Kiến trúc Phase 1 & Các vấn đề cốt lõi

### 2.1. Tổng quan Kiến trúc Phase 1 (Baseline `17e6b66`)

Kiến trúc Phase 1 áp dụng mô hình **Layered / Hexagonal Monolith** gồm 4 tầng chuẩn hóa bởi `ADR 0001`:

- **`api`**: Spring MVC Controllers (`BookingController`, `ShowtimeController`, ...), nhận request HTTP và trả lỗi chuẩn **RFC 9457 `ProblemDetail`**.
- **`business`**: Domain entities, services và repository ports — **thuần Java** (chỉ phụ thuộc `java..` và `vn.edu.uet.cinema.business..`), không import Spring hay JPA.
- **`persistence`**: Spring Data JPA repositories và adapter (`JpaBookingRepository`, `JpaShowtimeRepository`, ...), thực thi transaction và native SQL trên PostgreSQL.
- **`config`**: Cấu hình Spring Security, JWT, OpenAPI và wiring beans.

```mermaid
flowchart LR
    Client["Client / Web App"]

    subgraph API["api layer"]
        BC["BookingController"]
        SC["ShowtimeController"]
    end

    subgraph BIZ["business layer (framework-free)"]
        BS["BookingService"]
        SS["ShowtimeService"]
        BRPort["BookingRepository (Port)"]
        SRPort["ShowtimeRepository (Port)"]
    end

    subgraph PERS["persistence layer (Spring Data JPA)"]
        JBR["JpaBookingRepository"]
        JSR["JpaShowtimeRepository"]
        BER["BookingEntityRepository"]
        SER["ShowtimeEntityRepository"]
    end

    DB[("PostgreSQL 17\nbooking + booked_seat\n(UNIQUE showtime_id, seat_id)")]

    Client -->|"POST /api/bookings/{id}/payment"| BC
    Client -->|"POST /api/showtimes/{id}/cancellation"| SC
    BC --> BS
    SC --> SS
    BS --> BRPort
    SS --> SRPort
    JBR -.->|implements| BRPort
    JSR -.->|implements| SRPort
    JBR --> BER --> DB
    JSR --> SER --> DB
```

Trong Phase 1, vòng đời đặt vé và thanh toán vận hành theo 4 đặc điểm thiết kế chính:

1. **Lazy Hold (`ADR 0004`)**: `BookingStatus` chỉ lưu 3 giá trị trong DB là `PENDING`, `CONFIRMED`, `REFUNDED`. Trạng thái `EXPIRED` không được lưu trữ mà suy diễn động ở runtime bằng `Booking.statusAt(now)`.
2. **Đơn bảng `booked_seat` kiêm nhiệm 2 vai trò**: `BookingEntity` ánh xạ `@ElementCollection @CollectionTable(name = "booked_seat")`. Bảng `booked_seat` vừa đóng vai trò **bảng chiếm ghế hiện hành** (nhờ `UNIQUE (showtime_id, seat_id)`), vừa là **nơi duy nhất lưu danh sách ghế và đơn giá** của booking.
3. **Xóa vật lý (`Hard Delete`) các đơn `PENDING`**: Do `booked_seat` gắn `ON DELETE CASCADE` theo `booking`, hệ thống giải phóng ghế bằng cách **xóa hẳn bản ghi `booking`** tại 4 điểm mã nguồn:
   - `BookingEntityRepository.deletePending(id)` khi khách hủy giữ chỗ.
   - `BookingEntityRepository.deleteLapsedHolds(...)` khi dọn các giữ chỗ hết hạn lúc tạo booking mới.
   - `ShowtimeEntityRepository.deletePendingBookings(showtimeId)` khi Admin hủy suất chiếu.
   - `ShowtimeEntityRepository.deleteLapsedHolds(showtimeId, now)` khi Admin xóa suất chiếu.
4. **Thanh toán và hoàn tiền đồng bộ giả lập**:
   - `POST /api/bookings/{id}/payment` thực hiện duy nhất 1 câu SQL `UPDATE booking SET status = 'CONFIRMED' WHERE id = :id AND status = 'PENDING' AND expires_at > :now` và trả ngay `200 OK` với `BookingResponse`.
   - `POST /api/showtimes/{id}/cancellation` chạy `refundConfirmedBookings` cập nhật thẳng `status = 'REFUNDED'` trong cùng transaction hủy suất (`ADR 0005`), không gọi hệ thống tài chính bên ngoài.

```mermaid
sequenceDiagram
    autonumber
    actor Customer
    participant API as BookingController
    participant SVC as BookingService
    participant DB as PostgreSQL (booking + booked_seat)

    Customer->>API: POST /api/bookings (Hold seats)
    API->>SVC: hold(customerId, showtimeId, seatIds, Instant.now())
    SVC->>DB: DELETE lapsed PENDING bookings (CASCADE booked_seat)
    SVC->>DB: INSERT booking(PENDING) + booked_seat
    API-->>Customer: 201 Created (BookingResponse)

    Customer->>API: POST /api/bookings/{id}/payment
    API->>SVC: pay(customerId, bookingId, Instant.now())
    SVC->>DB: UPDATE booking SET status='CONFIRMED' WHERE status='PENDING' AND expires_at > now
    API-->>Customer: 200 OK (BookingResponse CONFIRMED)

    Note over API,DB: Không có PSP, không redirect, không webhook, không audit trail nếu hủy hoặc hết hạn
```

### 2.2. Các vấn đề về mặt Nghiệp vụ (Business Limitations) trong Phase 1

1. **Giả định thanh toán đồng bộ (Synchronous Assumption) sai lệch với thực tế cổng thanh toán:**
   - Thanh toán thực tế luôn là quy trình **bất đồng bộ hai pha**: ứng dụng tạo phiên checkout với PSP, chuyển hướng người dùng (`redirect` / QR / hosted page), và kết quả thanh toán chỉ được xác nhận đáng tin cậy qua **server-to-server Webhook / IPN** hoặc truy vấn đối soát (**Reconciliation**).
   - Không thể tin vào `returnUrl` trên trình duyệt vì khách hàng có thể đóng tab, rớt mạng, hoặc giả mạo tham số truy vấn.
2. **Xóa vật lý đơn `PENDING` làm mất hoàn toàn dấu vết nghiệp vụ và đối soát tài chính:**
   - Khi một đơn giữ chỗ bị hết hạn (`expires_at <= now`), bị khách bỏ ngang, hoặc bị dọn lúc hủy suất chiếu, toàn bộ bản ghi `booking` và `booked_seat` bị xóa vĩnh viễn.
   - Nếu khách hàng thực sự đã quét QR / thanh toán thành công tại PSP nhưng webhook đến trễ (**Late Payment**) sau khi hold hết hạn, hệ thống **không còn bản ghi booking nào để đối chiếu số tiền, ghế đã chọn hay phát sinh hoàn tiền**.
3. **Nhầm lẫn giữa trạng thái nghiệp vụ nội bộ và trạng thái dòng tiền thực (False Refund Finality):**
   - Trong Phase 1, `POST /api/showtimes/{id}/cancellation` chuyển ngay `CONFIRMED` sang `REFUNDED` chỉ bằng một câu `UPDATE`. Trên thực tế, tại thời điểm Admin bấm hủy suất, tiền **chưa hề được hoàn trả** về tài khoản khách hàng; giao dịch hoàn tiền với PSP có thể thất bại tạm thời, bị timeout hoặc cần retry bất đồng bộ.
4. **Rủi ro tài chính khi nâng cấp từ Phase 1 lên Phase 2 (Legacy Data Hazard):**
   - Các đơn `CONFIRMED` tạo ra ở Phase 1 là giao dịch mô phỏng, không tồn tại giao dịch thật phía PSP. Nếu không phân biệt nguồn gốc thanh toán, việc Admin hủy suất chiếu sau khi nâng cấp hệ thống sẽ kích hoạt yêu cầu hoàn tiền thật qua cổng thanh toán cho các đơn không hề thu tiền.
5. **Thiếu năng lực xử lý các tình huống ngoại lệ tài chính thực tế:**
   - Không có luồng nghiệp vụ cho các ca: khách thanh toán trễ đúng ranh giới hết hạn (`now == expiresAt`), thanh toán trễ khi ghế đã bị khách khác giữ/mua, hoặc webhook báo sai lệch số tiền/đơn vị tiền tệ (`amount`/`currency` mismatch).

### 2.3. Các vấn đề về mặt Kỹ thuật (Technical Limitations) trong Phase 1

1. **Coupling cấu trúc dữ liệu giữa Active Occupancy và Historical Snapshot:**
   - Việc dùng chung một bảng `booked_seat` cho cả ràng buộc duy nhất `UNIQUE (showtime_id, seat_id)` lẫn lưu lịch sử ghế/giá khiến hệ thống rơi vào thế lưỡng nan: muốn giữ lại lịch sử giá của đơn đã hủy/hết hạn/hoàn tiền thì không thể xóa hàng trong `booked_seat`, nhưng giữ lại hàng thì khóa luôn ghế không cho khách khác đặt.
   - Ngay cả ở Phase 1, các booking `REFUNDED` vẫn còn giữ dòng trong `booked_seat`, gây nghẽn tái sử dụng dữ liệu ghế.
2. **Không có cơ chế Idempotency và chống Double-Charge ở tầng CSDL:**
   - Khi người dùng bấm thanh toán nhiều lần đồng thời (double-click, retry từ mobile/proxy) hoặc kết nối tới PSP bị **timeout sau khi PSP đã tạo phiên** (trạng thái bất định — `UNKNOWN`), kiến trúc Phase 1 không có thực thể `payment_attempt` độc lập, không có ràng buộc chống mở song song nhiều giao dịch cho cùng một booking, và không có cơ chế truy vấn trạng thái trước khi tạo phiên mới.
3. **Nguy cơ giữ Database Transaction qua Network I/O:**
   - Nếu nhét lệnh gọi HTTP tới PSP vào trong transaction JPA hiện tại (tương tự `BookingService.pay`), connection pool của PostgreSQL và row-level lock trên `booking`/`showtime` sẽ bị giữ suốt thời gian chờ mạng (vài giây đến chục giây), nhanh chóng gây cạn kiệt pool (**connection pool exhaustion**) và nghẽn chéo toàn bộ hệ thống.
4. **Lỗ hổng bảo mật, trùng lặp và lệch thứ tự sự kiện Webhook:**
   - Chưa có cơ chế xác thực chữ ký HMAC theo raw payload (`byte[]`) với so sánh constant-time.
   - Chưa có **Transactional Inbox** để khử trùng lặp event theo `(provider, event_id)`, chống hiện tượng **out-of-order / stale webhook** (ví dụ: event `FAILED` đến sau làm lùi trạng thái đã `SUCCEEDED`).
5. **Race Condition giữa Webhook thanh toán và Hủy suất chiếu (Admin Cancellation):**
   - Trong Phase 1, chỉ có luồng đặt vé và luồng hủy suất tranh chấp trên `showtime`. Khi xuất hiện thêm luồng Webhook/Reconciliation ghi nhận thanh toán thành công, nếu không áp đặt một **Global Lock Ordering** thống nhất, hai luồng có thể gây **deadlock** hoặc dẫn đến trạng thái sai lệch (vé được `CONFIRMED` trên một suất chiếu đã `CANCELLED` mà không tạo yêu cầu hoàn tiền).
6. **Không có cơ chế Persistent Background Jobs chịu lỗi (Crash Recovery):**
   - Các tác vụ bất đồng bộ như đối soát giao dịch treo (`PENDING`/`UNKNOWN`) hoặc gọi API hoàn tiền tới PSP đòi hỏi cơ chế claim công việc an toàn khi chạy đa instance, chống double-refund khi worker crash giữa chừng, và retry có kiểm soát (exponential backoff).
7. **Tải đọc lặp (Read Polling) và tính xác định thời gian khi kiểm thử (Deterministic Time):**
   - Sau khi khách hàng quay lại từ trang PSP (`returnUrl`), frontend sẽ poll liên tục trạng thái thanh toán (`GET /api/bookings/{id}/payment`). Phase 1 đánh trực tiếp mọi truy vấn đọc vào PostgreSQL mà không có tùy chọn lớp đệm đọc (read-through cache).
   - Các controller gọi trực tiếp `Instant.now()`, khiến việc kiểm thử chính xác các điều kiện biên theo thời gian (ví dụ: `now == expiresAt` trong `BT-06`, lease expiration trong `BT-08`) trở nên thiếu ổn định.

---

## 3. Kiến trúc Đề xuất & Đã triển khai trong Phase 2/B

Kiến trúc Phase 2/B giải quyết triệt để các giới hạn của Phase 1 bằng phương pháp thiết kế **quy nạp từ các bất biến (invariants)**:

1. **Giữ nguyên Modular Monolith & `ADR 0001`**: mở rộng module `payment` theo đúng mô hình **Ports & Adapters (Hexagonal Architecture)**; tầng `business/payment` hoàn toàn không phụ thuộc Spring, JPA, HTTP client hay Redis.
2. **Tách biệt rạch ròi 3 vòng đời (State Machines)**: `Booking` (nghiệp vụ vé), `PaymentAttempt` (giao dịch thu tiền), `RefundRequest` (nghiệp vụ hoàn tiền).
3. **Tách biệt tuyệt đối DB Transaction và Network I/O**: mọi lời gọi HTTP tới PSP đều nằm **ngoài** transaction PostgreSQL, nối bằng các bước chuyển trạng thái có điều kiện (**Conditional Updates**).
4. **PostgreSQL làm Source of Truth duy nhất cho tính đúng đắn**: tận dụng Partial Unique Index, Transactional Inbox, `FOR UPDATE SKIP LOCKED`, và Lease Fencing; Redis chỉ đóng vai trò tối ưu hóa read-path theo cơ chế **fail-open**.

### 3.1. Kiến trúc Thành phần Tổng thể (Component Architecture)

```mermaid
flowchart LR
    Client["Client / Frontend"]
    Admin["Admin"]
    PSP["External PSP\n(Fake / SePay Sandbox)"]

    subgraph API["api layer"]
        PC["PaymentController\nPOST/GET /api/bookings/{id}/payment"]
        PWC["PaymentWebhookController\nPOST /api/payments/webhook/{provider}"]
        BC["BookingController"]
        SC["ShowtimeController"]
    end

    subgraph BIZ["business layer (100% framework-free)"]
        PS["PaymentService"]
        RS["RefundService"]
        BS["BookingService"]
        SS["ShowtimeService"]
        PGPort["PaymentGateway (Port)"]
        PTPort["PaymentTransactionPort"]
        RTPort["RefundTransactionPort"]
    end

    subgraph PERS["persistence layer"]
        subgraph TX["Transactional Adapters"]
            JPTA["JpaPaymentTransactionAdapter"]
            JRTA["JpaRefundTransactionAdapter"]
            JBR["JpaBookingRepository"]
            JSR["JpaShowtimeRepository"]
        end

        subgraph GW["gateway abstraction & adapters"]
            ABS["AbstractPaymentGatewayAdapter\n(HMAC-SHA256, Constant-Time, JSON)"]
            FAKE["fake/FakePaymentAdapter"]
            SEPAY["sepay/SePayPaymentAdapter"]
        end

        subgraph CACHE["cache (optional fail-open)"]
            CACHEIF["PaymentStatusCache"]
            NOOP["NoOpPaymentStatusCache"]
            REDIS["RedisPaymentStatusCache"]
        end

        subgraph WORKER["workers (@Scheduled)"]
            REC["PaymentReconciliationJob"]
            REFW["RefundWorker"]
        end
    end

    PG[("PostgreSQL 17\nV1..V10")]
    RDB[("Redis 7\n(Optional Profile)")]

    Client --> PC
    Client --> BC
    Admin --> SC
    PSP -->|"Webhook / IPN"| PWC

    PC --> PS
    PWC --> PS
    BC --> BS
    SC --> SS
    REC --> PS
    REFW --> RS

    PS --> PTPort
    PS --> PGPort
    RS --> RTPort
    RS --> PGPort

    JPTA -.->|implements| PTPort
    JRTA -.->|implements| RTPort
    JPTA --> PG
    JRTA --> PG
    JBR --> PG
    JSR --> PG

    JPTA --> CACHEIF
    JRTA --> CACHEIF
    NOOP -.->|default| CACHEIF
    REDIS -.->|redis.enabled=true| CACHEIF
    REDIS --> RDB

    FAKE -->|extends| ABS
    SEPAY -->|extends| ABS
    ABS -.->|implements| PGPort
    SEPAY -->|"RestClient HTTP"| PSP
```

Các quyết định tổ chức module đáng chú ý:

- **Tách `PaymentConfig` fail-fast (`config/PaymentConfig.java`)**: chọn adapter qua `app.payment.provider` (`fake` hoặc `sepay`); kiểm tra ngay độ dài secret (`>= 16 bytes` cho `fake`) hoặc bộ đôi `SEPAY_MERCHANT_ID` + `SEPAY_SECRET_KEY` (cho `sepay`) tại thời điểm khởi động ứng dụng.
- **Inject `Clock` toàn hệ thống (`config/BusinessConfig.java`)**: thay thế `Instant.now()` rải rác ở controllers/services/adapters bằng `Clock` bean, cho phép kiểm thử chính xác tuyệt đối mọi ranh giới thời gian (`now == expiresAt`, lease expiry, backoff).
- **Bảo mật tường minh (`config/SecurityConfig.java`)**: mở riêng `POST /api/payments/webhook/**` (`permitAll()`) để PSP gọi không cần JWT nhưng bắt buộc xác thực chữ ký HMAC ở tầng `PaymentGateway.verifyWebhook`; giữ nguyên JWT auth cho 18 endpoint bảo vệ còn lại (tổng 30 OpenAPI operations).

### 3.2. Tiến hóa Mô hình Dữ liệu (`V10__add_payment_and_booking_history.sql`)

Migration `V10` giữ nguyên toàn bộ `V1`–`V9` và thực hiện 4 thay đổi cấu trúc trọng yếu:

1. **Mở rộng `booking`**:
   - Nới rộng `ck_booking_status` thành `('PENDING', 'CONFIRMED', 'EXPIRED', 'CANCELLED', 'REFUNDED')`.
   - Thêm cột `payment_source` (`'GATEWAY'`, `'LEGACY_SIMULATED'`); backfill toàn bộ bản ghi `CONFIRMED`/`REFUNDED` của Phase 1 thành `'LEGACY_SIMULATED'`.
2. **Tách `booking_item` (lịch sử bất biến) khỏi `booked_seat` (chiếm ghế hiện hành)**:
   - Backfill toàn bộ dữ liệu ghế/giá từ `booked_seat` sang `booking_item` (khóa ngoại `ON DELETE RESTRICT` bảo vệ lịch sử).
   - `BookingEntity` chuyển `@CollectionTable` sang `booking_item`.
   - Xóa các dòng thừa của booking `REFUNDED` cũ khỏi `booked_seat`.
   - Chấm dứt hoàn toàn việc `DELETE FROM booking` ở cả 4 điểm cũ:
     - `expireLapsedHolds`: dùng PostgreSQL **atomic CTE** (`WITH expired AS (UPDATE booking SET status = 'EXPIRED' ... RETURNING id) DELETE FROM booked_seat USING expired ...`).
     - `cancelPending`: chuyển `booking.status = 'CANCELLED'` và chỉ xóa `booked_seat`.
     - `JpaShowtimeRepository.cancel`: chuyển `PENDING → CANCELLED` và xóa `booked_seat`; phân nhánh `CONFIRMED + GATEWAY` thành `CANCELLED` + tạo `refund_request(SHOWTIME_CANCELLED)`, còn `CONFIRMED + LEGACY_SIMULATED` giữ hành vi cũ `REFUNDED` mà không gọi PSP.
     - `JpaShowtimeRepository.deleteById`: không xóa đơn hết hạn nữa, để `fk_booking_showtime` trả `409 Conflict` bảo toàn lịch sử theo `ADR 0006`.
3. **Bổ sung 3 bảng cốt lõi cho thanh toán & hoàn tiền**: `payment_attempt`, `payment_event`, `refund_request`.

```mermaid
erDiagram
    SHOWTIME ||--o{ BOOKING : has
    BOOKING ||--|{ BOOKING_ITEM : "snapshots (immutable)"
    BOOKING ||--o{ BOOKED_SEAT : "holds (active occupancy)"
    BOOKING ||--o{ PAYMENT_ATTEMPT : "attempts"
    PAYMENT_ATTEMPT ||--o{ PAYMENT_EVENT : "receives inbox"
    PAYMENT_ATTEMPT ||--o| REFUND_REQUEST : "1-to-1 refund"
    BOOKING ||--o{ REFUND_REQUEST : "tracks refund"

    BOOKING {
        uuid id PK
        uuid showtime_id FK
        uuid customer_id
        varchar status "PENDING|CONFIRMED|EXPIRED|CANCELLED|REFUNDED"
        varchar payment_source "GATEWAY|LEGACY_SIMULATED"
        timestamptz expires_at
    }

    BOOKING_ITEM {
        uuid booking_id PK_FK
        uuid seat_id PK_FK
        uuid showtime_id
        bigint price
    }

    BOOKED_SEAT {
        uuid booking_id FK
        uuid showtime_id UK
        uuid seat_id UK
        bigint price
    }

    PAYMENT_ATTEMPT {
        uuid id PK
        uuid booking_id FK
        varchar provider
        varchar merchant_reference UK
        varchar provider_transaction_id UK
        varchar status "CREATED|PENDING|UNKNOWN|SUCCEEDED|FAILED|EXPIRED"
        bigint amount
        varchar currency "VND"
        text checkout_url
    }

    PAYMENT_EVENT {
        uuid id PK
        varchar provider UK
        varchar event_id UK
        uuid payment_attempt_id FK
        varchar normalized_status
        varchar processing_outcome "APPLIED|IGNORED_DUPLICATE|IGNORED_STALE|MISMATCH_REVIEW|REJECTED"
        text sanitized_payload
    }

    REFUND_REQUEST {
        uuid id PK
        uuid booking_id FK
        uuid payment_attempt_id UK_FK
        varchar provider UK
        varchar idempotency_key UK
        varchar reason "LATE_PAYMENT|SHOWTIME_CANCELLED|DUPLICATE_OVERPAYMENT"
        varchar status "REQUESTED|PROCESSING|SUCCEEDED|FAILED"
        int attempt_count
        uuid lease_token
        timestamptz lease_expires_at
        timestamptz next_attempt_at
    }
```

**Các ràng buộc Database mức vật lý (DB-Enforced Invariants):**


| Index / Constraint                                                     | Bảng             | Ý nghĩa kiến trúc                                                                                                                                                                                                                                                    |
| ------------------------------------------------------------------------ | ------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `uq_payment_attempt_booking_active`                                    | `payment_attempt` | **Partial Unique Index** trên `(booking_id) WHERE status IN ('CREATED', 'PENDING', 'UNKNOWN', 'SUCCEEDED')`: bảo đảm ở mức CSDL mỗi booking có **tối đa 1 attempt đang hoạt động hoặc đã thành công**, chống double-charge khi race `POST /payment`. |
| `uq_payment_attempt_provider_tx`                                       | `payment_attempt` | Partial Unique trên `(provider, provider_transaction_id) WHERE provider_transaction_id IS NOT NULL`: một mã giao dịch PSP không thể xác nhận cho 2 attempt khác nhau.                                                                                           |
| `idx_payment_attempt_reconcile`                                        | `payment_attempt` | Partial Index trên `(status, updated_at) WHERE status IN ('CREATED', 'PENDING', 'UNKNOWN')`: tối ưu quét cho `PaymentReconciliationJob`.                                                                                                                             |
| `uq_payment_event_provider_event`                                      | `payment_event`   | Unique trên `(provider, event_id)`: **Transactional Inbox** khử trùng lặp webhook bền vững qua restart.                                                                                                                                                            |
| `uq_refund_request_attempt` & `uq_refund_request_provider_idempotency` | `refund_request`  | Mỗi `payment_attempt` chỉ sinh tối đa 1 lệnh hoàn tiền với `idempotency_key` duy nhất gửi sang PSP.                                                                                                                                                            |
| `idx_refund_request_claimable`                                         | `refund_request`  | Partial Index trên `(status, next_attempt_at, lease_expires_at) WHERE status IN ('REQUESTED', 'PROCESSING')`: tối ưu lệnh claim `FOR UPDATE SKIP LOCKED`.                                                                                                            |

### 3.3. Mô hình 3 State Machines độc lập

Việc tách riêng 3 máy trạng thái giúp hệ thống biểu diễn chính xác các trạng thái trung gian (đặc biệt là `UNKNOWN` và `CANCELLED` nhưng chưa hoàn tiền xong) mà không làm biến dạng vòng đời `Booking`.

```mermaid
stateDiagram-v2
    direction LR
    [*] --> PENDING : Hold seats
    PENDING --> CONFIRMED : Payment SUCCEEDED (in-time & showtime SCHEDULED)
    PENDING --> EXPIRED : now >= expires_at (release booked_seat)
    PENDING --> CANCELLED : Customer abandon / Showtime cancelled
    CONFIRMED --> CANCELLED : Showtime cancelled (GATEWAY -> create RefundRequest)
    CONFIRMED --> REFUNDED : Showtime cancelled (LEGACY_SIMULATED)
    CANCELLED --> REFUNDED : RefundRequest SUCCEEDED
    EXPIRED --> REFUNDED : Late Payment -> RefundRequest SUCCEEDED
```

```mermaid
stateDiagram-v2
    direction LR
    [*] --> CREATED : Tx1 reserve attempt
    CREATED --> PENDING : Tx2 checkout URL created
    CREATED --> UNKNOWN : Tx2 timeout / 5xx / network error
    CREATED --> FAILED : Tx2 deterministic 4xx reject
    PENDING --> SUCCEEDED : Webhook / Reconcile PAID
    PENDING --> FAILED : Webhook / Reconcile FAILED
    PENDING --> EXPIRED : Webhook / Reconcile EXPIRED
    UNKNOWN --> PENDING : Reconcile finds active session
    UNKNOWN --> SUCCEEDED : Webhook / Reconcile PAID
    UNKNOWN --> FAILED : Reconcile NOT_FOUND / FAILED
    UNKNOWN --> EXPIRED : Reconcile EXPIRED
```

```mermaid
stateDiagram-v2
    direction LR
    [*] --> REQUESTED : Created (LATE_PAYMENT / SHOWTIME_CANCELLED)
    REQUESTED --> PROCESSING : Worker claim (SKIP LOCKED + lease_token)
    PROCESSING --> SUCCEEDED : PSP refund succeeded (update booking -> REFUNDED)
    PROCESSING --> REQUESTED : Transient error -> exponential backoff
    PROCESSING --> PROCESSING : Lease expired -> reclaimed by another worker
    PROCESSING --> FAILED : Terminal error or attempt_count >= maxAttempts
```

> **Bất biến đơn điệu (Monotonic State Guard):** `SUCCEEDED` trên `PaymentAttempt` là trạng thái cuối bất biến. Mọi câu lệnh cập nhật (`markPending`, `markUnknown`, `markTerminalFailure`, `markSucceeded`) đều là **Conditional Update** kèm `@Modifying(clearAutomatically = true, flushAutomatically = true)` để vừa chống ghi đè trạng thái cuối ở mức SQL, vừa tránh đọc dữ liệu cũ từ Hibernate 1st-level cache trong cùng transaction.

### 3.4. Các Luồng Tương tác & Cơ chế Chịu lỗi Cốt lõi

#### Luồng 1: Khởi tạo Thanh toán Idempotent, Tách Tx1 → HTTP → Tx2 và Xử lý `UNKNOWN`

```mermaid
sequenceDiagram
    autonumber
    actor Customer
    participant API as PaymentController
    participant SVC as PaymentService
    participant TX as JpaPaymentTransactionAdapter
    participant PG as PostgreSQL
    participant GW as PaymentGateway Adapter

    Customer->>API: POST /api/bookings/{id}/payment
    API->>SVC: initiatePayment(customerId, bookingId)
    SVC->>TX: prepareAttempt(customerId, bookingId)
    activate TX
    TX->>PG: Lock Showtime(FOR SHARE) -> Booking(FOR UPDATE)
    TX->>PG: Check active attempt (uq_payment_attempt_booking_active)
    alt Đã có attempt PENDING / SUCCEEDED
        TX-->>SVC: REUSED (existing attempt)
    else Đã có attempt UNKNOWN / CREATED
        TX-->>SVC: NEEDS_RECOVERY (existing attempt)
    else Chưa có attempt hoạt động (Booking live PENDING)
        TX->>PG: INSERT payment_attempt(status='CREATED')
        Note over TX,PG: Nếu race DataIntegrityViolationException -> rollback & read attempt thắng cuộc (200 OK)
        TX-->>SVC: CREATED_NEW (new attempt)
    end
    deactivate TX

    alt CREATED_NEW
        Note over SVC,GW: Gọi HTTP bên ngoài DB Transaction!
        SVC->>GW: createCheckout(command)
        alt HTTP 2xx thành công
            SVC->>TX: markAttemptPending(attemptId, session)
            TX->>PG: Conditional UPDATE WHERE status='CREATED' -> PENDING + evict cache
            API-->>Customer: 201 Created (PaymentResponse + checkoutUrl)
        else Timeout / 5xx / Network error
            SVC->>TX: markAttemptUnknown(attemptId, error)
            TX->>PG: Conditional UPDATE WHERE status='CREATED' -> UNKNOWN + evict cache
            API-->>Customer: 503 Service Unavailable (ProblemDetail)
        else Lỗi tất định 4xx
            SVC->>TX: markAttemptFailed(attemptId, error)
            TX->>PG: Conditional UPDATE WHERE status='CREATED' -> FAILED + evict cache
            API-->>Customer: 502 Bad Gateway (ProblemDetail)
        end
    else NEEDS_RECOVERY (UNKNOWN)
        SVC->>GW: queryPayment(merchantReference)
        SVC->>TX: Áp dụng kết quả đối soát (SUCCEEDED / PENDING / FAILED)
        API-->>Customer: 200 OK (PaymentResponse hoặc tạo attempt mới nếu NOT_FOUND)
    else REUSED
        API-->>Customer: 200 OK (PaymentResponse hiện có)
    end
```

**Điểm giải quyết kỹ thuật:**

- **Chống double-charge tuyệt đối:** Nếu 2 request `POST /payment` đến đồng thời, `uq_payment_attempt_booking_active` cho phép đúng 1 transaction insert `CREATED`; transaction còn lại bắt `DataIntegrityViolationException`, rollback và đọc lại attempt thắng cuộc trả về `200 OK`.
- **Chống tạo đơn trùng sau timeout:** Attempt ở trạng thái `UNKNOWN` vẫn bị khóa bởi `uq_payment_attempt_booking_active`. Lần retry kế tiếp buộc phải gọi `queryPayment(merchantReference)` để xác minh thực trạng ở PSP trước khi quyết định tái sử dụng, chốt thành công hay tạo attempt mới.

#### Luồng 2: Webhook Transactional Inbox, Global Lock Ordering & Late Payment / Showtime Cancel Race

Để loại bỏ hoàn toàn deadlock và race condition giữa luồng đặt vé, luồng webhook thanh toán và luồng Admin hủy suất chiếu, Phase 2/B chuẩn hóa thứ tự khóa toàn cục (**Global Lock Ordering**, đồng bộ với `07-quyet-dinh-chung-ac-b.md`):

> **`Showtime (FOR SHARE)` → `Account/Quota (nếu có)` → `Booking (FOR UPDATE)` → `PaymentAttempt (FOR UPDATE)` → `RefundRequest`**

Đặc biệt, `Instant now = clock.instant()` luôn được lấy **sau khi đã giữ đủ khóa**, và ranh giới hết hạn được áp dụng nghiêm ngặt: **`now >= expiresAt` là đã hết hạn** (`now == expiresAt` được xem là Late Payment).

```mermaid
sequenceDiagram
    autonumber
    participant PSP as Payment Provider
    participant CTRL as PaymentWebhookController
    participant SVC as PaymentService
    participant GW as PaymentGateway Adapter
    participant TX as JpaPaymentTransactionAdapter
    participant PG as PostgreSQL

    PSP->>CTRL: POST /api/payments/webhook/{provider} (raw byte[] + headers)
    CTRL->>SVC: handleWebhook(provider, rawBody, headers)
    SVC->>GW: verifyWebhook(RawWebhookRequest)
    alt Chữ ký HMAC sai
        GW-->>CTRL: InvalidWebhookSignatureException -> 401 Unauthorized
    end

    SVC->>TX: processVerifiedWebhook(notification)
    activate TX
    TX->>PG: INSERT payment_event(provider, event_id) ON CONFLICT DO NOTHING
    alt Đã tồn tại (provider, event_id)
        TX-->>SVC: IGNORED_DUPLICATE (ACK 200 OK)
    else Event mới
        TX->>PG: Lock Showtime(FOR SHARE) -> Booking(FOR UPDATE) -> PaymentAttempt(FOR UPDATE)
        TX->>PG: Kiểm tra stale state (attempt đã SUCCEEDED?) & đối chiếu amount/currency
        alt Stale event sau SUCCEEDED
            TX->>PG: UPDATE payment_event outcome='IGNORED_STALE'
        else Sai lệch amount hoặc currency
            TX->>PG: UPDATE payment_event outcome='MISMATCH_REVIEW' (không confirm vé)
        else Hợp lệ & normalized_status = SUCCEEDED
            TX->>PG: UPDATE payment_attempt status='SUCCEEDED'
            Note over TX,PG: Lấy now = clock.instant() SAU KHI giữ khóa
            alt Showtime=SCHEDULED & Booking=PENDING & now < expiresAt & còn giữ ghế trong booked_seat
                TX->>PG: UPDATE booking status='CONFIRMED'
            else Suất đã CANCELLED / Booking đã EXPIRED hoặc CANCELLED / now >= expiresAt / mất ghế
                TX->>PG: Giải phóng booked_seat (nếu còn), giữ/chuyển EXPIRED hoặc CANCELLED
                TX->>PG: INSERT refund_request(reason=LATE_PAYMENT hoặc SHOWTIME_CANCELLED, status='REQUESTED')
            end
            TX->>PG: UPDATE payment_event outcome='APPLIED' + evict cache
        end
    end
    deactivate TX
    CTRL-->>PSP: 200 OK (Webhook ACK)
```

Cơ chế `confirmOrCreateRefund` được dùng chung cho cả **Webhook (`PaymentWebhookController`)** lẫn **Reconciliation (`PaymentReconciliationJob`)**, bảo đảm dù kết quả thanh toán đến qua kênh đẩy (push) hay kênh kéo (pull) thì bất biến nghiệp vụ vẫn đồng nhất tuyệt đối.

#### Luồng 3: Refund Worker Chịu lỗi (Persistent Job Store, `SKIP LOCKED`, Lease Fencing & Query-before-Retry)

```mermaid
sequenceDiagram
    autonumber
    participant W as RefundWorker (@Scheduled)
    participant RS as RefundService
    participant TX as JpaRefundTransactionAdapter
    participant PG as PostgreSQL (refund_request)
    participant GW as PaymentGateway Adapter

    W->>RS: processPendingRefunds()
    RS->>TX: claimNextRefund(leaseDuration)
    TX->>PG: CTE SELECT ... WHERE (REQUESTED & next_attempt_at<=now) OR (PROCESSING & lease_expires_at<=now) FOR UPDATE SKIP LOCKED LIMIT 1
    TX->>PG: UPDATE status='PROCESSING', attempt_count=attempt_count+1, lease_token=UUID, lease_expires_at=now+2m
    TX-->>RS: ClaimedRefund (hoặc empty nếu không có job đến hạn)

    alt attempt_count > 1 hoặc đã có provider_refund_id
        Note over RS,GW: Query-before-Retry (chống double-refund sau crash/timeout)
        RS->>GW: queryRefund(idempotencyKey, providerRefundId)
    end

    alt Chưa có kết quả cuối từ queryRefund
        Note over RS,GW: Gọi HTTP ngoài DB Transaction
        RS->>GW: createRefund(RefundCommand với idempotencyKey cố định)
    end

    alt PSP báo SUCCEEDED
        RS->>TX: markSucceeded(refundId, leaseToken, providerRefundId)
        TX->>PG: UPDATE refund_request SET status='SUCCEEDED' WHERE id=:id AND status='PROCESSING' AND lease_token=:token
        TX->>PG: UPDATE booking SET status='REFUNDED' + evict cache
    else Lỗi tạm thời (timeout / 5xx) & attempt_count < maxAttempts
        RS->>TX: scheduleRetry(refundId, leaseToken, nextAttemptAt = now + baseBackoff * 2^(n-1))
        TX->>PG: UPDATE refund_request SET status='REQUESTED', lease_token=NULL WHERE ... AND lease_token=:token
    else Lỗi tất định (vd SEPAY_REFUND_UNSUPPORTED) hoặc đạt maxAttempts
        RS->>TX: markFailed(refundId, leaseToken, error)
        TX->>PG: UPDATE refund_request SET status='FAILED' WHERE ... AND lease_token=:token
    end
```

**Giá trị kỹ thuật của thiết kế Refund Worker:**

- **Không cần Message Broker rời** để đảm bảo độ tin cậy: PostgreSQL `refund_request` đóng vai trò persistent job queue ngay trong cùng transaction với nghiệp vụ hủy suất / late payment (không rơi sự kiện giữa DB và broker).
- **An toàn đa instance (`FOR UPDATE SKIP LOCKED`)**: nhiều worker chạy song song sẽ không giành cùng một bản ghi và không chặn lẫn nhau.
- **Chống zombie worker (`lease_token` fencing)**: nếu Worker A bị treo quá thời gian thuê (`lease_expires_at`, mặc định 2 phút), Worker B giành lại công việc với `lease_token` mới; mọi lệnh ghi trễ từ Worker A đều bị từ chối vì `lease_token` không khớp.
- **Chống hoàn tiền hai lần (`Query-before-Retry`)**: trước khi gọi lại `createRefund` ở lần thử `attempt_count > 1`, worker luôn gọi `queryRefund` theo `idempotency_key` cũ để thu hồi kết quả nếu lần trước đã thành công tại PSP nhưng sập trước khi lưu DB.

### 3.5. Khả năng Mở rộng Đa Cổng Thanh toán (Adapter Abstraction)

Nhằm tránh trùng lặp mã nguồn cryptographic/parsing và giúp tích hợp thêm các PSP khác (MoMo, Stripe, ...) mà không sửa `PaymentService` hay `RefundService`, tầng `persistence/payment/gateway/` được phân tách rõ thành **Abstraction + Implementations**:

```mermaid
classDiagram
    class PaymentGateway {
        <<interface - business port>>
        +String providerCode()
        +CheckoutSession createCheckout(CreateCheckoutCommand)
        +ProviderPaymentStatus queryPayment(String merchantReference, String providerReference)
        +VerifiedPaymentNotification verifyWebhook(RawWebhookRequest)
        +RefundGatewayResult createRefund(RefundCommand)
        +RefundGatewayResult queryRefund(String idempotencyKey, String providerRefundId)
    }

    class AbstractPaymentGatewayAdapter {
        <<abstract - persistence/payment/gateway>>
        #Clock clock
        #ObjectMapper objectMapper
        #hmacSha256Hex(String secret, byte[] payload) String
        #verifyHmacSha256(String secret, byte[] payload, String headerSig) boolean
        #parseJsonObject(byte[] rawBody) Map
        #buildSanitizedPayload(Map raw, Set allowedKeys) String
        #normalizeBaseUrl(String url) String
    }

    class FakePaymentAdapter {
        <<persistence/payment/gateway/fake>>
        +createCheckout()
        +verifyWebhook()
        +injectFault(...)
        +signWebhookPayload(...)
    }

    class SePayPaymentAdapter {
        <<persistence/payment/gateway/sepay>>
        -RestClient restClient
        +createCheckout()
        +queryPayment()
        +verifyWebhook()
        +createRefund()
    }

    PaymentGateway <|.. AbstractPaymentGatewayAdapter
    AbstractPaymentGatewayAdapter <|-- FakePaymentAdapter
    AbstractPaymentGatewayAdapter <|-- SePayPaymentAdapter
```

- **`AbstractPaymentGatewayAdapter`**: gom toàn bộ logic nhạy cảm dùng chung — ký/xác thực **HMAC-SHA256** với so sánh **constant-time (`MessageDigest.isEqual`)** chống timing attack, chuẩn hóa URL, parse JSON an toàn, và lọc `sanitized_payload` (loại bỏ tuyệt đối secret/header nhạy cảm trước khi lưu vào `payment_event`).
- **`FakePaymentAdapter` (`app.payment.provider=fake`)**: triển khai mặc định deterministic cho môi trường local/demo/CI, hỗ trợ **fault injection** (mô phỏng timeout, 5xx, crash sau khi PSP đã tạo phiên/hoàn tiền) phục vụ trực tiếp các bài test chịu lỗi `BT-04`, `BT-08`, `BT-09`.
- **`SePayPaymentAdapter` (`app.payment.provider=sepay`)**: triển khai tích hợp thực với **SePay Sandbox** qua Spring `RestClient`, xác thực chữ ký HMAC webhook, và ánh xạ chuẩn lỗi khi Sandbox không mở endpoint refund (`404`/`501` → `PaymentGatewayErrorType.DETERMINISTIC_REJECT` với mã `SEPAY_REFUND_UNSUPPORTED` để worker dừng ngay thay vì retry vô ích).

### 3.6. Tối ưu Hiệu năng Đọc bằng Redis Cache tùy chọn (Fail-open Read-Through)

Để giảm áp lực polling lên PostgreSQL tại endpoint `GET /api/bookings/{id}/payment` (khi trình duyệt khách hàng liên tục hỏi trạng thái sau redirect), hệ thống bổ sung tầng `persistence/payment/cache/`:

- **Cơ chế kích hoạt linh hoạt (`app.payment.redis.enabled`, mặc định `false`)**:
  - Khi tắt (`false`): dùng `NoOpPaymentStatusCache`, hệ thống không yêu cầu Redis và vẫn chạy bình thường.
  - Khi bật (`true` — kèm profile `redis` trong `docker-compose.yml` với `redis:7-alpine`): dùng `RedisPaymentStatusCache` (`StringRedisTemplate`, key prefix `cinema:payment:summary:{bookingId}`, TTL ngắn `PT5S`).
- **Chiến lược nhất quán & an toàn (Fail-open + Write-side Eviction)**:
  - Mọi nhánh ghi thay đổi trạng thái thanh toán hoặc hoàn tiền trong `JpaPaymentTransactionAdapter` và `JpaRefundTransactionAdapter` đều gọi `cache.evict(bookingId)` để tránh trả dữ liệu cũ sau khi có webhook/reconcile/refund.
  - Toàn bộ thao tác `get`/`put`/`evict` đều bọc `try/catch (RuntimeException)` — nếu Redis down hoặc timeout mạng, hệ thống **tự động fallback sang PostgreSQL** mà không làm lỗi request của người dùng (**Zero Blast Radius**).
  - Redis **tuyệt đối không được dùng làm khóa phân tán hay nguồn sự thật** cho trạng thái thanh toán/hoàn tiền; tính đúng đắn vẫn do PostgreSQL đảm bảo 100%.

---

## 4. Ma trận Đối chiếu: Vấn đề Phase 1 → Giải pháp Phase 2/B & Kết quả Kiểm chứng


| # | Vấn đề ở Phase 1                                                                          | Giải pháp kiến trúc ở Phase 2/B                                                                                                                                                                                                            | Thành phần / Ràng buộc chính                                                                                  | Ca kiểm thử xác minh                                                                                                |
| --- | ----------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------ |
| 1 | Thanh toán đồng bộ giả lập, không có hợp đồng PSP                                  | Mô hình **Ports & Adapters**: `PaymentGateway` port trong `business/payment` + `AbstractPaymentGatewayAdapter` (`fake`, `sepay`) + fail-fast config                                                                                           | `PaymentGateway`, `PaymentConfig`, `FakePaymentAdapter`, `SePayPaymentAdapter`                                     | `BT-01` (`FakePaymentAdapterTest` 6/6, `SePayPaymentAdapterTest` 3/3, `PaymentConfigTest` 3/3, `ArchitectureTest` 2/2) |
| 2 | Xóa vật lý `booking` làm mất lịch sử & coupling bảng `booked_seat`                    | Migration `V10`: tách `booking_item` (bất biến) khỏi `booked_seat` (chiếm ghế); đổi 4 đường xóa vật lý sang `EXPIRED`/`CANCELLED` + CTE nguyên tử                                                                               | `V10__add_payment_and_booking_history.sql`, `BookingEntity`, `BookingEntityRepository`, `ShowtimeEntityRepository` | `BT-02` (`PaymentMigrationAndPersistenceTest` 4/4, `BookingPersistenceTest` 12/12, `ShowtimePersistenceTest` 11/11)    |
| 3 | Rủi ro hoàn tiền thật cho đơn mô phỏng Phase 1                                        | Thêm cột `booking.payment_source`, backfill đơn cũ thành `LEGACY_SIMULATED`; hủy suất chỉ tạo `RefundRequest` cho đơn `GATEWAY`                                                                                                     | `PaymentSource`, `V10`, `JpaShowtimeRepository.cancel`                                                             | `BT-02` & `BT-07` (`PaymentMigrationAndPersistenceTest`, `PaymentWebhookAndReconciliationTest`)                        |
| 4 | Không có Idempotency, nguy cơ double-charge khi click trùng hoặc timeout (`UNKNOWN`)     | Partial Unique Index `uq_payment_attempt_booking_active`, tách Tx1 → HTTP → Tx2, rollback-then-read khi race, trạng thái `UNKNOWN` buộc `queryPayment` trước khi retry                                                                  | `PaymentService`, `JpaPaymentTransactionAdapter`, `PaymentController` (`201`/`200`)                                | `BT-03`, `BT-04` (`PaymentApiAndConcurrencyTest` 3/3)                                                                  |
| 5 | Không xác thực Webhook, trùng event, lùi trạng thái, sai lệch số tiền               | Raw `byte[]` HMAC-SHA256 constant-time (`401` nếu sai), Transactional Inbox `UNIQUE (provider, event_id)`, chống lùi `SUCCEEDED` (`IGNORED_STALE`), kiểm tra amount/currency (`MISMATCH_REVIEW`)                                            | `PaymentWebhookController`, `payment_event`, `AbstractPaymentGatewayAdapter`, `JpaPaymentTransactionAdapter`       | `BT-05` (`PaymentWebhookAndReconciliationTest` 4/4)                                                                    |
| 6 | Late payment đúng `now == expiresAt` hoặc race giữa Webhook và Hủy suất chiếu         | Global Lock Ordering `Showtime(FOR SHARE) → Booking(FOR UPDATE) → PaymentAttempt(FOR UPDATE)`, lấy `Clock` sau khóa, chuyển sang tạo `RefundRequest(LATE_PAYMENT / SHOWTIME_CANCELLED)` cùng commit; bổ sung `PaymentReconciliationJob` | `JpaPaymentTransactionAdapter.confirmOrCreateRefund`, `PaymentReconciliationJob`, `BusinessConfig` (`Clock`)       | `BT-06`, `BT-07` (`PaymentWebhookAndReconciliationTest` 4/4)                                                           |
| 7 | `REFUNDED` giả, không chịu lỗi crash/timeout khi gọi PSP hoàn tiền                     | Persistent Job Store `refund_request` + `FOR UPDATE SKIP LOCKED` + `lease_token` fencing + **Query-before-Retry** + Exponential Backoff (cap 15 phút)                                                                                          | `RefundService`, `JpaRefundTransactionAdapter`, `RefundWorker`                                                     | `BT-08`, `BT-09` (`RefundWorkerAndEndToEndTest` 2/2)                                                                   |
| 8 | Polling `GET /payment` đánh thẳng DB; thiếu hợp đồng lỗi & tài liệu hóa vận hành | Lớp `PaymentStatusCache` fail-open (`RedisPaymentStatusCache` / `NoOpPaymentStatusCache`), `docker-compose.yml` profile `redis`, `OpenApiConfig` (30 ops + `PAYMENT_NOT_FOUND`), `.env.example`, Postman collection                            | `RedisPaymentStatusCache`, `OpenApiConfig`, `docker-compose.yml`, `.env.example`, `postman/`                       | `RedisPaymentStatusCacheTest` 1/1, `OpenApiContractTest` 5/5 — Tổng bộ test: **156/156 PASS**                       |

---

## 5. Tổng kết Giá trị đạt được & Đánh đổi Kiến trúc

### 5.1. Những gì kiến trúc Phase 2/B đã đạt được

1. **Đáp ứng trọn vẹn nghiệp vụ tài chính bất đồng bộ:** Chuyển đổi thành công từ mô phỏng đồng bộ sang luồng thanh toán/hoàn tiền chuẩn sản xuất (redirect checkout, webhook inbox, reconciliation, late payment, refund worker) mà **không phá vỡ** 1 dòng nào trong các migration `V1`–`V9` hay dữ liệu Phase 1.
2. **Bảo toàn kỷ luật kiến trúc (`ADR 0001`):** Toàn bộ 31 tệp mới trong `business/payment` vẫn 100% framework-free, được kiểm chứng tự động bởi `ArchitectureTest`.
3. **Sẵn sàng mở rộng đa nhà cung cấp:** Việc thêm cổng thanh toán thứ 3 (như MoMo) chỉ yêu cầu tạo một lớp kế thừa `AbstractPaymentGatewayAdapter` và đăng ký một `case` trong `PaymentConfig`, không tác động tới domain logic, schema CSDL hay các worker.
4. **Cải thiện độ ổn định và hiệu năng vận hành:**
   - Không bao giờ giữ DB connection hay row lock qua lời gọi HTTP tới PSP.
   - Chống bão polling ở `GET /api/bookings/{id}/payment` bằng Redis cache fail-open tùy chọn.
   - Xử lý song song an toàn trên nhiều replica nhờ `FOR UPDATE SKIP LOCKED`, partial unique indexes và `lease_token`.
5. **Khả năng kiểm chứng cao:** Toàn bộ kịch bản khó tái hiện thủ công (race `POST /payment`, timeout tạo `UNKNOWN`, webhook trùng/trễ/ngược thứ tự, `now == expiresAt`, crash worker giữa chừng khi hoàn tiền) đều được tự động hóa chạy trên PostgreSQL 17 thật qua Testcontainers (**156/156 PASS**).

### 5.2. Giới hạn đã biết & Hướng phát triển tiếp theo (Scope ngoài Phase 2/B)

- **Hoàn tiền thực tế trên SePay Sandbox:** SePay Sandbox hiện tập trung vào checkout/IPN chuyển khoản ngân hàng và không mở API refund tự động; `SePayPaymentAdapter` đã chủ động phân loại `404`/`501` thành lỗi tất định `SEPAY_REFUND_UNSUPPORTED` để chuyển sang `FAILED` cho vận hành đối soát thủ công.
- **Tích hợp liên nhánh (`INT` với Nhánh A & Nhánh C):** Thứ tự khóa toàn cục `Showtime (FOR SHARE) → Account/Quota → Booking (FOR UPDATE) → PaymentAttempt (FOR UPDATE)` và quy ước giữ nguyên lịch sử booking (`409 Conflict` khi xóa suất có booking) đã được chốt sẵn theo [07-quyet-dinh-chung-ac-b.md](../../07-quyet-dinh-chung-ac-b.md), sẵn sàng cho bước merge tích hợp toàn Phase 2.
- **Cảnh báo vận hành (Observability):** Khi đưa lên môi trường staging/production, có thể gắn thêm Micrometer counters/gauges cho các trạng thái `MISMATCH_REVIEW`, `UNKNOWN` kéo dài và `RefundRequest.FAILED` dựa trên nền tảng `management.endpoints.web.exposure.include=health,metrics` đã có sẵn.
