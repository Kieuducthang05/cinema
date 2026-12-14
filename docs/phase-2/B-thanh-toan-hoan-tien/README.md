# B · Thanh toán và hoàn tiền thực

[Cách chạy SePay API v2 tại localhost](../sepay-local.vi.md) · [Kiểm thử 14/12/2026](../2026-12-14-sepay.vi.md). BT-09 đã có bằng chứng thanh toán, đối soát và hoàn tiền trên Sandbox. Chờ duyệt kết quả.

Đọc [quyết định chung cho A/C và B](../07-quyet-dinh-chung-ac-b.md) trước khi triển khai. Tài liệu chốt trạng thái, thời hạn Hold, transaction, hợp đồng API và phần việc B1–B5. Kết quả thực hiện lưu ngay trong thư mục hiện tại.

| Tệp | Cách dùng |
| --- | --- |
| [Kế hoạch](ke-hoach.md) | Xem yêu cầu, thiết kế và đầu ra cần làm |
| [Báo cáo thực hiện](bao-cao-thuc-hien.md) | Ghi thay đổi đã làm theo mã việc, commit, kết quả thử và việc còn thiếu |
| [Bằng chứng](minh-chung/README.md) | Lưu báo cáo nhỏ hoặc link đến log, CI, sandbox và kết quả đo |
| [Theo dõi chung](../04-theo-doi-nghiem-thu.md) | Cập nhật trạng thái công việc để cả nhóm theo dõi |
| [Kịch bản kiểm thử](../05-kich-ban-kiem-thu.md) | Đối chiếu kết quả với tiêu chí |
| [Biên bản bàn giao](../06-bien-ban-ban-giao.md) | Ghi xác nhận của người nghiệm thu theo commit |

Mỗi khi hoàn thành một phần việc, bổ sung kết quả vào báo cáo thực hiện, gắn bằng chứng và cập nhật trạng thái tương ứng trong bảng chung. Giữ mã việc B1, B2, B3, B4, B5 nhất quán với issue và PR. Nếu có nhiều lượt đo hoặc kiểm thử, tạo tệp theo mẫu `YYYY-MM-DD-ma-viec-lan-01.md` trong `minh-chung/` rồi gắn link từ báo cáo.
