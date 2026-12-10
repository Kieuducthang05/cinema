# Đánh giá Bộ Loadtest Phase 1, Kế hoạch Kiểm thử Phase 2/B & Kịch bản Hành vi Người dùng

> **Phạm vi tài liệu:** Tài liệu này đánh giá toàn diện bộ kiểm thử tải (**loadtest**) tại thời điểm kết thúc **Phase 1** (`loadtest/`), xác định các điểm mù và đứt gãy hợp đồng khi chuyển sang **Phase 2/B (Thanh toán và Hoàn tiền thực)**, đồng thời đề xuất kế hoạch kiểm thử tải trọng tâm cùng danh sách kịch bản hành vi người dùng (**User Behavior Scenarios**) cho Phase 2/B.
>
> **Tài liệu tham chiếu:**
> - Hướng dẫn và kịch bản loadtest Phase 1: [loadtest/README.vi.md](../../../../loadtest/README.vi.md)
> - Kết quả capacity baseline Phase 1: [docs/loadtest-baseline.vi.md](../../../loadtest-baseline.vi.md)
> - Phương pháp stepped arrival-rate: [ADR 0007](../../../adr/0007-capacity-baseline-by-stepped-arrival-rate-runs.vi.md)
> - Kịch bản nghiệm thu Phase 2: [docs/phase-2/05-kich-ban-kiem-thu.md](../../05-kich-ban-kiem-thu.md)
> - Tổng hợp kiến trúc Phase 2/B đã thực hiện: [final review-impl-phase-2-b.md](./review-impl-phase-2-b.md)

---

## 1. Đánh giá Bộ Loadtest tại thời điểm kết thúc Phase 1 (`loadtest/`)

### 1.1. Phương pháp luận và Cơ chế vận hành (`ADR 0007`)

Bộ loadtest Phase 1 sử dụng **k6 v2.3.0** theo mô hình **Stepped Constant-Arrival-Rate** (`k6/lib/summary.js`): thay vì mở cố định số Virtual User (VU) bị nghẽn theo tốc độ phản hồi (closed-loop), k6 áp đặt tốc độ phát sinh iteration mục tiêu (**`RATE` it/s**) theo kiểu open-loop để đo chính xác điểm gãy (**Capacity Ceiling**) và xác định tầng quá tải đầu tiên (**Bottleneck Layer**).

- **Cấu hình bước nhảy (Stepped Doubling):** Warm-up không đo ở `START_RATE = 50 it/s`, sau đó chạy các step `60s` ở mức `50 → 100 → 200 → 400 → 800 → 1,600 → 3,200 → 6,400 it/s`. Khi gặp step `broke` đầu tiên, hệ thống tự động chạy thêm một **step trung gian (midpoint step)** nằm giữa step `held` cuối cùng và step `broke` đó.
- **Dữ liệu nền (`loadtest/seed.sql`):** Tạo sẵn **3 rạp**, **12 phòng chiếu** (mỗi phòng **120 ghế**), **20 phim**, **4,500 suất chiếu** trải trên 75 ngày, và **6,000 tài khoản khách hàng** (`loadtest-{1..6000}@loadtest.local`, dùng chung BCrypt hash tính sẵn). Trong đó:
  - **40 suất chiếu đầu tiên** (`RESERVED_SHOWTIMES`) dành riêng cho `contention` và `race` (mỗi step lấy 1 suất chiếu mới).
  - **535,200 cặp suất chiếu/ghế** còn lại cấp phát tuyến tính cho `book` (`SLOT_OFFSET + iterationInTest`).
- **Bộ 5 tiêu chí đánh giá mỗi step (`loadtest/report.py` — `verdict()`):** Một step chỉ được công nhận **`held`** khi đồng thời thỏa mãn trong suốt 60 giây:
  1. `p95` latency của các request gắn tag `phase:load` **$\le 200\text{ ms}$** (`MAX_P95_MS = 200`).
  2. Tỷ lệ lỗi ngoài dự kiến (`http_req_failed{phase:load}`) **$\le 1\%$** (`MAX_ERROR_RATE = 0.01`).
  3. Tỷ lệ `checks` đạt **$\ge 99\%$** (`MIN_CHECK_RATE = 0.99`).
  4. `dropped_iterations` **$= 0$** (k6 không thiếu VU để khởi chạy đúng arrival rate).
  5. Throughput thực đạt **$\ge 95\%$** tốc độ mục tiêu (`MIN_ACHIEVED = 0.95`).

**Kết quả Capacity Baseline Phase 1 (trên 2 lần chạy độc lập tại Kaggle, commit `4d40ac3`, PostgreSQL 14.24, Hikari pool 10):**

| Scenario | Max Sustainable Throughput (Run 1 / Run 2) | First Broke (it/s) | Tầng quá tải đầu tiên được ghi nhận |
| --- | --- | --- | --- |
| `account` | 1,200 / 1,200 it/s | 1,600 / 1,600 | Hàng đợi ứng dụng (Tomcat threads 70–200, Hikari pending 74–187) |
| `browse` | 400 / 400 it/s | 600 / 600 | Chưa kết luận được do chính k6 bão hòa 92–93% trên 1 core |
| `book` | 50 / `none` it/s | 75 / 50 | `dropped_iterations`, nghi ngờ đĩa / `iowait` (6–12%) |
| `contention` | 200 / 400 it/s | 300 / 600 | Tranh chấp PostgreSQL & ứng dụng quanh truy vấn trạng thái ghế |
| `race` | 200 / 300 it/s | 300 / 400 | Tranh chấp PostgreSQL quanh ghế + lock wait ở Run 1 |

### 1.2. Các luồng nghiệp vụ có trong bộ test Phase 1

Tại thời điểm kết thúc Phase 1, bộ loadtest bao phủ **5 luồng nghiệp vụ chính** cùng 1 script chuẩn bị token (`login.js`), phân tách tập khách hàng để tránh nhiễu chéo:

| Scenario (`loadtest/k6/`) | Luồng nghiệp vụ được mô phỏng | Endpoint & Method | Request / Iteration | Nhóm khách hàng | Mục tiêu đo |
| --- | --- | --- | --- | --- | --- |
| `account.js` | Khách hàng đọc thông tin tài khoản cá nhân | `GET /api/me` | 1 | `1..2000` | Chi phí xác thực JWT + 1 truy vấn `SELECT` theo `id` (Baseline read-auth) |
| `browse.js` | Khách vãng lai xem lịch chiếu theo ngày và mở sơ đồ ghế | `GET /api/showtimes?date=...` -> `GET /api/showtimes/{id}/seats` | 2 | Không cần (Public) | Thông lượng đọc danh mục + join trạng thái ghế hiện hành (120 ghế/phòng) |
| `book.js` | Khách hàng chọn 1 ghế trống, giữ chỗ (`PENDING`) rồi thanh toán ngay (`CONFIRMED`) | `POST /api/bookings` -> `POST /api/bookings/{id}/payment` | 2 | `1..2000` | Toàn bộ luồng ghi tạo đơn + chiếm ghế + xác nhận đồng bộ Phase 1 |
| `contention.js` | Nhiều khách tranh nhau đặt 1 trong 10 ghế cố định đang bị giữ sẵn | `POST /api/bookings` (không hủy) | 1 | `2001..4000` | Chi phí xử lý xung đột `409 Conflict` khi đụng ghế đã có người giữ |
| `race.js` | Nhiều khách đua giành 10 ghế trống; bên thắng hủy đơn ngay để trả ghế lại cuộc đua | `POST /api/bookings` (đo) + `DELETE /api/bookings/{id}` (không đo) | 1 | `4001..6000` | Áp lực khóa hàng, retry deadlock (`ADR 0004`) và tính toàn vẹn không trùng ghế |

```mermaid
flowchart LR
    subgraph PREP["Chuan bi (Khong tinh vao metric LOAD)"]
        SEED["seed.sql\n(3 rap, 12 phong, 4.500 suat, 6.000 khach)"]
        LOGIN["login.js\nPOST /api/auth/login -> tokens.json"]
        SETUP["setup()\nGET /api/showtimes & seat map"]
    end

    subgraph MEASURED["5 Scenarios do tai (tag phase:load)"]
        ACC["account.js\nGET /api/me"]
        BRW["browse.js\nGET showtimes -> GET seats"]
        BOOK["book.js\nPOST bookings -> POST payment (dong bo)"]
        CONT["contention.js\nPOST bookings (10 ghe co dinh, giu nguyen)"]
        RACE["race.js\nPOST bookings -> winner DELETE (unmeasured)"]
    end

    subgraph VERIFY["Hau kiem & Danh gia"]
        SQL["Kiem tra SQL\nbooked_seat = 201 - abandoned\n0 ghe trung"]
        REP["report.py\np95 <= 200ms, err <= 1%, check >= 99%\ndropped = 0, achieved >= 95%"]
    end

    SEED --> LOGIN --> SETUP
    SETUP --> ACC & BRW & BOOK & CONT & RACE
    BOOK & CONT & RACE --> SQL --> REP
```

### 1.3. Những gì bộ loadtest Phase 1 bỏ qua hoặc miễn trừ

Để cô lập phép đo năng lực chịu tải ở Phase 1, bộ test chủ động **miễn trừ** hoặc **chưa bao phủ** 3 nhóm yếu tố sau:

#### Nhóm A — Lỗi nghiệp vụ dự kiến được miễn trừ khỏi tỷ lệ lỗi (`http_req_failed`)
1. **Các phản hồi `409 Conflict` trong `contention` và `race`:** Được đăng ký qua `http.expectedStatuses(201, 409)` và phân loại bằng `k6/lib/conflicts.js` thành 4 nguyên nhân hợp lệ:
   - `seat`: `seatIds` khác rỗng trùng với ghế yêu cầu.
   - `free_again`: `seatIds` là mảng rỗng `[]` (bên thắng đã bỏ đơn trước khi bên thua kịp đọc lại).
   - `pending_customer`: khách hàng đang có sẵn một đơn `PENDING`.
   - `busy`: thua deadlock 2 lần liên tiếp (`ADR 0004`).
2. **Các `busy 409` trong `book.js`:** Khi nhiều request ghi đụng khóa deadlock lúc dọn hold, `book.js` đếm riêng vào metric `busy_conflicts` và bỏ qua iteration đó thay vì tính là lỗi hệ thống.
3. **Cạn dữ liệu seed (`seats_exhausted`):** Nếu step `6,400 it/s` chạy hết 535,200 cặp suất/ghế, iteration kết thúc sớm và đánh dấu step là `exhausted` (không tính là `broke`).

#### Nhóm B — Thao tác chuẩn bị và dọn dẹp nằm ngoài phép đo (`untagged`)
1. **Xác thực mật khẩu (`BCrypt`):** `login.js` chạy 1 lần trước bài test để lưu tối đa 2,000 JWT (hạn 1 giờ), nên chi phí CPU của `BCrypt` không xuất hiện trong bất kỳ scenario nào.
2. **Hủy giữ chỗ trong `race.js`:** Lệnh `DELETE /api/bookings/{id}` của bên thắng không gắn tag `LOAD` nên latency và thông lượng của thao tác giải phóng ghế không bị tính vào ngưỡng `p95 <= 200ms`.

#### Nhóm C — Kịch bản nghiệp vụ & kịch bản gây lỗi hoàn toàn vắng mặt ở Phase 1
1. **Thanh toán bất đồng bộ (Async Payment Flow):** Không có bước tạo checkout session với PSP, không có `GET /api/bookings/{id}/payment` (read polling sau redirect), không có `POST /api/payments/webhook/{provider}`, và không có job đối soát `PaymentReconciliationJob`.
2. **Tranh chấp & Idempotency khi thanh toán:** Không có tình huống một khách hàng gọi `POST /api/bookings/{id}/payment` đồng thời nhiều lần (double-click / retry) hoặc gặp timeout tạo trạng thái `UNKNOWN`.
3. **Đặt nhiều ghế trong một đơn (`Multi-seat Booking`):** Toàn bộ `book`, `contention`, `race` chỉ đặt đúng `seatIds: [seatId]` (1 ghế/đơn); chưa kiểm tra hiệu năng khóa nhiều dòng `booked_seat` hoặc tình huống 1 ghế trong nhóm bị chiếm.
4. **Thanh toán trễ & Hủy suất chiếu (`Late Payment` & `Showtime Cancellation`):** Không có kịch bản webhook đến đúng ranh giới `now == expiresAt`, webhook đến sau khi khách khác đã lấy ghế, hay Admin gọi `POST /api/showtimes/{id}/cancellation` tạo `RefundRequest` chạy song song với luồng đặt vé/thanh toán.
5. **Hoàn tiền thực tế (`Refund Worker`):** Không có tác vụ nền claim `refund_request` (`FOR UPDATE SKIP LOCKED`), `lease_token` fencing, hay retry hoàn tiền khi PSP lỗi.
6. **Kiểm thử lỗi bảo mật, dữ liệu đầu vào xấu & giới hạn pha 2/C:** Không có kịch bản bắn sai chữ ký HMAC (`401`), payload sai (`400`), truy cập chéo booking người khác (`404`), chưa có rate limiting (`429`), hold quota, hay xác minh email (`403 EMAIL_NOT_VERIFIED` — thuộc phạm vi Nhánh C).

### 1.4. Điểm đứt gãy hợp đồng trực tiếp khi áp dụng mã nguồn Phase 2/B

Nếu chạy nguyên trạng `loadtest/k6/book.js` hiện tại lên hệ thống Phase 2/B, scenario `book` sẽ **thất bại 100%** tại dòng 70–74 vì thay đổi hợp đồng API của Phase 2/B:

- **Phase 1 (`book.js` kỳ vọng):** `POST /api/bookings/{id}/payment` trả `200 OK` với `BookingResponse` có `status = "CONFIRMED"`.
- **Phase 2/B (thực tế triển khai):** `POST /api/bookings/{id}/payment` trả `201 Created` (nếu tạo `PaymentAttempt` mới) hoặc `200 OK` (nếu tái sử dụng) với `PaymentResponse` (`paymentStatus = "PENDING"`, `bookingStatus = "PENDING"`, kèm `checkoutUrl` và `merchantReference`). Đơn chỉ chuyển `CONFIRMED` sau khi nhận webhook hợp lệ tại `POST /api/payments/webhook/{provider}` hoặc qua đối soát.

### 1.5. Chú thích nguyên nhân các ca test fail & lỗi `404 Not Found` khi chạy với Phase 2

Khi chạy kiểm thử (bao gồm bộ script Postman hoặc các kịch bản test tích hợp/tải viết cho Phase 2/B), cần phân biệt rõ nguyên nhân gây fail và đặc biệt là các tình huống trả về **`404 Not Found` do sai endpoint / sai path / thiếu resource hoặc identify**:

| Ngữ cảnh gặp lỗi | Endpoint / Biểu hiện thực tế | Mã HTTP trả về | Nguyên nhân gốc rễ khi chạy với Phase 2 |
| --- | --- | --- | --- |
| **Gọi sai đường dẫn hoặc thiếu `{id}` trên URL (Postman `ADMIN Flow` cũ)** | `GET /api/auditoriums/` (rỗng `{{auditoriumId}}`), `POST /api/showtimes//cancellation` (rỗng `{{showtimeId}}`), hoặc `DELETE /api/showtimes/` | **`404 Not Found`** (`No static resource`) | Bước `Delete Cinema` / `Delete Auditorium` / `Delete Movie` xóa mất ID dùng chung ngay trước các bước sau, khiến `Create Auditorium` và `Create Showtime` lỗi `404` và không gán được biến. Khi biến rỗng `""`, URL ghép bị thiếu UUID path segment nên Spring MVC không match được controller nào. |
| **Gọi nhầm tên endpoint mới ở Phase 2/B** | Gọi số nhiều `/api/bookings/{id}/payments`, hoặc `/api/payments/webhook` thiếu `/{provider}`, hoặc `/api/admin/refunds` (không tồn tại) | **`404 Not Found`** | Hợp đồng OpenAPI Phase 2/B định nghĩa chính xác 3 endpoint mới là `POST/GET /api/bookings/{id}/payment` (số ít) và `POST /api/payments/webhook/{provider}` (bắt buộc `{provider}`). Không có endpoint `/api/admin/refunds`. |
| **Sai `{provider}` trên Webhook** | `POST /api/payments/webhook/sepay` khi app đang cấu hình `PAYMENT_PROVIDER=fake` (hoặc ngược lại) | **`404 Not Found`** | `PaymentService.handleWebhook` kiểm tra `provider` truyền trên path phải khớp `gateway.providerCode()` đang active trong `PaymentConfig`; lệch provider sẽ bị từ chối với `NotFoundException` (`404`). |
| **Đọc trạng thái thanh toán trước khi khởi tạo** | `GET /api/bookings/{id}/payment` trên booking `PENDING` vừa giữ ghế xong hoặc thuộc khách hàng khác | **`404 Not Found`** (`code: "PAYMENT_NOT_FOUND"` hoặc không lộ tài nguyên) | Ở Phase 2/B, bản ghi `payment_attempt` chỉ được tạo khi gọi `POST /api/bookings/{id}/payment`; gọi `GET .../payment` trước đó trả `404 PAYMENT_NOT_FOUND`, và truy cập chéo booking người khác trả `404` để chống IDOR. |
| **Chạy lại kịch bản `409` trên tài nguyên đã xóa** | `DELETE /api/cinemas/{{cinemaId}}` hoặc `DELETE /api/movies/{{movieId}}` sau khi đã chạy `Delete` trước đó | **`404 Not Found`** (thay vì `409`) | Các service (`CinemaService.delete`, `MovieService.delete`, `AuditoriumService.create`) đều gọi `get(id)` đầu tiên; nếu tài nguyên đã bị xóa ở bước trước thì ném `NotFoundException` (`404`) trước khi kiểm tra ràng buộc phụ thuộc (`409`) hoặc validation layout (`400`). |
| **Chạy `loadtest/k6/book.js` của Phase 1 trên Phase 2/B** | `POST /api/bookings/{id}/payment` | **`201 Created`** (fail check `status === 200` và `CONFIRMED`) | Đường dẫn endpoint giữ nguyên nên **không gặp `404`**, nhưng fail toàn bộ check trong `book.js` do Phase 2/B chuyển sang trả `201` + `PaymentResponse` (`PENDING`) thay vì `200` + `BookingResponse` (`CONFIRMED`). |

> [!NOTE]
> Trong bộ Postman đã hiệu chỉnh ([cinema.postman_collection.json](../../../../postman/cinema.postman_collection.json)), các lỗi `404` dây chuyền trên đã được xử lý bằng cách dùng biến tạm `temp*Id` cho thao tác `DELETE (204)`, tách đúng thứ tự `ADMIN Setup → USER Booking/Checkout → Webhook & Showtime Cancellation`, và tự động ký `X-Fake-Signature` trước khi gọi webhook.

---

## 2. Kế hoạch Trọng tâm Kiểm thử cho Phase 2/B

Đối chiếu với kế hoạch nghiệm thu trong [05-kich-ban-kiem-thu.md](../../05-kich-ban-kiem-thu.md) (`BT-01`–`BT-09`, `IT-01`–`IT-03`) và các thành phần đã hoàn thiện trong [final_review-phase-2-b.md](final_review-phase-2-b.md), chiến lược kiểm thử của Phase 2/B được chia làm **2 tầng bổ trợ nhau**:

### 2.1. Chiến lược Phân tầng Kiểm thử (Test Pyramid)

1. **Tầng 1 — Functional, Concurrency & Fault-Injection (Đã hoàn tất 156/156 tests PASS):**
   - Chạy bằng JUnit 5 + Spring Boot Test + **Testcontainers PostgreSQL 17** với `Clock` có thể điều khiển (`BusinessConfig`) và `FakePaymentAdapter` hỗ trợ tiêm lỗi (**fault injection**).
   - Chịu trách nhiệm xác minh tuyệt đối các điều kiện biên thời gian và lỗi tất định khó tái hiện dưới tải ngẫu nhiên: `BT-01` (adapter contract & SePay Sandbox), `BT-02` (migration `V10`, `booking_item` vs `booked_seat`, `LEGACY_SIMULATED`), `BT-03`–`BT-04` (idempotency & phục hồi `UNKNOWN`), `BT-05`–`BT-07` (HMAC, deduplication, late payment `now == expiresAt`, race với Admin cancel), `BT-08`–`BT-09` (`RefundWorker` crash recovery, `lease_token`, query-before-retry).
2. **Tầng 2 — Loadtest & Capacity Verification mở rộng trên k6 (Trọng tâm kế hoạch tiếp theo):**
   - Giữ lại `account`, `browse`, `contention`, `race` để đối chiếu hồi quy (**regression check**) với baseline Phase 1 (đảm bảo việc tách `booking_item` + `booked_seat` và bỏ xóa vật lý `booking` không làm sụt giảm throughput của `browse`, `contention`, `race`).
   - Cập nhật `book.js` và bổ sung các scenario mới nhắm thẳng vào **5 điểm nóng kiến trúc** của Phase 2/B.

### 2.2. Các kịch bản Loadtest trọng tâm cho Phase 2/B

| Mã / Tên Scenario | Trạng thái | Luồng thao tác & Cấu hình chạy | Điểm nóng kiến trúc cần kiểm chứng |
| --- | --- | --- | --- |
| `book` (Async) | **Cập nhật bắt buộc** | `POST /api/bookings` -> `POST /api/bookings/{id}/payment` (`201`, lấy `merchantReference`, `amount`) -> `POST /api/payments/webhook/fake` (tự ký HMAC-SHA256 bằng `FAKE_PAYMENT_WEBHOOK_SECRET`) -> `GET /api/bookings/{id}/payment` (kiểm `bookingStatus == "CONFIRMED"`). | Chi phí tổng hợp của cả 4 bước bất đồng bộ: chèn `payment_attempt`, lưu `payment_event`, `Global Lock Ordering`, và `cache.evict`. |
| `payment_poll` | **Bổ sung mới** | Tạo trước tập booking đã thanh toán / đang chờ -> bắn tải đọc cao vào `GET /api/bookings/{id}/payment`. Chạy **A/B Benchmark**: `PAYMENT_REDIS_ENABLED=false` (`NoOpPaymentStatusCache`) so với `PAYMENT_REDIS_ENABLED=true` (`RedisPaymentStatusCache`, TTL `PT5S`). | Đo mức giảm tải PostgreSQL (`pg_stat_statements`, CPU DB) khi bật Redis read-through cache, và kiểm tra không có stale data sau webhook (`cache.evict`). |
| `payment_idempotency` | **Bổ sung mới** | Nhiều VU cùng gọi đồng thời `POST /api/bookings/{id}/payment` trên một tập nhỏ `PENDING` booking. | Kiểm chứng `uq_payment_attempt_booking_active` và cơ chế `rollback-then-read`: đúng **1** `201 Created`, các request trùng trả `200 OK` với **cùng `merchantReference`**, **0 lỗi 5xx** hay deadlock thoát ra ngoài. |
| `webhook_ingest` | **Bổ sung mới** | Gửi hỗn hợp traffic webhook tới `POST /api/payments/webhook/fake`: (a) event hợp lệ mới, (b) event trùng `(provider, event_id)`, (c) event cũ sau `SUCCEEDED`, (d) mẫu sai chữ ký HMAC (`401`, không tính lỗi hệ thống nếu gắn expectedStatuses). | Đo khả năng chịu tải của Transactional Inbox (`payment_event`), kiểm tra `IGNORED_DUPLICATE` / `IGNORED_STALE` không làm lùi `SUCCEEDED`, và không lộ dữ liệu nhạy cảm vào `sanitized_payload`. |
| `refund_drain` | **Bổ sung mới** | Chuẩn bị suất chiếu có hỗn hợp đơn `CONFIRMED (GATEWAY)` và `CONFIRMED (LEGACY_SIMULATED)` -> Admin gọi `POST /api/showtimes/{id}/cancellation` -> bật `PAYMENT_WORKERS_ENABLED=true` và chạy song song với tải nền `browse`/`book`. | Đo tốc độ xả hàng đợi `refund_request` qua `FOR UPDATE SKIP LOCKED`, đảm bảo 100% đơn `GATEWAY` về `REFUNDED` với đúng 1 lệnh hoàn, đơn `LEGACY_SIMULATED` về `REFUNDED` không gọi PSP, và không làm nghẽn pool DB của luồng đặt vé. |

### 2.3. Flowchart Quy trình Thực thi Loadtest & Kiểm chứng SQL Invariants Phase 2/B

```mermaid
flowchart TD
    START["Khoi dong PostgreSQL 17 + Flyway V1..V10\n(+ Redis 7 neu chay A/B Cache)"] --> SEED["Chay loadtest/seed.sql\n& login.js lay tokens.json"]
    SEED --> CONFIG["Chon profile Phase 2/B:\nPAYMENT_PROVIDER=fake\nPAYMENT_WORKERS_ENABLED=true/false\nPAYMENT_REDIS_ENABLED=false vs true"]

    CONFIG --> REG["Chay nhom hoi quy Phase 1\n(account, browse, contention, race)"]
    CONFIG --> NEWB["Chay nhom trong tam Phase 2/B\n(book-async, payment_poll, payment_idempotency, webhook_ingest, refund_drain)"]

    REG & NEWB --> SQLCHECK["Hau kiem SQL Invariants tren PostgreSQL"]

    subgraph INV["Cac bat bien SQL bat buoc dung = 0 vi pham"]
        I1["1. Khong co >1 active/succeeded PaymentAttempt tren 1 booking"]
        I2["2. Khong co (provider, event_id) trung lap trong payment_event"]
        I3["3. Khong co booked_seat nao gan voi booking EXPIRED / CANCELLED / REFUNDED"]
        I4["4. Moi booking CONFIRMED (GATEWAY) huy suat co dung 1 refund_request; LEGACY_SIMULATED = 0"]
        I5["5. So luong booked_seat = tong CONFIRMED + PENDING con han, 0 ghe trung"]
    end

    SQLCHECK --> INV
    INV --> REPORT["report.py + charts.py\nSo sanh Max Sustainable Throughput & p95 voi Baseline Phase 1"]
```

### 2.4. Điều chỉnh Bộ tiêu chí Đánh giá (`report.py`) cho Phase 2/B

Để `report.py` đánh giá chính xác các kịch bản mới mà không báo sai:
- Giữ nguyên 5 ngưỡng cốt lõi (`p95 <= 200ms`, `errors <= 1%`, `checks >= 99%`, `dropped = 0`, `achieved >= 95%`), đồng thời tách rõ ngưỡng đo cho **luồng đồng bộ phía người dùng** (HTTP API) khỏi **thời gian hội tụ bất đồng bộ** (worker drain SLA cho `refund_drain`).
- Bổ sung danh sách `expectedStatuses` theo từng scenario mới:
  - `webhook_ingest`: cho phép `401` đối với các request cố tình gửi sai chữ ký HMAC trong tập mẫu kiểm thử bảo mật (đếm vào counter riêng `rejected_signature_401`).
  - `payment_idempotency`: `201` và `200` đều hợp lệ, nhưng bắt buộc `check()` toàn bộ phản hồi trên cùng `bookingId` phải trả về **duy nhất 1 `merchantReference`**.

---

## 3. Danh sách Kịch bản Hành vi Người dùng (User Behavior Scenarios)

Để kiểm thử sát với hành vi thực tế trong môi trường sản xuất (bao gồm cả thao tác của Khách hàng, sự cố từ PSP/mạng, thao tác Admin và Worker nền), hệ thống kịch bản được chuẩn hóa thành **13 hành vi (`UB-01` → `UB-13`)**.

### 3.1. Sơ đồ tổng hợp Hành trình Hành vi Người dùng & Phản ứng Hệ thống

```mermaid
flowchart TD
    U1["UB-01..06: Khach hang\nGiu ghe -> Checkout / Double-click / Bo don"] --> CHECK{"Trang thai Booking\n& Lock Ordering"}

    CHECK -->|"UB-04: Bo don truoc thanh toan"| CANCEL_PEND["Booking -> CANCELLED\nXoa booked_seat, giu booking_item"]
    CHECK -->|"UB-02: Double-click POST /payment"| IDEM["uq_payment_attempt_booking_active\nTra 200 OK cung merchantReference"]
    CHECK -->|"UB-08: PSP Timeout / 5xx"| UNK["PaymentAttempt -> UNKNOWN\nRetry goi queryPayment() truoc khi tao moi"]
    CHECK -->|"UB-01: Checkout thanh cong (201)"| PEND["PaymentAttempt -> PENDING\nKhach chuyen sang trang PSP"]

    PEND -->|"UB-03: Khach F5 / Poll lien tuc"| POLL["GET /api/bookings/{id}/payment\nRedis fail-open cache (hoac PostgreSQL)"]
    PEND -->|"UB-06: PSP bao FAILED / EXPIRED"| RETRY["Attempt -> FAILED/EXPIRED\nCho phep mo attempt moi neu Hold con han"]

    PSP["UB-07, UB-09: PSP Webhook\nPOST /api/payments/webhook/{provider}"] --> SIG{"Kiem tra HMAC\n& Transactional Inbox"}
    SIG -->|"UB-09: Sai chu ky"| R401["401 Unauthorized"]
    SIG -->|"UB-07: Trung event_id / Stale"| IGN["ACK 200 (IGNORED_DUPLICATE / IGNORED_STALE)"]
    SIG -->|"UB-09: Sai amount / currency"| MIS["payment_event -> MISMATCH_REVIEW\nKhong confirm ve"]
    SIG -->|"Hop le SUCCEEDED"| RACE{"Khoa Showtime -> Booking -> Attempt\nLay Clock now sau khi giu khoa"}

    RACE -->|"Con han (now < expiresAt)\n& Showtime SCHEDULED & con ghe"| CONF["Booking -> CONFIRMED\nEvict cache"]
    RACE -->|"UB-05: now >= expiresAt / mat ghe\nhoac UB-10: Suat da CANCELLED"| REF["Giai phong ghe (neu con)\nTao RefundRequest (REQUESTED)"]

    ADM["UB-10: Admin huy suat chieu"] -->|"GATEWAY CONFIRMED"| REF
    ADM -->|"LEGACY_SIMULATED CONFIRMED"| LEG["Booking -> REFUNDED\nKhong tao RefundRequest"]

    REF --> WORK["UB-13: RefundWorker\nSKIP LOCKED + lease_token + Query-before-Retry"]
    WORK -->|"PSP hoan thanh cong"| DONE["RefundRequest -> SUCCEEDED\nBooking -> REFUNDED + Evict cache"]
```

### 3.2. Chi tiết 13 Kịch bản Hành vi Người dùng (`UB-01` → `UB-13`)

#### Nhóm 1 — Hành vi Khách hàng (`Customer`)

- **`UB-01` · Đặt vé & Thanh toán chuẩn đầu–cuối (Happy Path):**
  - *Hành vi:* Khách đã đăng nhập giữ ghế (`POST /api/bookings`), gọi khởi tạo thanh toán (`POST /api/bookings/{id}/payment`), thanh toán thành công trên PSP, hệ thống nhận webhook `SUCCEEDED`, khách mở lại màn hình kết quả (`GET /api/bookings/{id}/payment`).
  - *Kỳ vọng:* `201 Created` ở lần gọi thanh toán đầu tiên, webhook ACK `200`, `bookingStatus = CONFIRMED`, `paymentStatus = SUCCEEDED`, giữ nguyên `booked_seat` và `booking_item`.
- **`UB-02` · Bấm nút Thanh toán liên tục / Mạng chập chờn retry client (Double-Click / Concurrent Checkout):**
  - *Hành vi:* Khách bấm nút thanh toán 2–5 lần liên tiếp hoặc gửi đồng thời nhiều request `POST /api/bookings/{id}/payment` cho cùng 1 booking.
  - *Kỳ vọng:* Duy nhất 1 bản ghi `payment_attempt` hoạt động trong DB; request đầu trả `201`, các request còn lại trả `200 OK` cùng `merchantReference` và `checkoutUrl`.
- **`UB-03` · Làm mới trang liên tục sau khi quay lại từ PSP (Read Polling Storm):**
  - *Hành vi:* Sau khi redirect về `returnUrl`, trình duyệt của khách poll `GET /api/bookings/{id}/payment` mỗi 1–2 giây trong lúc chờ webhook.
  - *Kỳ vọng:* Luôn nhận snapshot đồng bộ mới nhất (`PENDING` -> `CONFIRMED` hoặc `REFUNDED`); khi bật Redis (`PAYMENT_REDIS_ENABLED=true`), các lượt đọc lặp trong TTL `PT5S` được phục vụ từ cache và bị `evict` ngay khi webhook cập nhật DB.
- **`UB-04` · Hủy giữ chỗ giữa chừng khi chưa thanh toán (Customer Abandonment):**
  - *Hành vi:* Khách tạo hold, có thể đã mở checkout (`PENDING`), sau đó bấm hủy giữ chỗ (`DELETE /api/bookings/{id}`).
  - *Kỳ vọng:* `204 No Content`; `booking.status` chuyển sang `CANCELLED` (không xóa vật lý); `booked_seat` được giải phóng cho khách khác đặt, nhưng `booking_item` và `payment_attempt` vẫn được giữ nguyên để truy vết.
- **`UB-05` · Thanh toán chậm sát giờ hết hạn hoặc khi ghế đã bị người khác đặt (Late Payment):**
  - *Hành vi:* Khách mở trang thanh toán nhưng chần chừ quét QR đúng lúc `now == expiresAt`, hoặc sau khi hold đã hết hạn và khách B đã giữ/mua ghế đó; hoặc khách vừa bấm hủy hold ở `UB-04` nhưng vẫn hoàn tất chuyển tiền ở tab PSP.
  - *Kỳ vọng:* Đơn của khách B và ghế của khách B giữ nguyên tuyệt đối; `payment_attempt` của khách A ghi nhận `SUCCEEDED`, `booking` của khách A ở trạng thái `EXPIRED`/`CANCELLED` và sinh đúng **1** `refund_request(reason = LATE_PAYMENT)` với số tiền khớp `booking_item`.
- **`UB-06` · Thanh toán thất bại/hết hạn tại PSP rồi thử thanh toán lại (Retry after Failed Attempt):**
  - *Hành vi:* Khách nhập sai thông tin hoặc hủy tại trang PSP khiến `payment_attempt` đầu tiên chuyển sang `FAILED` hoặc `EXPIRED` trong khi booking hold vẫn còn hiệu lực (`now < expiresAt`), sau đó khách bấm thanh toán lại.
  - *Kỳ vọng:* Vì `uq_payment_attempt_booking_active` chỉ khóa các trạng thái `('CREATED', 'PENDING', 'UNKNOWN', 'SUCCEEDED')`, khách được phép tạo `payment_attempt` mới (`201 Created`) trên cùng booking mà không phải giữ ghế lại từ đầu.

#### Nhóm 2 — Hành vi Cổng Thanh toán & Sự cố Mạng (`External PSP & Faults`)

- **`UB-07` · Webhook gửi lặp nhiều lần hoặc đến ngược thứ tự (Duplicate & Out-of-Order Webhook):**
  - *Hành vi:* PSP gửi lại cùng `(provider, event_id)` nhiều lần (retry do network), gửi 2 `event_id` khác nhau cho cùng giao dịch thành công, hoặc gửi muộn một sự kiện `FAILED` sau khi đơn đã `SUCCEEDED`.
  - *Kỳ vọng:* Tất cả đều trả `200 OK` (ACK idempotent) để PSP ngừng retry; `payment_event` lưu `IGNORED_DUPLICATE` hoặc `IGNORED_STALE`; trạng thái `SUCCEEDED` của `payment_attempt` và `CONFIRMED` của `booking` không bao giờ bị lùi.
- **`UB-08` · Mất phản hồi mạng khi tạo phiên checkout (Checkout Timeout -> `UNKNOWN` Recovery):**
  - *Hành vi:* PSP đã tạo giao dịch thành công nhưng kết nối HTTP trả về bị timeout/5xx khiến hệ thống không nhận được `checkoutUrl`, khách bấm thử thanh toán lại.
  - *Kỳ vọng:* `payment_attempt` chuyển sang `UNKNOWN`; khi khách gửi lại `POST /payment` (hoặc `PaymentReconciliationJob` chạy), hệ thống gọi `queryPayment(merchantReference)` để thu hồi `checkoutUrl` / xác nhận giao dịch cũ, tuyệt đối không mở giao dịch thu tiền thứ hai.
- **`UB-09` · Webhook giả mạo chữ ký hoặc sai lệch số tiền/tiền tệ (Spoofed Signature & Amount Mismatch):**
  - *Hành vi:* Kẻ tấn công gửi webhook với chữ ký HMAC sai; hoặc PSP gửi webhook hợp lệ chữ ký nhưng `amount` không khớp tổng tiền `booking_item` hoặc `currency != 'VND'`.
  - *Kỳ vọng:* Sai chữ ký trả `401 Unauthorized` và không ghi nhận xác nhận; sai lệch tiền/tiền tệ lưu `payment_event` với `processing_outcome = 'MISMATCH_REVIEW'` và **không** chuyển booking sang `CONFIRMED`.

#### Nhóm 3 — Hành vi Quản trị viên (`Admin Operations`)

- **`UB-10` · Hủy suất chiếu trong lúc khách đang thanh toán hoặc đã có cả đơn Phase 1 & Phase 2:**
  - *Hành vi:* Admin gọi `POST /api/showtimes/{id}/cancellation` khi suất chiếu đang chứa đồng thời đơn `PENDING`, đơn `CONFIRMED (GATEWAY)`, đơn `CONFIRMED (LEGACY_SIMULATED)`, và có thể trùng thời điểm một webhook `SUCCEEDED` đang bay tới.
  - *Kỳ vọng:* Nhờ `Global Lock Ordering`, không xảy ra deadlock hay bỏ sót; đơn `PENDING` về `CANCELLED` và nhả ghế; đơn `GATEWAY` chuyển `CANCELLED` + sinh đúng 1 `refund_request(SHOWTIME_CANCELLED)`; đơn `LEGACY_SIMULATED` chuyển thẳng `REFUNDED` mà không gọi PSP; webhook `SUCCEEDED` đến sau lệnh hủy suất cũng tự động sinh `refund_request(SHOWTIME_CANCELLED)`.
- **`UB-11` · Admin cố xóa suất chiếu đã từng phát sinh booking (`ADR 0006` Delete Guard):**
  - *Hành vi:* Admin gọi `DELETE /api/showtimes/{id}` đối với suất chiếu chỉ còn các đơn `EXPIRED`/`CANCELLED` (lịch sử).
  - *Kỳ vọng:* Bị chặn với `409 Conflict`, bảo toàn toàn vẹn lịch sử `booking`, `booking_item`, `payment_attempt` và `refund_request`.

#### Nhóm 4 — Bảo mật chéo tài khoản & Phục hồi Worker (`Security & Worker Recovery`)

- **`UB-12` · Truy cập trái phép giao dịch của khách hàng khác (Cross-Customer IDOR Probe):**
  - *Hành vi:* Khách B dùng JWT hợp lệ của mình gọi `POST` hoặc `GET /api/bookings/{bookingA_id}/payment`.
  - *Kỳ vọng:* Trả về `404 Not Found` (giấu sự tồn tại của tài nguyên theo chuẩn bảo mật chung) và không làm thay đổi trạng thái thanh toán của khách A.
- **`UB-13` · Worker hoàn tiền sập giữa chừng hoặc mất phản hồi từ PSP (Crash & Timeout Recovery):**
  - *Hành vi:* `RefundWorker` claim một `refund_request`, gọi PSP hoàn tiền thành công nhưng sập tiến trình trước khi commit `SUCCEEDED` (hoặc timeout HTTP khi gọi `createRefund`).
  - *Kỳ vọng:* Sau khi hết `lease_expires_at`, worker khác tái claim với `lease_token` mới; vì `attempt_count > 1`, worker buộc chạy `queryRefund(idempotencyKey)` trước khi retry (`Query-before-Retry`), thu hồi mã hoàn cũ và chốt `SUCCEEDED` -> `booking.status = REFUNDED` mà không bao giờ hoàn tiền 2 lần.

### 3.3. Bảng tổng hợp ánh xạ Kịch bản Hành vi (`UB-01` → `UB-13`)

| Mã UB | Tác nhân | Tóm tắt hành vi | Ánh xạ Nghiệm thu (`05-kich-ban`) | Hình thức kiểm thử phù hợp | Gợi ý tỷ trọng Workload k6 |
| --- | --- | --- | --- | --- | --- |
| `UB-01` | Customer | Giữ ghế -> checkout -> webhook -> xem kết quả | `BT-03`, `BT-05`, `IT-02` | k6 (`book` async) + Integration | ~60% luồng giao dịch |
| `UB-02` | Customer | Double-click / retry `POST /payment` | `BT-03` | k6 (`payment_idempotency`) + Integration | ~5–10% luồng thanh toán |
| `UB-03` | Customer | Poll `GET /payment` liên tục sau redirect | `BT-03`, mở rộng Redis | k6 (`payment_poll` A/B Redis) | Tải đọc cao (tách scenario riêng) |
| `UB-04` | Customer | Bỏ giữ chỗ trước khi thanh toán | `BT-02` | k6 (`race` / mở rộng `book`) + Integration | ~15–20% luồng đặt vé |
| `UB-05` | Customer | Thanh toán trễ (`now >= expiresAt` / mất ghế) | `BT-06` | Integration Test (`Clock` cố định) | Không phù hợp random load (biên thời gian) |
| `UB-06` | Customer | Thử lại sau khi attempt trước `FAILED`/`EXPIRED` | `BT-03`, `BT-04` | Integration Test + Postman | Tùy chọn trong kịch bản hỗn hợp |
| `UB-07` | PSP / Network | Webhook lặp `event_id` hoặc đến ngược thứ tự | `BT-05`, `IT-02` | k6 (`webhook_ingest`) + Integration | ~10–15% traffic webhook |
| `UB-08` | PSP / Network | Timeout tạo checkout -> `UNKNOWN` -> đối soát | `BT-04` | Integration Test (Fault Injection) | Không chạy trên k6 chuẩn (cần fault hook) |
| `UB-09` | Attacker / PSP | Sai chữ ký HMAC (`401`) / sai `amount` (`MISMATCH_REVIEW`) | `BT-05` | k6 (`webhook_ingest` mẫu 401) + Integration | ~1–2% mẫu nhiễu webhook |
| `UB-10` | Admin | Hủy suất chiếu có `GATEWAY` + `LEGACY_SIMULATED` song song webhook | `BT-07`, `BT-09`, `IT-02` | k6 (`refund_drain`) + Integration | Theo đợt sự kiện (burst event) |
| `UB-11` | Admin | Cố xóa suất chiếu có lịch sử booking (`409`) | `BT-02`, `ADR 0006` | Integration Test (`ShowtimePersistenceTest`) | Không cần lặp trong k6 |
| `UB-12` | Attacker / User B | Gọi `POST`/`GET` payment trên booking của User A (`404`) | `BT-03` | Integration Test (`PaymentApiAndConcurrencyTest`) | Không cần lặp trong k6 |
| `UB-13` | Worker / PSP | Crash sau claim / timeout khi gọi `createRefund` | `BT-08`, `BT-09` | Integration Test (`RefundWorkerAndEndToEndTest`) + `refund_drain` | Theo dõi convergence SLA ở `refund_drain` |
