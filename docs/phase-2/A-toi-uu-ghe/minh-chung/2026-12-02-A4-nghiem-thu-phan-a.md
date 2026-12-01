# A4 · Nghiệm thu hiệu năng và tính đúng phần A

Đang thực hiện trên phase2-a ngày 02/12/2026. Chủ việc A/C đã nghiệm thu A3 trong chat cùng ngày. Báo cáo này sẽ được điền bằng kết quả thực thi; chưa có kết luận PASS cho A4.

## Phạm vi và tiêu chí đã chốt trước khi đo

- Chạy lại Maven verify, đối chiếu AT-01 đến AT-06 trên phần A, trước tích hợp B/C.
- Hai lượt browse/contention/race/book, warm-up 50 workflow/giây trong 60 giây, đo từ 50 và tăng gấp đôi tới 800 hoặc dừng theo tiêu chí bộ đo. Giữ step quá tải để phân tích giới hạn.
- Cùng snapshot A1 có SHA-256 d7a5134a39d182d6d7e15291947b8e0bce3ee93228fa4e8d740a71eef12fba77 và cùng profile Java/PostgreSQL/k6, không đổi fixture/API.
- So sánh chính ở tải 100: A2 giảm ít nhất 80% rows/call truy vấn xung đột trong contention; A3 giảm ít nhất 90% calls/workflow sơ đồ sau warm-up; p95 từng endpoint tối đa 110% mốc cao nhất hai lượt A1.
- Tải 100 cần 100% checks, 0 lỗi ngoài kỳ vọng, 0 dropped và không ghế trùng. Step tải cao dùng tiêu chí report.py: p95 ≤ 200 ms, lỗi ≤ 1%, checks ≥ 99%, không dropped và đạt ≥ 95% tốc độ mục tiêu.
- Đối chiếu contention/race từng step. Đối chiếu booking, ghế, giá và thanh toán sau mỗi lượt book, kể cả warm-up và step quá tải. Các query đối chiếu chạy sau tải, không đưa vào thống kê SQL của step.

## Trạng thái

Đang chạy. A1 vẫn giữ trạng thái nghiệm thu đã ghi; A2/A3 đã được chủ việc nghiệm thu. A4 và toàn bộ phần A cần xác nhận bàn giao sau khi đủ bằng chứng. B/C và nghiệm thu tích hợp được theo dõi riêng.
