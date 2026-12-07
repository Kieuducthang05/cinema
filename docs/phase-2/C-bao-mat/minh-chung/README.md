# Bằng chứng cho C · Chống lạm dụng và nâng bảo mật

Cấu hình ngưỡng theo môi trường, phản hồi 429/Retry-After, kiểm tra quota cạnh tranh, kết quả xác minh email và token hết hạn hoặc dùng lại. Che token và dữ liệu cá nhân trước khi lưu.

Đặt tên tệp theo mẫu `YYYY-MM-DD-ma-viec-lan-01.md`. Mỗi tệp ghi ngày chạy, người chạy, commit, môi trường, lệnh hoặc thao tác, kết quả thực tế, ca PASS/FAIL và liên kết dữ liệu gốc. Gắn tệp đó vào [báo cáo thực hiện](../bao-cao-thuc-hien.md).

| Ngày | Mã việc hoặc ca | Tệp hoặc link | Commit | Người chạy | Kết quả |
| --- | --- | --- | --- | --- | --- |
| — | — | Chưa có | — | — | Chưa chạy |
| 2026-12-07 | C1 · CT-01–CT-03 | [2026-12-07-C1-lan-01.md](2026-12-07-C1-lan-01.md) | Commit thêm tệp | Codex | 36/36 test PASS. CT-03 đã kiểm tra bộ đếm resend; kiểm tra route trong C3. |
| 2026-12-07 | C2 · CT-04–CT-05 | [2026-12-07-C2-lan-01.md](2026-12-07-C2-lan-01.md) | Commit thêm tệp | Codex | 36/36 test PASS, có kiểm tra cạnh tranh và rollback trên PostgreSQL. |
| 2026-12-07 | C3 · CT-06–CT-08 | [2026-12-07-C3-lan-01.md](2026-12-07-C3-lan-01.md) | Commit thêm tệp | Codex | 141/141 test Maven PASS. Kiểm tra bổ sung SMTP cục bộ, nâng cấp dữ liệu và seed đều đạt. |
