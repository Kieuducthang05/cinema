# Phase 1 và bản tích hợp A+B+C

[Phiên bản gốc `9358af1`](https://github.com/Kieuducthang05/cinema/commit/9358af15792b69837ed216fdd925c1b3509b941c) và [bản tích hợp `1abd201`](https://github.com/Kieuducthang05/cinema/commit/1abd2019546cdb2159aaec83f12a7c52bdb52cec) chạy lần lượt trong [cùng phiên Kaggle riêng tư](https://www.kaggle.com/code/kieuducthang/cinema-phase1-main-four-scenarios/versions/1).

**Bản tích hợp đọc sơ đồ ghế nhanh hơn và xử lý được nhiều lượt tranh ghế hơn. Đặt vé trọn luồng chậm hơn.** Với 12 người dùng ảo (VU), số đơn xác nhận mỗi giây giảm từ 205,00 xuống 91,27. Khi nhắm tới 100 luồng/giây, p95 toàn luồng đặt vé tăng từ 765 ms lên 1.965 ms. Kết quả liên quan đến cả thay đổi nghiệp vụ và cách triển khai.

[Dữ liệu CSV](pair.csv) · [JSON gốc từ Kaggle](pair.json) · [Notebook đã chạy](cinema-pair.ipynb)

![Biểu đồ Phase 1 và bản tích hợp A+B+C](comparison.vi.svg)

[Biểu đồ toàn màn hình](comparison.vi.svg) · [So sánh riêng phần A](../a-only/comparison.vi.md)

## Mức thay đổi

Mỗi cột so sánh hai bản trong cùng chế độ tải. Tỷ lệ thay đổi bằng (bản tích hợp / bản gốc − 1) × 100%, tính trên số chưa làm tròn. Thông lượng cao hơn có lợi khi công việc mỗi lượt tương đương. P95 và SQL/luồng thấp hơn nghĩa là độ trễ và số lệnh giảm.

| Kịch bản | Thông lượng với 12 VU | P95 HTTP ở 100 luồng/s | P95 cả luồng ở 100 luồng/s | SQL/luồng ở 100 luồng/s |
|---|---:|---:|---:|---:|
| `browse` | 25,7% | -38,3% | -26,7% | -40,0% |
| `book` | -55,5% | 202,2% | 156,9% | 200,0% |
| `contention` | 87,0% | -60,6% | -60,0% | -22,7% |
| `race` | 32,1% | -8,5% | -5,6% | -8,8% |

- **`browse`** lấy danh sách suất rồi đọc một sơ đồ 120 ghế. Ở tải cố định, mỗi lượt giảm từ 5 xuống 3 lệnh SQL. Cả hai bản đều phục vụ đủ tải.
- **`book`** giữ một ghế riêng rồi thanh toán. Bản gốc gọi 2 HTTP request để giữ và xác nhận giả lập. Bản tích hợp gọi 4 request để giữ, tạo giao dịch, gửi webhook giả lập có chữ ký và đọc lại vé. Cả hai đều kết thúc bằng đơn `CONFIRMED`. Một đơn dùng 12 và 36 lệnh SQL tương ứng. P95 cả luồng phản ánh rõ hơn thời gian khách chờ so với p95 từng request.
- **`contention`** tranh 10 ghế trên cùng một suất. Người thắng giữ ghế. Hai bản đều có 10 lượt thành công trong mỗi bước đo chính. Phần lớn thông lượng là phản hồi từ chối hợp lệ.
- **`race`** nhả ghế ngay khi giữ thành công. Với 12 VU, số lượt thử mỗi giây tăng 32,1% nhưng số lần giữ rồi nhả thành công mỗi giây giảm từ 235,80 xuống 191,27. Ở tải cố định, số lần giữ thành công giảm từ 1.964 xuống 1.105 trên 2.001 lượt. Tỷ trọng xung đột khác nhau làm thay đổi cả p95 và số lệnh SQL trung bình.

## Tải cố định · 100 luồng/giây trong 20 giây

| Kịch bản | Bản | Luồng/s | HTTP p95 (ms) | P95 cả luồng (ms) | Lệnh SQL | SQL/luồng | Lỗi HTTP | Lượt bỏ |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `browse` | `9358af1` | 100,05 | 7,24 | 15,00 | 10005 | 5,00 | 0,000% | 0 |
| `browse` | `1abd201` | 100,05 | 4,47 | 11,00 | 6003 | 3,00 | 0,000% | 0 |
| `book` | `9358af1` | 98,70 | 241,69 | 764,70 | 23688 | 12,00 | 0,000% | 27 |
| `book` | `1abd201` | 81,20 | 730,44 | 1964,55 | 58464 | 36,00 | 0,000% | 377 |
| `contention` | `9358af1` | 100,05 | 19,86 | 20,00 | 17421 | 8,71 | 0,000% | 0 |
| `contention` | `1abd201` | 100,05 | 7,82 | 8,00 | 13468 | 6,73 | 0,000% | 0 |
| `race` | `9358af1` | 100,05 | 11,19 | 18,00 | 23901 | 11,94 | 0,000% | 0 |
| `race` | `1abd201` | 100,05 | 10,25 | 17,00 | 21790 | 10,89 | 0,000% | 0 |

Cả hai bản đều có **0% lỗi HTTP ngoài dự kiến**. Riêng `book`, k6 bỏ 27 lượt trên bản gốc và 377 lượt trên bản tích hợp vì không có VU rảnh để khởi chạy đúng lịch. Thông lượng thực hiện lần lượt là 98,70 và 81,20 đơn/giây. Các lượt chưa khởi chạy không có mẫu HTTP và không góp vào p95. Kịch bản có thể ghi nhận 2.001 lượt do k6 phát một lượt ở biên thời gian.

## Tải đồng thời · 12 VU trong 15 giây

Mỗi VU bắt đầu lượt mới khi lượt trước kết thúc. Cách này cho phép so thông lượng ở cùng số người dùng hoạt động. Tổng số lệnh SQL ở đây còn phụ thuộc số lượt đã xử lý.

| Kịch bản | Bản | Luồng/s | HTTP p95 (ms) | P95 cả luồng (ms) | Lệnh SQL | SQL/luồng | Lỗi HTTP | Lượt bỏ |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `browse` | `9358af1` | 389,80 | 29,82 | 49,00 | 29235 | 5,00 | 0,000% | 0 |
| `browse` | `1abd201` | 489,93 | 22,74 | 39,00 | 22048 | 3,00 | 0,000% | 0 |
| `book` | `9358af1` | 205,00 | 51,63 | 84,00 | 36900 | 12,00 | 0,000% | 0 |
| `book` | `1abd201` | 91,27 | 59,59 | 168,60 | 49284 | 36,00 | 0,000% | 0 |
| `contention` | `9358af1` | 732,73 | 30,63 | 31,00 | 59499 | 5,41 | 0,000% | 0 |
| `contention` | `1abd201` | 1370,13 | 17,22 | 18,00 | 70384 | 3,42 | 0,000% | 0 |
| `race` | `9358af1` | 360,80 | 39,11 | 53,00 | 59319 | 10,96 | 0,000% | 0 |
| `race` | `1abd201` | 476,67 | 31,99 | 44,00 | 78922 | 11,04 | 0,000% | 0 |

## Đối soát tranh ghế

| Kịch bản | Tải | Bản | Giữ thành công | Xung đột hợp lệ | Đã nhả | Còn giữ |
|---|---|---:|---:|---:|---:|
| `contention` | 100/s | `9358af1` | 10 | 1991 | 0 | 10 |
| `contention` | 100/s | `1abd201` | 10 | 1991 | 0 | 10 |
| `contention` | 12 VU | `9358af1` | 10 | 10981 | 0 | 10 |
| `contention` | 12 VU | `1abd201` | 10 | 20542 | 0 | 10 |
| `race` | 100/s | `9358af1` | 1964 | 37 | 1964 | 0 |
| `race` | 100/s | `1abd201` | 1105 | 896 | 1105 | 0 |
| `race` | 12 VU | `9358af1` | 3537 | 1875 | 3537 | 0 |
| `race` | 12 VU | `1abd201` | 2869 | 4281 | 2869 | 0 |

Gồm cả làm nóng, bản gốc có 5.688 đơn xác nhận, 27 đơn đang giữ và 5.715 ghế bị chiếm. Bản tích hợp có 3.382 đơn xác nhận, 3.382 giao dịch thành công, 27 đơn đang giữ và 3.409 ghế bị chiếm. Cả hai đều có **0 cặp suất và ghế trùng**. Số đơn xác nhận khớp tổng số lượt `book`. Mọi bước `race` nhả đủ ghế. Không có kiểm tra phản hồi nào thất bại hay bước nào hết ghế thử.

## Phương pháp và phạm vi

1. Cùng máy Linux 4 CPU, Java 21.0.13.1, PostgreSQL 16.16, k6 2.3.0. k6 dùng CPU 0, JVM và PostgreSQL dùng CPU 1–3. Heap 512–1.536 MiB, HikariCP 10 kết nối. Mỗi bản chạy một JVM và một cụm PostgreSQL mới, lần lượt dùng Flyway V9 và V16.
2. Mỗi bản nạp 3 rạp, 12 phòng, 4.500 suất và 6.000 tài khoản từ seed tương ứng. Notebook sinh UUID theo cùng trình tự. Dấu kiểm tra tập suất, phim, phòng và giờ chiếu trùng nhau. Bản tích hợp dùng tài khoản đã xác minh, profile `benchmark` tắt giới hạn yêu cầu và hạn mức giữ ghế. Redis, tác vụ nền thanh toán và gửi thư bị tắt. Không gọi SePay hay SMTP thật.
3. Thứ tự là `browse`, `book`, `contention`, `race`. Mỗi kịch bản làm nóng 7 giây rồi chạy tải cố định với tối đa 100 VU và tiếp đến 12 VU. Dùng suất riêng cho từng bước tranh ghế và dải ghế riêng cho từng bước đặt vé. JSON và CSV chứa cả 8 lượt làm nóng, 16 lượt đo chính.
4. Thông lượng bằng số lượt hoàn tất chia cho thời lượng đặt trước. P95 HTTP lấy từ `http_req_duration{phase:load}`. P95 toàn luồng đo từ đầu đến cuối mỗi lượt k6, bao gồm cả thao tác nhả ghế của `race`. Lệnh DELETE này nằm ngoài bộ đếm HTTP có nhãn tải. Phản hồi `409` đúng nội dung tranh ghế là kết quả nghiệp vụ hợp lệ. Kiểm tra phản hồi và lượt bỏ được theo dõi riêng.
5. Ngay sau bước chuẩn bị mỗi lượt, notebook đặt lại `pg_stat_statements`. Cột lệnh SQL cộng số lần thực thi của tài khoản ứng dụng cho SELECT, WITH, INSERT, UPDATE và DELETE, kể cả thao tác nhả ghế. SQL/luồng chia số đó cho lượt hoàn tất. CSV có cả `sql_reads` riêng cho SELECT và `sql_calls` gồm cả lệnh điều khiển giao dịch. Đây là các lượt thực thi PostgreSQL ghi nhận, không đo số dòng đọc hay thời gian SQL.
6. Mỗi cấu hình chạy một lần, bản gốc trước, cùng thứ tự tải. JIT, bộ nhớ đệm và nhiễu máy chủ có thể ảnh hưởng kết quả. Chưa đủ dữ liệu kết luận về công suất duy trì, nguyên nhân riêng của từng thay đổi hay hiệu năng khi bật toàn bộ bảo vệ và dịch vụ ngoài.

## Chạy lại

Mở [notebook](cinema-pair.ipynb) trên Kaggle CPU, bật Internet và gắn dataset riêng tư `kieuducthang/cinema-pair-9358af1-1abd201`. Notebook xác minh SHA-256 của 29 tệp trước khi chạy. Thông tin môi trường, mã băm JAR và kết quả từng lượt nằm trong [JSON](pair.json). Cần quyền truy cập dataset để tái hiện đúng hai JAR đã đo.

Khi tự build, dùng Java 21 và Maven với `mvn -B -Dmaven.test.skip=true package` tại từng commit. Gói `LICENSE`, hai tệp `<commit-ngắn>.jar`, `<commit-ngắn>/seed.sql` và `<commit-ngắn>/k6/` tương ứng từ `loadtest/`. Tạo `pair-manifest.json` ánh xạ đường dẫn tương đối sang SHA-256, rồi cập nhật bảng mã băm trong notebook cho bộ JAR vừa build. Dùng dataset riêng tư mới và giữ kết quả lần chạy lại tách khỏi số liệu gốc.
