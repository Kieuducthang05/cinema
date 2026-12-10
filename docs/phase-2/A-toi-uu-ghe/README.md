# A · Tối ưu đặt và xem ghế

Tài liệu và kết quả thực hiện của phần này được lưu ngay trong thư mục hiện tại.

| Tệp | Cách dùng |
| --- | --- |
| [Kế hoạch](ke-hoach.md) | Xem yêu cầu, thiết kế và đầu ra cần làm |
| [Báo cáo thực hiện](bao-cao-thuc-hien.md) | Ghi thay đổi đã làm theo mã việc, commit, kết quả thử và việc còn thiếu |
| [Kết quả baseline A1](minh-chung/2026-12-01-A1-baseline.md) | Xem số đo trước tối ưu và mục tiêu A2/A3 |
| [Kết quả A2](minh-chung/2026-12-01-A2-truy-van-tranh-ghe.md) | Xem truy vấn mới, các ca hồi quy và so sánh với A1 |
| [Kết quả A3](minh-chung/2026-12-01-A3-cache-so-do-ghe.md) | Xem thiết kế cache, ma trận AT-04/AT-05, cấu hình và kết quả đo hai lượt |
| [Kết quả A4](minh-chung/2026-12-02-A4-nghiem-thu-phan-a.md) | Xem đối chiếu AT-01–AT-06, tải đạt/quá tải và biên bản kỹ thuật phần A |
| [Kết quả A4-F1](minh-chung/2026-12-02-A4-F1-do-lai-khong-sampler.md) | Đo lại không native sampler/JFR; đã thực hiện, chưa đạt điều kiện đóng |
| [Kết quả A4-F2](minh-chung/2026-12-02-A4-F2-phan-ra-thoi-gian-cho.md) | Phân rã Hikari/JDBC/PG, ca tái hiện và bằng chứng cho F3 |
| [Kết quả A4-F3](minh-chung/2026-12-02-A4-F3-giam-vong-jdbc.md) | Giảm vòng JDBC, 154 test PASS, đối chứng focus và full; A4 vẫn Cần sửa |
| [Kết quả A4-F4](minh-chung/2026-12-04-A4-F4-race-precheck.md) | Chẩn đoán race, thử precheck ghế, 158 test PASS; full còn FAIL p95/Hikari/book workflow, có lượt chạy tiếp riêng; chưa commit/push |
| [Kết quả A4-F5](minh-chung/2026-12-11-A4-F5-connection-va-nghiem-thu.md) | Hai lượt A riêng và A+C/benchmark đạt; verify mới 187 test PASS, [biên bản](minh-chung/2026-12-11-A4-F5-bien-ban.md); A1/A4 Chờ nghiệm thu, chưa commit/push |
| [Bằng chứng](minh-chung/README.md) | Lưu báo cáo nhỏ hoặc link đến log, CI, sandbox và kết quả đo |
| [Theo dõi chung](../04-theo-doi-nghiem-thu.md) | Cập nhật trạng thái công việc để cả nhóm theo dõi |
| [Kịch bản kiểm thử](../05-kich-ban-kiem-thu.md) | Đối chiếu kết quả với tiêu chí |
| [Biên bản bàn giao](../06-bien-ban-ban-giao.md) | Ghi xác nhận của người nghiệm thu theo commit |

Mỗi khi hoàn thành một phần việc, bổ sung kết quả vào báo cáo thực hiện, gắn bằng chứng và cập nhật trạng thái tương ứng trong bảng chung. Giữ mã việc A1, A2, A3, A4 nhất quán với issue và PR. Nếu có nhiều lượt đo hoặc kiểm thử, tạo tệp theo mẫu `YYYY-MM-DD-ma-viec-lan-01.md` trong `minh-chung/` rồi gắn link từ báo cáo.

[Bàn giao Git ngày 11/12/2026](minh-chung/2026-12-11-ban-giao-git-A.md): verify riêng A 158 test PASS; phạm vi A/C và số liệu lịch sử được phân biệt theo bản đo.
