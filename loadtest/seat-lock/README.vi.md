# Đo chi phí khóa ghế trên PostgreSQL

Phép đo khảo sát một bước của luồng đặt vé: kiểm tra ghế trống rồi ghi quyền chiếm ghế. Mỗi `seat_id` trong bộ dữ liệu đại diện cho một ghế của một suất. Cả hai phương án đều có ràng buộc duy nhất trên ghế đã chiếm. Phương án khóa trước chạy thêm `SELECT … FOR UPDATE` trên dòng ghế của suất trước khi kiểm tra. Phép đo chỉ dùng SQL, chưa tính HTTP, khóa suất, khóa tài khoản, quota hoặc đơn nhiều ghế.

## Chạy lại

Dùng PostgreSQL thử nghiệm và tài khoản có quyền tạo schema. Script tạo một schema với tên ngẫu nhiên và dọn schema đó khi kết thúc. Dùng Python 3 và psycopg 3 trong môi trường ảo.

```bash
python3 -m venv /tmp/cinema-lock-venv
/tmp/cinema-lock-venv/bin/pip install 'psycopg[binary]==3.2.13'
# Đặt SEAT_LOCK_DSN thành chuỗi kết nối đến PostgreSQL thử nghiệm.
/tmp/cinema-lock-venv/bin/python loadtest/seat-lock/compare.py --workers 8 --rounds 100 --pairs 4
```

Tám kết nối chờ nhau trước mỗi vòng rồi đồng thời chọn tám ghế riêng hoặc tranh một ghế mới. Sau mỗi lượt chạy, script đối chiếu số giao dịch thắng với số ghế đã ghi và số ghế phân biệt. Khi tranh một ghế, mỗi vòng phải có đúng một giao dịch thắng. Script trả exit code khác 0 nếu gặp deadlock hoặc sai số ghế.

## Kết quả ngày 12/12/2026

PostgreSQL 17.12 trong Docker Desktop trên macOS ARM64. Mỗi ô là trung vị của bốn lượt 100 vòng, đảo thứ tự hai phương án sau mỗi cặp. Tốc độ tính cả yêu cầu bị từ chối, lấy số yêu cầu chia cho tổng thời gian xử lý các vòng. p95 tính từ lúc client bắt đầu transaction đến lúc nhận kết quả commit hoặc rollback.

| Cách chọn | Cách ghi | Yêu cầu/giây | p95 (ms) | Lượt thắng / 800 |
| --- | --- | ---: | ---: | ---: |
| Ghế riêng | Kiểm tra rồi ghi | 1.968,7 | 5,37 | 800 |
| Ghế riêng | Khóa trước | 1.625,3 | 6,03 | 800 |
| Cùng một ghế | Kiểm tra rồi ghi | 1.700,4 | 5,82 | 100 |
| Cùng một ghế | Khóa trước | 837,4 | 10,27 | 100 |

Cả 16 lượt chạy đều đạt kiểm tra số ghế và có 0 deadlock. Với tám khách cùng tranh một ghế trong cấu hình này, bước khóa thêm làm p95 tăng từ 5,82 lên 10,27 ms. Để áp dụng con số cho endpoint đặt vé, cần đo cả transaction nghiệp vụ và phân bố tải thực tế.
