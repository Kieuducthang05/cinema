# Bàn giao Git A/C vào main · 11/12/2026

Thực hiện theo yêu cầu của chủ việc trong chat: commit A lên phase2-a, C lên phase2-c, sau đó merge cả hai vào main. Giữ nguyên workspace gốc và dùng checkout riêng khi tách, kiểm thử và xử lý xung đột.

| Bản | Commit | Xác nhận |
| --- | --- | --- |
| A / phase2-a | `44d86f1d298b589e4b58c0f31c78e951ae9999d0` | Verify mới 158 PASS; 105 class production giống bytecode JAR A đã đo F5 |
| C / phase2-c | `42b64fa9438066aa7205a81a32b23281b153132a` | Merge giữ lịch sử C và A; verify mới 189 PASS, 0 failure/error/skipped |
| Merge A vào main | `bb980ed342b35689f4c918e1b45b345bbb9c84de` | Giữ lịch sử A bằng merge commit |
| Merge C vào main | Commit chứa biên bản này | Source/test/POM bằng bản C đã verify; bổ sung biên bản và chuẩn hóa tag CI |

Kiểm tra load-test theo CI PASS trên Linux cho cả A/C. Kiểm tra chart tùy chọn skip do môi trường thiếu matplotlib; các ca còn lại chạy đầy đủ. OpenAPI xuất trực tiếp từ JAR đã verify, 18 path, giữ emailVerified cũ cạnh emailVerifiedAt và resend 202. Docker Compose validate bằng biến kiểm thử. Không đưa target, raw k6/JFR, .env hoặc khóa triển khai lên Git.

## Migration và tương thích

Giữ nguyên V10/V11 đã công bố trên nhánh C, bổ sung V12. Nâng cấp bảo toàn history/backfill Hold, verified timestamps, token chưa dùng/đã dùng/hết hạn và ciphertext outbox cùng delivery ID, expiry, attempts/backoff/lease. Hai ca PostgreSQL kiểm tra khóa cũ suy từ JWT và khóa Base64 riêng, gửi được email cũ và xác minh token sau nâng cấp. Xem [biên bản C](C-bao-mat/minh-chung/2026-12-11-C-tich-hop.md) và [hướng dẫn vận hành](C-bao-mat/van-hanh-va-kiem-thu.md) để giữ đúng khóa khi triển khai.

JAR C đã verify có SHA-256 `a74ec479190f9f43520100115b223e820e9a5603ff363e7b71c613eba5b0ea2e`. So với snapshot A+C trước tích hợp F5, chỉ ba class production đổi ở đường mail/token và trường boolean tài khoản tương thích. Các class đặt/xem ghế giữ bytecode. Số đo F5 V10 và các báo cáo chưa commit/push được giữ theo thời điểm lịch sử; không gán lại thành số đo V12 mới. [Bàn giao A](A-toi-uu-ghe/minh-chung/2026-12-11-ban-giao-git-A.md) phân biệt rõ gate A 158 với gate snapshot tích hợp cũ 187.

## CI và phạm vi bàn giao

Workflow image trước đây dùng github.repository có owner viết hoa; Docker từ chối reference đó. Bước Set lowercase image name chuyển tên sang chữ thường trước khi tạo tag latest/SHA. Đã kiểm tra script với Kieuducthang05/cinema → ghcr.io/kieuducthang05/cinema. Push main sẽ chạy workflow verify/image hiện có; trạng thái thực tế xem GitHub Actions của commit, không suy từ kiểm thử local.

A1/A4 và C1–C3 giữ Chờ nghiệm thu theo bảng theo dõi, không tự ghi chữ ký người duyệt từ thao tác merge. Phần B và nghiệm thu đầu cuối thanh toán vẫn theo nhánh/biên bản riêng. Commit bàn giao Git không thay các quyết định nghiệm thu sản phẩm.

CI đầu tiên của main ef305c4 đã chạy phần load-test PASS, sau đó dừng trước Java tests vì Maven Wrapper chưa có executable bit trong Git (exit 126). Bản sửa ghi mvnw thành mode 100755; nội dung wrapper và source ứng dụng giữ nguyên. Kết quả CI mới được kiểm tra sau khi push bản sửa.
