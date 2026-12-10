# C · Chống lạm dụng và nâng bảo mật

Tài liệu và kết quả thực hiện của phần này được lưu ngay trong thư mục hiện tại.

**Cập nhật 10/12/2026 sau triển khai:** C1–C3 đã có mã và kiểm thử; full verify **186 PASS**, không lỗi/không bỏ qua. Xem [bằng chứng lần 02](minh-chung/2026-12-10-C-kiem-thu-lan-02.md) và [hướng dẫn vận hành](van-hanh-va-kiem-thu.md). Trạng thái: **Chờ nghiệm thu**.

| Tệp | Cách dùng |
| --- | --- |
| [Vận hành và kiểm thử](van-hanh-va-kiem-thu.md) | Ngưỡng cấu hình, API, SMTP/outbox, profile và lệnh chạy |
| [Kế hoạch](ke-hoach.md) | Xem yêu cầu, thiết kế và đầu ra cần làm |
| [Báo cáo thực hiện](bao-cao-thuc-hien.md) | Ghi thay đổi đã làm theo mã việc, commit, kết quả thử và việc còn thiếu |
| [Bằng chứng](minh-chung/README.md) | Lưu báo cáo nhỏ hoặc link đến log, CI, sandbox và kết quả đo |
| [Theo dõi chung](../04-theo-doi-nghiem-thu.md) | Cập nhật trạng thái công việc để cả nhóm theo dõi |
| [Kịch bản kiểm thử](../05-kich-ban-kiem-thu.md) | Đối chiếu kết quả với tiêu chí |
| [Biên bản bàn giao](../06-bien-ban-ban-giao.md) | Ghi xác nhận của người nghiệm thu theo commit |

Mỗi khi hoàn thành một phần việc, bổ sung kết quả vào báo cáo thực hiện, gắn bằng chứng và cập nhật trạng thái tương ứng trong bảng chung. Giữ mã việc C1, C2, C3 nhất quán với issue và PR. Nếu có nhiều lượt đo hoặc kiểm thử, tạo tệp theo mẫu `YYYY-MM-DD-ma-viec-lan-01.md` trong `minh-chung/` rồi gắn link từ báo cáo.


## Bàn giao Git ngày 11/12/2026

[Biên bản tích hợp](minh-chung/2026-12-11-C-tich-hop.md): verify mới 189 test PASS, migration V12 giữ V10/V11 đã công bố và mail/token cũ; A/C tách commit, chuẩn bị merge main. C1–C3 vẫn chờ chủ việc nghiệm thu.
