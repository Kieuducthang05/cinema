# Bằng chứng cho A · Tối ưu đặt và xem ghế

Báo cáo trước/sau, thông tin môi trường, execution plan và kết quả đối chiếu ghế. Dữ liệu thô k6, log và báo cáo lớn lưu theo quy ước load test của repo rồi gắn link.

Đặt tên tệp theo mẫu `YYYY-MM-DD-ma-viec-lan-01.md`. Mỗi tệp ghi ngày chạy, người chạy, commit, môi trường, lệnh hoặc thao tác, kết quả thực tế, ca PASS/FAIL và liên kết dữ liệu gốc. Gắn tệp đó vào [báo cáo thực hiện](../bao-cao-thuc-hien.md).

| Ngày | Mã việc hoặc ca | Tệp hoặc link | Commit | Người chạy | Kết quả |
| --- | --- | --- | --- | --- | --- |
| 01/12/2026 | A1 / AT-01 | [Baseline và mốc so sánh](2026-12-01-A1-baseline.md) | 17e6b66 | Codex | 128 test PASS, 37 step, 18 kiểm tra SQL PASS, chờ nghiệm thu |
| 01/12/2026 | A2 / AT-02, AT-03 | [Truy vấn tranh ghế](2026-12-01-A2-truy-van-tranh-ghe.md) | 188a54c | Codex | 133 test PASS, 8 step, 8 đối chiếu SQL PASS, chủ việc A/C đã nghiệm thu 01/12/2026 |
| 01/12/2026 | A3 / AT-04, AT-05 | [Cache sơ đồ ghế tĩnh](2026-12-01-A3-cache-so-do-ghe.md), [số liệu](2026-12-01-A3-so-lieu.json) | 819aea9 | Codex | 148 test PASS, 8 step, 4 đối chiếu SQL PASS, chủ việc A/C đã nghiệm thu 02/12/2026 |
| 02/12/2026 | A4 / AT-01–AT-06 | [Nghiệm thu phần A](2026-12-02-A4-nghiem-thu-phan-a.md), [biên bản](2026-12-02-A4-bien-ban.md) | 9732c4b | Codex | 148 test PASS; 33 step; Cần sửa |
| 02/12/2026 | A4-F1 | [Đo lại không sampler](2026-12-02-A4-F1-do-lai-khong-sampler.md), [số liệu](2026-12-02-A4-F1-so-lieu.json) | 9732c4b / tooling 1b954f6 | Codex | 35 step; 19 + 2 kiểm tra DB PASS; F1 chưa đóng, A4 Cần sửa |
| 02/12/2026 | A4-F2 | [Phân rã thời gian chờ](2026-12-02-A4-F2-phan-ra-thoi-gian-cho.md), [số liệu](2026-12-02-A4-F2-so-lieu.json) | ứng dụng 9732c4b / protocol 3622f4c | Codex | 8 step, 71.627 request, 4 + 4 kiểm tra DB PASS; chủ việc A/C đã nghiệm thu F2 ngày 02/12/2026, A4 Cần sửa |
| 02/12/2026 | A4-F3 | [Giảm vòng JDBC](2026-12-02-A4-F3-giam-vong-jdbc.md), [số liệu](2026-12-02-A4-F3-so-lieu.json) | ứng viên 37b8916 / protocol 8bf5088 | Codex | 154 test PASS mới; 35 step F3; SQL/DB nhất quán; còn FAIL hiệu năng, A4 Cần sửa |
| 04/12/2026 | A4-F4 | [Chẩn đoán race và precheck](2026-12-04-A4-F4-race-precheck.md), [số liệu](2026-12-04-A4-F4-so-lieu.json) | local gốc 80546f4, chưa commit/push | Codex | 158 test PASS; 29 step/362.242 request; 8 điểm common100 qua hai phase, book lượt một workflow FAIL/Hikari timeout, lượt hai chạy tiếp riêng; A4 Cần sửa |
| 11/12/2026 | A4-F5 / AT-01–AT-06 | [Nghiệm thu lại](2026-12-11-A4-F5-connection-va-nghiem-thu.md), [số liệu](2026-12-11-A4-F5-so-lieu.json), [biên bản](2026-12-11-A4-F5-bien-ban.md) | local gốc 80546f4, JAR/source hash trong biên bản, chưa commit/push | Codex | 187 test PASS mới; A riêng 43 bước/1,000,707 request và A+C/benchmark 44 bước/1,114,872 request, mỗi bản 8/8 common100, SQL/guardrail/DB/collector PASS; A1/A4 Chờ nghiệm thu |
