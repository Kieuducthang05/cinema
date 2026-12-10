# Bằng chứng cho C · Chống lạm dụng và nâng bảo mật

Cấu hình ngưỡng theo môi trường, phản hồi 429/Retry-After, kiểm tra quota cạnh tranh, kết quả xác minh email và token hết hạn hoặc dùng lại. Che token và dữ liệu cá nhân trước khi lưu.

Đặt tên tệp theo mẫu `YYYY-MM-DD-ma-viec-lan-01.md`. Mỗi tệp ghi ngày chạy, người chạy, commit, môi trường, lệnh hoặc thao tác, kết quả thực tế, ca PASS/FAIL và liên kết dữ liệu gốc. Gắn tệp đó vào [báo cáo thực hiện](../bao-cao-thuc-hien.md).

| Ngày | Mã việc hoặc ca | Tệp hoặc link | Commit | Người chạy | Kết quả |
| --- | --- | --- | --- | --- | --- |
| 10/12/2026 | C1–C3 / CT-01, CT-04, CT-06, CT-07 (một phần) | [Biên bản lần 01](2026-12-10-C-kiem-thu-lan-01.md), [JSON](2026-12-10-C-ket-qua-lan-01.json) | Working tree gốc 80546f4, chưa commit | Codex | 60 hồi quy PASS; 5 nghiệm thu FAIL; chưa đạt C |
| 10/12/2026 | C1–C3 / CT-01–CT-08 sau sửa | [Biên bản lần 02](2026-12-10-C-kiem-thu-lan-02.md), [JSON](2026-12-10-C-ket-qua-lan-02.json) | Working tree gốc 80546f4, chưa commit | Codex | Full verify 186 PASS; Chờ nghiệm thu |

## Minh chứng C đã công bố trước lần tích hợp

- [C1 ngày 07/12](2026-12-07-C1-lan-01.md), commit 3e9d463.
- [C2 ngày 07/12](2026-12-07-C2-lan-01.md), commit af1c037.
- [C3 ngày 07/12](2026-12-07-C3-lan-01.md), commit ea26093.

Các kết quả này được giữ theo phiên bản cũ. Đợt bàn giao Git 11/12 dùng triển khai hardened và migration V12; xem biên bản tích hợp mới để biết commit/gate thực tế.

[Bàn giao tích hợp 11/12](2026-12-11-C-tich-hop.md), [source/gate](2026-12-11-C-tich-hop-so-lieu.json): 189 test PASS, hai ca nâng cấp legacy PASS.
