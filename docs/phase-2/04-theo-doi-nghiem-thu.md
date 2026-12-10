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
| A1 | Hai lượt baseline F5 đủ bốn scenario, môi trường/hash và mốc SQL | AT-01 | Chờ nghiệm thu | Chủ việc A/C, chạy Codex / Chờ duyệt | [A1 lịch sử](A-toi-uu-ghe/minh-chung/2026-12-01-A1-baseline.md), [đối chứng F5](A-toi-uu-ghe/minh-chung/2026-12-11-A4-F5-connection-va-nghiem-thu.md), nhánh phase2-a | Chủ việc duyệt mốc common100, dao động p95/môi trường và bản bàn giao trong biên bản F5 |
| A2 | Đã thu hẹp SQL, giảm 89,12% rows/call và giữ tính đúng | AT-02, AT-03 | Hoàn thành | Chủ việc A/C đã nghiệm thu 01/12/2026 | [Báo cáo A2](A-toi-uu-ghe/minh-chung/2026-12-01-A2-truy-van-tranh-ghe.md), mã 188a54c | Đã chốt AT-02/AT-03, tiếp theo A3 |
| A3 | Cache tĩnh có TTL/giới hạn, vô hiệu hóa sau commit, giá/trạng thái đúng | AT-04, AT-05 | Hoàn thành | Chủ việc A/C đã nghiệm thu 02/12/2026 | [Báo cáo A3](A-toi-uu-ghe/minh-chung/2026-12-01-A3-cache-so-do-ghe.md), mã 819aea9 | Đã chốt A3 trong chat, tiếp theo A4 |
| A4 | AT-01–AT-06 đạt kỹ thuật; A riêng và mã hiện tại benchmark đủ hai lượt | AT-01 đến AT-06 | Chờ nghiệm thu | Chủ việc A/C, chạy Codex / Chưa có xác nhận A1/A4 mới | [F5](A-toi-uu-ghe/minh-chung/2026-12-11-A4-F5-connection-va-nghiem-thu.md), [biên bản](A-toi-uu-ghe/minh-chung/2026-12-11-A4-F5-bien-ban.md), local gốc 80546f4, chưa commit/push | 187 test PASS mới; mỗi bản 8/8 common100, guardrail lịch sử/mới, SQL, collector và book/DB PASS. Giữ F1–F4 FAIL và full-after gián đoạn; cần chủ việc duyệt A1/A4, chốt commit bàn giao khi được phép commit. B/C/INT riêng |
| B1 | Hợp đồng adapter, cổng sandbox, chính sách hết Hold, sơ đồ trạng thái | BT-01 | Chưa có bằng chứng | — | — | Chọn sandbox và người giữ thông tin cấu hình |
| B2 | Migration, giữ dữ liệu thanh toán khi Hold bị dọn, tương thích dữ liệu pha 1 | BT-02, BT-06 | Chưa có bằng chứng | — | — | Áp dụng trạng thái và thứ tự khóa đã chốt, phối hợp C2 khi sửa transaction |
| B3 | Khởi tạo, đọc trạng thái, retry cùng mã và kiểm tra quyền sở hữu | BT-03, BT-04 | Chưa có bằng chứng | — | — | Chờ B1/B2 |
| B4 | Webhook hợp lệ, khử trùng, xác nhận đúng ghế, đối soát | BT-05, BT-06, BT-07 | Chưa có bằng chứng | — | — | Chờ B3 |
| B5 | Worker hoàn tiền, xử lý hủy suất và minh chứng sandbox | BT-07, BT-08, BT-09 | Chưa có bằng chứng | — | — | Chờ B4 và quyền truy cập sandbox |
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
