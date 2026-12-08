# Bảng theo dõi công việc và nghiệm thu pha 2

Cập nhật bảng này theo issue và commit được kiểm thử. Dùng [quyết định chung A/C và B](07-quyet-dinh-chung-ac-b.md) làm hợp đồng triển khai. Cột **Còn thiếu hoặc bước tiếp theo** giúp nhóm quyết định việc cần làm trong buổi họp. Khi gắn bằng chứng, ghi tên người duyệt và ngày duyệt ở [biên bản](06-bien-ban-ban-giao.md).

## Quy tắc cập nhật trạng thái

| Trạng thái | Khi dùng |
| --- | --- |
| Chưa có bằng chứng | Chưa gắn kết quả xác nhận cho đầu việc này. Đây là trạng thái khởi tạo |
| Đang làm | Có người nhận và issue/PR đang thực hiện |
| Chờ nghiệm thu | Thay đổi đã sẵn sàng, còn thiếu test, kết quả đo, sandbox hoặc người duyệt |
| Bị chặn | Ghi phụ thuộc cụ thể, người có thể gỡ và bước tiếp theo |
| Cần sửa | Có ca FAIL hoặc bằng chứng không khớp commit. Ghi ca test và issue sửa |
| Hoàn thành | Đủ đầu ra, mọi ca bắt buộc PASS trên commit bàn giao và người duyệt đã xác nhận |

PR đã merge vẫn có thể ở trạng thái **Chờ nghiệm thu**. Nếu commit mới chạm vào luồng đã nghiệm thu, xác định các ca cần chạy lại. Ghi `Chưa chạy`, `PASS`, `FAIL` hoặc `Bị chặn` cho từng ca trong biên bản. Chỉ bỏ một tiêu chí khi nhóm ghi quyết định đổi phạm vi và cập nhật tài liệu liên quan.

## Công việc và bằng chứng bắt buộc

| Mã | Đầu ra cần duyệt | Ca hoặc minh chứng | Trạng thái | Người làm / duyệt | PR và bằng chứng | Còn thiếu hoặc bước tiếp theo |
| --- | --- | --- | --- | --- | --- | --- |
| A1 | Baseline tái lập, môi trường và mục tiêu cải thiện đã ghi | AT-01 | Chưa có bằng chứng | — | — | Gán người và lịch chạy |
| A2 | Truy vấn ghế xung đột theo tập ID, giữ ràng buộc DB | AT-02, AT-03 | Chưa có bằng chứng | — | — | Đo SQL hiện tại dựa trên A1 |
| A3 | Cache sơ đồ tĩnh có giới hạn, vô hiệu hóa đúng khi phòng đổi | AT-04, AT-05 | Chưa có bằng chứng | — | — | Xác định điểm đọc và vô hiệu hóa |
| A4 | Báo cáo trước/sau với mục tiêu đã chốt, đối chiếu không trùng ghế | AT-06, AT-02, AT-03 | Chưa có bằng chứng | — | — | Chờ A1–A3 |
| B1 | Hợp đồng adapter, cổng sandbox, chính sách hết Hold, sơ đồ trạng thái | BT-01 | Chờ nghiệm thu | Nostagi / — | `phase2-b` (`17e6b66`) · [`2026-12-08-BT-01-lan-01.md`](B-thanh-toan-hoan-tien/minh-chung/2026-12-08-BT-01-lan-01.md) | Chờ reviewer duyệt B1; bắt đầu B2 (Flyway `V10`) |
| B2 | Migration, giữ dữ liệu thanh toán khi Hold bị dọn, tương thích dữ liệu pha 1 | BT-02, BT-06 | Chờ nghiệm thu | Nostagi / — | `phase2-b` (`0ab24ab`) · [`2026-12-08-BT-02-lan-01.md`](B-thanh-toan-hoan-tien/minh-chung/2026-12-08-BT-02-lan-01.md) | Chờ reviewer duyệt B2 & ranh giới A/C; tiếp tục B3 |
| B3 | Khởi tạo, đọc trạng thái, retry cùng mã và kiểm tra quyền sở hữu | BT-03, BT-04 | Chờ nghiệm thu | Nostagi / — | `phase2-b` (`df532db`) · [`2026-12-08-BT-03-BT-04-lan-01.md`](B-thanh-toan-hoan-tien/minh-chung/2026-12-08-BT-03-BT-04-lan-01.md) | Chờ reviewer duyệt B3; tiếp tục B4 (Webhook & đối soát) |
| B4 | Webhook hợp lệ, khử trùng, xác nhận đúng ghế, đối soát | BT-05, BT-06, BT-07 | Chờ nghiệm thu | Nostagi / — | `phase2-b` (`8e6aed6`) · [`2026-12-08-BT-05-BT-06-BT-07-lan-01.md`](B-thanh-toan-hoan-tien/minh-chung/2026-12-08-BT-05-BT-06-BT-07-lan-01.md) | Chờ reviewer duyệt B4; tiếp tục B5 (Refund Worker & Demo E2E) |
| B5 | Worker hoàn tiền, xử lý hủy suất và minh chứng sandbox | BT-07, BT-08, BT-09 | Chờ nghiệm thu | Nostagi / — | `phase2-b` (`73c6383`) · [`2026-12-08-BT-08-BT-09-lan-01.md`](B-thanh-toan-hoan-tien/minh-chung/2026-12-08-BT-08-BT-09-lan-01.md) | Chờ reviewer duyệt B5 (demo `FakePaymentAdapter`); tùy chọn bổ sung `SePayPaymentAdapter` nếu cấp credentials Sandbox |
| C1 | Giới hạn login/đặt vé, Problem Details và Retry-After | CT-01, CT-02, CT-03 | Chưa có bằng chứng | — | — | Xác nhận ngưỡng và profile chạy |
| C2 | Quota Hold nguyên tử và lịch sử độc lập với dọn booking | CT-04, CT-05 | Chưa có bằng chứng | — | — | Tích hợp quota vào transaction B2 theo quyết định chung |
| C3 | Email xác minh, token một lần, resend, API và seed mới | CT-06, CT-07, CT-08 | Chưa có bằng chứng | — | — | Chọn mail giả lập và cập nhật migration |
| INT | OpenAPI, migration, CI và demo đầu cuối trên commit chung | IT-01, IT-02, IT-03 | Chưa có bằng chứng | — | — | Chờ các đầu ra A–C |

[Kịch bản kiểm thử theo mã ca](05-kich-ban-kiem-thu.md)

## Quyết định bàn giao

- **Mục A hoàn thành** khi A1–A4 hoàn thành. Báo cáo có số đo trước/sau và đối chiếu tính đúng của luồng ghế.
- **Mục B hoàn thành** khi B1–B5 hoàn thành. Cần kết quả thu và hoàn từ sandbox bên cạnh kết quả adapter giả.
- **Mục C hoàn thành** khi C1–C3 hoàn thành. Cần kết quả dưới ngưỡng, vượt ngưỡng, qua cửa sổ và có request cạnh tranh.
- **Pha 2 hoàn thành** khi A/B/C và INT đều đạt trên commit được ghi trong biên bản. Mỗi việc còn mở cần có lý do, tác động, người nhận và mốc rà lại. Nếu còn tiêu chí bắt buộc chưa PASS, biên bản ghi **Chưa đạt** cho phạm vi tương ứng.
