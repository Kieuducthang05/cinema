# Bàn giao Git phần A · 11/12/2026

Phạm vi `phase2-a`: precheck ghế F4, hồi quy A, công cụ và bằng chứng F4/F5. Không đưa triển khai bảo mật C vào commit A. Mã A được tách trên gốc `80546f4`.

Verify mới trong checkout A: **158 test PASS**, không failure/error/skipped. JAR SHA-256 `10a3b2f133b086d67cc11dab0e80816499616ed4e34065b5871ff080de14e69f`. Toàn bộ **105 class production** trùng bytecode với JAR A riêng đã đo F5 (`f60316a2b3016a0cacf23d06ad5449f8299f1943d7b00d3a979804148e3067da`). Các khác biệt source do xuống dòng của checkout Windows không thay mã đã biên dịch.

[F5](2026-12-11-A4-F5-connection-va-nghiem-thu.md) giữ nguyên nguồn gốc và số liệu theo thời điểm đo. Cột A riêng là bằng chứng cho nhánh A; 187 test và bản A+C/benchmark trong F5 thuộc snapshot tích hợp có C, được bàn giao riêng ở `phase2-c`. Sửa readiness SMTP và test đi kèm được đưa cùng C vì A riêng chưa có phụ thuộc mail.

Theo yêu cầu trong chat, commit A và C được đưa lần lượt lên `phase2-a` và `phase2-c`, sau đó merge cả hai vào `main`. Các câu “chưa commit/push” trong báo cáo F4/F5 mô tả thời điểm đo, không thay lịch sử bằng chứng. Biên bản tích hợp sẽ ghi commit cụ thể sau khi chốt cả hai nhánh. A1/A4 vẫn chờ xác nhận nghiệm thu; thao tác Git không tự tạo chữ ký người duyệt.

Log và XML verify A ở checkout `publish-a-20261211/se-phase-01-main/target/` và `C:/project/se-phase-01-main/target/publish-ac-20261211/a-verify.log`, ngoài Git.
