# Mẫu biên bản bàn giao pha 2

Sao chép mẫu này cho mỗi mốc review. Dùng mã việc trong [bảng theo dõi](04-theo-doi-nghiem-thu.md) và mã ca trong [kịch bản kiểm thử](05-kich-ban-kiem-thu.md).

## Thông tin lần nghiệm thu

| Trường | Giá trị |
| --- | --- |
| Phạm vi và mốc | — |
| Commit ứng dụng và link PR | — |
| Phiên bản migration và DB test | — |
| Ngày, giờ và môi trường | — |
| Profile rate limit, TTL/token, cổng sandbox | — |
| Người chạy và người duyệt | — |
| Link CI, test report, k6, SQL và sandbox | — |

## Kết quả từng ca

Giữ các dòng thuộc phạm vi đang duyệt. Ghi kết quả thực tế đủ để đối chiếu với tiêu chí. Dùng `Chưa chạy`, `PASS`, `FAIL` hoặc `Bị chặn`.

| Ca | Mã việc | Kết quả | Quan sát thực tế | Link bằng chứng | Issue nếu còn mở |
| --- | --- | --- | --- | --- | --- |
| AT-01 | A1 | Chưa chạy | — | — | — |
| AT-02 | A2, A4 | Chưa chạy | — | — | — |
| AT-03 | A2, A4 | Chưa chạy | — | — | — |
| AT-04 | A3 | Chưa chạy | — | — | — |
| AT-05 | A3 | Chưa chạy | — | — | — |
| AT-06 | A4 | Chưa chạy | — | — | — |
| BT-01 | B1 | Chưa chạy | — | — | — |
| BT-02 | B2 | Chưa chạy | — | — | — |
| BT-03 | B3 | Chưa chạy | — | — | — |
| BT-04 | B3 | Chưa chạy | — | — | — |
| BT-05 | B4 | Chưa chạy | — | — | — |
| BT-06 | B2, B4 | Chưa chạy | — | — | — |
| BT-07 | B4, B5 | Chưa chạy | — | — | — |
| BT-08 | B5 | Chưa chạy | — | — | — |
| BT-09 | B5 | Chưa chạy | — | — | — |
| CT-01 | C1 | Chưa chạy | — | — | — |
| CT-02 | C1 | Chưa chạy | — | — | — |
| CT-03 | C1 | Chưa chạy | — | — | — |
| CT-04 | C2 | Chưa chạy | — | — | — |
| CT-05 | C2 | Chưa chạy | — | — | — |
| CT-06 | C3 | Chưa chạy | — | — | — |
| CT-07 | C3 | Chưa chạy | — | — | — |
| CT-08 | C3 | Chưa chạy | — | — | — |
| IT-01 | INT | Chưa chạy | — | — | — |
| IT-02 | INT | Chưa chạy | — | — | — |
| IT-03 | INT | Chưa chạy | — | — | — |

Nếu review cả pha 2, đối chiếu đủ AT-01–AT-06, BT-01–BT-09, CT-01–CT-08 và IT-01–IT-03. Ghi cả kết quả đo hiệu năng và kết quả đối soát sandbox, kèm commit.

## Các việc còn thiếu

| Mã việc hoặc ca | Khoảng trống cụ thể | Tác động đến khách hoặc tiêu chí | Xử lý tiếp theo | Người nhận | Mốc kiểm tra lại |
| --- | --- | --- | --- | --- | --- |
| — | — | — | — | — | — |

Ví dụ cách ghi. `BT-08` đã PASS với adapter giả. `BT-09` chưa chạy vì quyền hoàn tiền trên sandbox đang chờ cấp. B5 ở trạng thái Bị chặn. Gán người liên hệ nhà cung cấp và ghi thời điểm kiểm tra lại.

## Quyết định

| Phạm vi | Đạt hay chưa đạt | Lý do và hạng mục còn mở | Người duyệt và ngày |
| --- | --- | --- | --- |
| A | — | — | — |
| B | — | — | — |
| C | — | — | — |
| Tích hợp | — | — | — |

Cập nhật bảng theo dõi sau buổi review. Nếu còn ca bắt buộc chưa PASS, giữ trạng thái chưa hoàn thành và ghi bước xác minh tiếp theo.

## Các biên bản đã lập

- [Biên bản phần A · A4-F5 ngày 11/12/2026](A-toi-uu-ghe/minh-chung/2026-12-11-A4-F5-bien-ban.md): AT-01–AT-06 PASS kỹ thuật; A1/A4 Chờ nghiệm thu. Các dòng Chưa chạy trong mẫu phía trên là chỗ điền khi sao chép, không phải trạng thái hiện tại.

- [Biên bản tích hợp C ngày 11/12](C-bao-mat/minh-chung/2026-12-11-C-tich-hop.md): 189 test PASS, nâng cấp V12 và gate C.
- [Bàn giao Git A/C vào main](2026-12-11-ban-giao-git-AC.md): commit và giới hạn nghiệm thu của hai nhánh.

- [Kiểm thử lại B và tích hợp A/B/C ngày 11/12](2026-12-11-ABC-tich-hop.md): B 156 PASS, bản ghép 218 PASS, OpenAPI 32 operations, migration V13.

- [Hoàn thiện B ngày 11/12](B-thanh-toan-hoan-tien/minh-chung/2026-12-11-B-hoan-thien.md): 224 test, Redis thật và 8 lượt k6 PASS; chưa có nghiệm thu sandbox/refund thật.
