# Phase 1 và phần A độc lập

[Phase 1 `9358af1`](https://github.com/Kieuducthang05/cinema/commit/9358af15792b69837ed216fdd925c1b3509b941c) và [phần A `44d86f1`](https://github.com/Kieuducthang05/cinema/commit/44d86f1d298b589e4b58c0f31c78e951ae9999d0) chạy trong [cùng phiên Kaggle riêng tư](https://www.kaggle.com/code/kieuducthang/cinema-phase1-a-four-scenarios/versions/2). Cả hai dùng schema V9, cùng dữ liệu mẫu, cùng mã k6 và cùng luồng giữ ghế rồi thanh toán giả lập. Bản A chỉ bổ sung các thay đổi cho việc xem và đặt ghế. Hai bản đều chưa tích hợp thanh toán qua cổng và kiểm soát tài khoản của B, C.

![Biểu đồ Phase 1 và phần A độc lập](comparison.vi.svg)

[Biểu đồ toàn màn hình](comparison.vi.svg) · [Dữ liệu CSV](pair.csv) · [JSON gốc từ Kaggle](pair.json) · [Notebook đã chạy](cinema-pair.ipynb) · [So sánh bản tích hợp](../pair/comparison.vi.md)

## Kết quả chính

- **`browse`** đọc danh sách suất và sơ đồ 120 ghế. Mỗi lượt dùng 5,00 → 3,00 lệnh SQL ở tải cố định. Thông lượng với 12 VU tăng 14,2%.
- **`book`** giữ một ghế riêng rồi thanh toán. Mỗi đơn có hai yêu cầu HTTP. Thông lượng đạt 238,07 → 268,73 đơn/giây với 12 VU. Ở mục tiêu 100 luồng/giây, p95 toàn luồng là 546,20 → 360,10 ms và số lượt k6 bỏ qua là 46 → 46.
- **`contention`** nhiều khách tranh 10 ghế của một suất. Người thắng giữ ghế. Thông lượng tăng 117,6% với 12 VU và p95 HTTP giảm 52,2% ở tải cố định. Khi các ghế đã có chủ, phần lớn lượt trả về xung đột hợp lệ.
- **`race`** khách nhả ghế ngay sau khi giữ thành công. Với 12 VU, thông lượng lượt thử tăng 54,1%. Ở tải cố định, số lượt giữ thành công là 1992 → 1939. Ở 12 VU, số lượt giữ rồi nhả thành công giảm từ 3.940 xuống 3.737 dù tổng số lượt thử tăng. Tỷ lệ xung đột khác nhau có thể làm thay đổi cả p95 và số lệnh SQL mỗi lượt.

Mũi tên đi từ Phase 1 sang A. Tỷ lệ thay đổi tính theo (A / Phase 1 − 1) × 100%, trên số liệu chưa làm tròn. Mỗi cặp có một lần chạy Phase 1 riêng. Chỉ so sánh trong cùng phiên vì tài nguyên máy, trạng thái JVM và I/O có thể khác nhau giữa hai notebook.

| Kịch bản | Thông lượng với 12 VU | P95 HTTP ở 100 luồng/s | P95 cả luồng ở 100 luồng/s | SQL/luồng ở 100 luồng/s |
|---|---:|---:|---:|---:|
| `browse` | 14,2% | -35,2% | -23,1% | -40,0% |
| `book` | 12,9% | -53,7% | -34,1% | -16,7% |
| `contention` | 117,6% | -52,2% | -50,0% | -44,9% |
| `race` | 54,1% | -9,2% | -7,7% | -17,8% |

## Tải cố định · 100 luồng/giây trong 20 giây

| Kịch bản | Bản | Luồng/s | HTTP p95 (ms) | P95 cả luồng (ms) | Lệnh SQL | SQL/luồng | Lỗi HTTP | Lượt bỏ |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `browse` | `9358af1` | 100,05 | 5,83 | 13,00 | 10005 | 5,00 | 0,000% | 0 |
| `browse` | `44d86f1` | 100,05 | 3,78 | 10,00 | 6003 | 3,00 | 0,000% | 0 |
| `book` | `9358af1` | 97,75 | 170,96 | 546,20 | 23460 | 12,00 | 0,000% | 46 |
| `book` | `44d86f1` | 97,75 | 79,07 | 360,10 | 19550 | 10,00 | 0,000% | 46 |
| `contention` | `9358af1` | 100,05 | 15,06 | 16,00 | 17425 | 8,71 | 0,000% | 0 |
| `contention` | `44d86f1` | 100,05 | 7,19 | 8,00 | 9597 | 4,80 | 0,000% | 0 |
| `race` | `9358af1` | 100,05 | 7,72 | 13,00 | 23985 | 11,99 | 0,000% | 0 |
| `race` | `44d86f1` | 100,05 | 7,01 | 12,00 | 19712 | 9,85 | 0,000% | 0 |

Lượt bỏ là lượt k6 không có người dùng ảo rảnh để khởi chạy theo lịch. Lượt này không tạo yêu cầu HTTP, nên không được tính vào tỷ lệ lỗi và p95. Do k6 có thể phát một lượt tại biên thời gian, một bước có thể đạt 2.001 lượt. Lỗi HTTP ngoài dự kiến và số lần kiểm tra phản hồi thất bại đều bằng 0.

## Tải đồng thời · 12 VU trong 15 giây

| Kịch bản | Bản | Luồng/s | HTTP p95 (ms) | P95 cả luồng (ms) | Lệnh SQL | SQL/luồng | Lỗi HTTP | Lượt bỏ |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `browse` | `9358af1` | 410,53 | 28,69 | 45,00 | 30790 | 5,00 | 0,000% | 0 |
| `browse` | `44d86f1` | 469,00 | 23,53 | 41,00 | 21105 | 3,00 | 0,000% | 0 |
| `book` | `9358af1` | 238,07 | 45,14 | 73,00 | 42852 | 12,00 | 0,000% | 0 |
| `book` | `44d86f1` | 268,73 | 40,29 | 63,00 | 40310 | 10,00 | 0,000% | 0 |
| `contention` | `9358af1` | 852,60 | 26,24 | 27,00 | 69173 | 5,41 | 0,000% | 0 |
| `contention` | `44d86f1` | 1855,00 | 12,89 | 13,00 | 65073 | 2,34 | 0,000% | 0 |
| `race` | `9358af1` | 410,93 | 34,07 | 45,00 | 67296 | 10,92 | 0,000% | 0 |
| `race` | `44d86f1` | 633,33 | 24,99 | 35,00 | 75335 | 7,93 | 0,000% | 0 |

Mỗi người dùng ảo bắt đầu lượt mới ngay khi lượt trước kết thúc. Ở chế độ này, tổng số lệnh SQL còn phụ thuộc vào số lượt hoàn tất, vì vậy hãy đọc cả cột SQL/luồng.

## Đối soát tranh ghế

| Kịch bản | Tải | Bản | Giữ thành công | Xung đột hợp lệ | Đã nhả | Còn giữ |
|---|---|---:|---:|---:|---:|
| `contention` | 100/s | `9358af1` | 10 | 1991 | 0 | 10 |
| `contention` | 100/s | `44d86f1` | 10 | 1991 | 0 | 10 |
| `contention` | 12 VU | `9358af1` | 10 | 12779 | 0 | 10 |
| `contention` | 12 VU | `44d86f1` | 10 | 27815 | 0 | 10 |
| `race` | 100/s | `9358af1` | 1992 | 9 | 1992 | 0 |
| `race` | 100/s | `44d86f1` | 1939 | 62 | 1939 | 0 |
| `race` | 12 VU | `9358af1` | 3940 | 2224 | 3940 | 0 |
| `race` | 12 VU | `44d86f1` | 3737 | 5763 | 3737 | 0 |

Tính cả làm nóng, Phase 1 có 6.158 đơn xác nhận, 27 đơn đang giữ và 6.185 ghế bị chiếm. Phần A có 6.610 đơn xác nhận, 27 đơn đang giữ và 6.637 ghế bị chiếm. Cả hai khớp số lượt đặt vé đã xác nhận và có **0 cặp suất và ghế trùng**. Mỗi bước `race` trả lại đủ ghế.

## Phương pháp

1. Cùng máy Kaggle Linux 4 CPU, Java 21.0.13.1, PostgreSQL 16.16, k6 v2.3.0. k6 dùng CPU 0. JVM và PostgreSQL dùng các CPU còn lại. Heap 512–1.536 MiB và HikariCP 10 kết nối. Mỗi bản khởi động một JVM và cụm PostgreSQL riêng. Kiểm tra dữ liệu suất, phim, phòng và giờ bắt đầu cho kết quả trùng nhau.
2. Mỗi bản có 3 rạp, 12 phòng, 4.500 suất, 6.000 tài khoản. Kịch bản chạy theo thứ tự `browse`, `book`, `contention`, `race`. Mỗi kịch bản làm nóng 7 giây, tiếp theo chạy tải cố định với tối đa 100 VU rồi chạy 12 VU liên tục. Mỗi bước dùng bộ ghế hoặc suất riêng khi ghi dữ liệu. Tệp kết quả giữ đủ 24 lượt, bao gồm 8 lượt làm nóng.
3. Thông lượng tính theo số lượt hoàn tất chia cho thời lượng đặt trước. P95 HTTP lấy từ `http_req_duration{phase:load}`. P95 toàn luồng bao gồm cả lệnh nhả ghế của `race`. Yêu cầu nhả ghế nằm ngoài p95 HTTP. Phản hồi `409` đúng mã và nội dung tranh ghế được coi là hợp lệ.
4. Sau bước chuẩn bị, notebook đặt lại `pg_stat_statements`. Cột lệnh SQL cộng số lần thực thi của tài khoản ứng dụng cho SELECT, WITH, INSERT, UPDATE và DELETE, gồm cả thao tác nhả ghế. SQL/luồng là số lệnh trên mỗi lượt hoàn tất. Trong CSV, `sql_reads` đếm SELECT còn `sql_calls` tính cả lệnh điều khiển giao dịch.
5. Mỗi cấu hình chỉ chạy một lần, Phase 1 trước. Kết quả mô tả lượt thử ngắn này. Cần đo lặp, đảo thứ tự và kéo dài tải để đánh giá công suất duy trì. Không lấy hiệu giữa hai phiên riêng để quy chi phí cho B hay C.

## Chạy lại

Mở [notebook](cinema-pair.ipynb) trên Kaggle CPU có Internet, gắn hai dataset riêng tư `kieuducthang/cinema-pair-9358af1-1abd201` và `kieuducthang/cinema-a-only-44d86f1`. Notebook chỉ lấy JAR Phase 1, kịch bản, seed và giấy phép từ dataset đầu. JAR phần A lấy từ dataset sau. Mã băm của 29 tệp được xác minh trước khi chạy. Kịch bản và seed của hai commit có cùng SHA-256. Notebook dùng lại bản sao đó cho cả hai.

Khi tự build, chạy `mvn -B -Dmaven.test.skip=true package` với Java 21 tại mỗi commit. Đặt hai JAR theo tên commit ngắn, kèm `LICENSE`, `9358af1/seed.sql` và `9358af1/k6/` từ `loadtest/`. Cập nhật bảng mã băm theo bản build của bạn, giữ riêng dữ liệu gốc. Tạo lại biểu đồ của cả hai phép đo bằng `python docs/loadtest/charts.py` từ thư mục gốc.
