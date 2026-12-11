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
| A4 | AT-01–AT-06 đạt kỹ thuật; nhánh A có gate mới 158 PASS | AT-01 đến AT-06 | Chờ nghiệm thu | Chủ việc A/C, chạy Codex / Chưa có xác nhận A1/A4 mới | [F5](A-toi-uu-ghe/minh-chung/2026-12-11-A4-F5-connection-va-nghiem-thu.md), [bàn giao A](A-toi-uu-ghe/minh-chung/2026-12-11-ban-giao-git-A.md), phase2-a 44d86f1 | Đã commit/push A; full F5, SQL/guardrail/DB/collector PASS. Gate A+C hiện tại 189 PASS trên V12, giữ bằng chứng F5 V10 theo thời điểm đo. Còn chủ việc duyệt A1/A4; B/INT riêng |
| B1 | Hợp đồng adapter, cổng sandbox, chính sách hết Hold, sơ đồ trạng thái | BT-01 | Chờ nghiệm thu | Nostagi / — | `phase2-b` (`17e6b66`) · [`2026-12-08-BT-01-lan-01.md`](B-thanh-toan-hoan-tien/minh-chung/2026-12-08-BT-01-lan-01.md)  [Kiểm thử lại và tích hợp 11/12](2026-12-11-ABC-tich-hop.md)  [Hoàn thiện B 11/12](B-thanh-toan-hoan-tien/minh-chung/2026-12-11-B-hoan-thien.md) | 224 test + 8 lượt k6 PASS, Redis thật PASS; SePay contract đã sửa. Còn tài khoản sandbox, hợp đồng refund thực và chủ việc duyệt. |
| B2 | Migration, giữ dữ liệu thanh toán khi Hold bị dọn, tương thích dữ liệu pha 1 | BT-02, BT-06 | Chờ nghiệm thu | Nostagi / — | `phase2-b` (`0ab24ab`) · [`2026-12-08-BT-02-lan-01.md`](B-thanh-toan-hoan-tien/minh-chung/2026-12-08-BT-02-lan-01.md)  [Kiểm thử lại và tích hợp 11/12](2026-12-11-ABC-tich-hop.md)  [Hoàn thiện B 11/12](B-thanh-toan-hoan-tien/minh-chung/2026-12-11-B-hoan-thien.md) | 224 test + 8 lượt k6 PASS, Redis thật PASS; SePay contract đã sửa. Còn tài khoản sandbox, hợp đồng refund thực và chủ việc duyệt. |
| B3 | Khởi tạo, đọc trạng thái, retry cùng mã và kiểm tra quyền sở hữu | BT-03, BT-04 | Chờ nghiệm thu | Nostagi / — | `phase2-b` (`df532db`) · [`2026-12-08-BT-03-BT-04-lan-01.md`](B-thanh-toan-hoan-tien/minh-chung/2026-12-08-BT-03-BT-04-lan-01.md)  [Kiểm thử lại và tích hợp 11/12](2026-12-11-ABC-tich-hop.md)  [Hoàn thiện B 11/12](B-thanh-toan-hoan-tien/minh-chung/2026-12-11-B-hoan-thien.md) | 224 test + 8 lượt k6 PASS, Redis thật PASS; SePay contract đã sửa. Còn tài khoản sandbox, hợp đồng refund thực và chủ việc duyệt. |
| B4 | Webhook hợp lệ, khử trùng, xác nhận đúng ghế, đối soát | BT-05, BT-06, BT-07 | Chờ nghiệm thu | Nostagi / — | `phase2-b` (`8e6aed6`) · [`2026-12-08-BT-05-BT-06-BT-07-lan-01.md`](B-thanh-toan-hoan-tien/minh-chung/2026-12-08-BT-05-BT-06-BT-07-lan-01.md)  [Kiểm thử lại và tích hợp 11/12](2026-12-11-ABC-tich-hop.md)  [Hoàn thiện B 11/12](B-thanh-toan-hoan-tien/minh-chung/2026-12-11-B-hoan-thien.md) | 224 test + 8 lượt k6 PASS, Redis thật PASS; SePay contract đã sửa. Còn tài khoản sandbox, hợp đồng refund thực và chủ việc duyệt. |
| B5 | Worker hoàn tiền, xử lý hủy suất và minh chứng sandbox | BT-07, BT-08, BT-09 | Chờ nghiệm thu | Nostagi / — | `phase2-b` (`73c6383`) · [`2026-12-08-BT-08-BT-09-lan-01.md`](B-thanh-toan-hoan-tien/minh-chung/2026-12-08-BT-08-BT-09-lan-01.md)  [Kiểm thử lại và tích hợp 11/12](2026-12-11-ABC-tich-hop.md)  [Hoàn thiện B 11/12](B-thanh-toan-hoan-tien/minh-chung/2026-12-11-B-hoan-thien.md) | 224 test + 8 lượt k6 PASS, Redis thật PASS; SePay contract đã sửa. Còn tài khoản sandbox, hợp đồng refund thực và chủ việc duyệt. |
| C1 | Giới hạn API bằng counter PostgreSQL nguyên tử, TTL/giới hạn khóa và IP đúng nguồn | CT-01, CT-02, CT-03 | Chờ nghiệm thu | Codex triển khai/kiểm thử / Chưa duyệt | [Tích hợp 11/12](C-bao-mat/minh-chung/2026-12-11-C-tich-hop.md), phase2-c | Verify 189 PASS, counter cạnh tranh/kho chung/rơi cửa sổ và phản hồi lỗi đạt; cần chủ việc duyệt và đánh giá ngưỡng/tải deploy |
| C2 | Quota Hold nguyên tử, lịch sử độc lập booking và nâng cấp dữ liệu cũ | CT-04, CT-05 | Chờ nghiệm thu | Codex triển khai/kiểm thử / Chưa duyệt | [Tích hợp 11/12](C-bao-mat/minh-chung/2026-12-11-C-tich-hop.md), phase2-c | Giữ V10/V11 đã công bố, V12 giữ history/backfill; rollback/cạnh tranh PASS trong gate 189; chờ duyệt, phối hợp B khi tích hợp |
| C3 | Xác minh email một lần, outbox mã hóa/retry và chuyển token/mail V11 | CT-06, CT-07, CT-08 | Chờ nghiệm thu | Codex triển khai/kiểm thử / Chưa duyệt | [Tích hợp 11/12](C-bao-mat/minh-chung/2026-12-11-C-tich-hop.md), phase2-c | Gate 189 PASS gồm hai kiểu khóa legacy, token cũ/outbox/lease và client boolean cũ; còn SMTP thật tại deploy và chủ việc duyệt |
| INT | OpenAPI 32 operations, migration V13, test A/B/C và demo fake đầu cuối | IT-01, IT-02, IT-03 | Chờ nghiệm thu | Codex kiểm thử / Chưa duyệt | [Bằng chứng tích hợp](2026-12-11-ABC-tich-hop.md) | 218 PASS; còn CI GitHub, sandbox/SMTP thật và chủ việc xác nhận |

[Kịch bản kiểm thử theo mã ca](05-kich-ban-kiem-thu.md)

## Quyết định bàn giao

- **Mục A hoàn thành** khi A1–A4 hoàn thành. Báo cáo có số đo trước/sau và đối chiếu tính đúng của luồng ghế.
- **Mục B hoàn thành** khi B1–B5 hoàn thành. Cần kết quả thu và hoàn từ sandbox bên cạnh kết quả adapter giả.
- **Mục C hoàn thành** khi C1–C3 hoàn thành. Cần kết quả dưới ngưỡng, vượt ngưỡng, qua cửa sổ và có request cạnh tranh.
- **Pha 2 hoàn thành** khi A/B/C và INT đều đạt trên commit được ghi trong biên bản. Mỗi việc còn mở cần có lý do, tác động, người nhận và mốc rà lại. Nếu còn tiêu chí bắt buộc chưa PASS, biên bản ghi **Chưa đạt** cho phạm vi tương ứng.

[Bàn giao Git A/C ngày 11/12/2026](2026-12-11-ban-giao-git-AC.md): phase2-a 44d86f1, phase2-c 42b64fa; main giữ cả hai lịch sử và gate tích hợp 189 PASS.
