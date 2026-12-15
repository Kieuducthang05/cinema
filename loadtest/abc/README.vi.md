# Kiểm thử tải tích hợp A + B + C

Chạy từ thư mục gốc của checkout cần đo. Cần Java 21, Python 3.11+, Docker chạy Linux container và k6 bản native cho Windows có hỗ trợ `--local-ips`. Nếu k6 chưa có trên PATH thì đặt biến `K6_EXE` trỏ tới k6.exe.

```powershell
.\mvnw.cmd -B -DskipTests package
python -u loadtest/abc/run.py
```

## Chọn kịch bản

Mỗi lệnh dùng một CSDL mới. Chạy tuần tự để tránh hai bài đo tranh CPU và ổ đĩa. Dùng `--jar target/before.jar` khi cần chọn phiên bản cụ thể. Trường `commit` lấy HEAD của checkout đang chạy hoặc nhãn notebook, nên đối chiếu cả SHA-256 của JAR và phiên bản Flyway.

```powershell
foreach ($pool in 10,15,20,30) {
    python -u loadtest/abc/run.py --pool-check --pool $pool --label "after-$pool"
}
python -u loadtest/abc/run.py --payment-check
python -u loadtest/abc/run.py --stress-check --pool 15
.\loadtest\f2\build.ps1
python -u loadtest/abc/run.py --diagnose
```

- `--pool-check` dùng 700 khách thanh toán và 400 khách thử tranh ghế. Sau khi thử cùng IP và làm nóng, đo 100, 150, 200 luồng hỗn hợp/giây trong 12, 15, 15 giây rồi đo 40 đơn/giây trong 15 giây. Dùng `--vu-factor 2` nếu cần thử với gấp đôi VU.
- `--payment-check` dùng 1.000 khách thanh toán và 400 khách thử tranh ghế, chạy 100 luồng hỗn hợp/giây trong 30 giây, hủy một suất rồi đo riêng 20, 30, 40 và 25 đơn/giây trong 20 giây mỗi mức. `--stress-check` dùng 1.400 khách thanh toán và thêm 70 đơn/giây trong 15 giây trước bước phục hồi 25.
- Sau khi đo, kiểm tra 8 yêu cầu vượt quota và 8 yêu cầu chưa xác minh. Kịch bản pool chỉ thử 7 yêu cầu vượt quota để cộng với 3 lần giữ ghế trước đó vừa đủ 10 lần/phút. Nếu chưa ai đạt quota trong kịch bản pool, runner bỏ qua bước này và không ghi `guard_checks`.
- `--diagnose` cần JDK 21 và agent F2. Đo riêng 150 luồng/giây trong 15 giây bằng JFR, có đối soát DB và không thử thêm quota. Xem `trace` để biết thời gian trung bình theo loại yêu cầu. Dùng `commitMs` của JFR để đo JDBC commit vì `pg_stat_statements` có thể không ghi nhận hết các lần commit. Tách số liệu có agent khỏi bảng so sánh tải.

## Môi trường

- Runner tạo PostgreSQL 17 riêng trên cổng loopback ngẫu nhiên, chạy JAR trên cổng loopback khác, áp dụng Flyway và nạp `loadtest/seed.sql`. Không chạy ứng dụng thủ công. Không cần tài khoản SePay hay cấu hình .env.
- Cổng fake của Cinema xác thực HMAC của webhook. Redis tắt theo mặc định. Không gửi yêu cầu ra SePay. Cấu hình rate limit, quota, xác minh email và worker thanh toán giữ mặc định. Không đo gửi thư. Tài khoản seed đã xác minh, đăng nhập qua API trước mỗi nhóm.
- Ở chế độ đầy đủ, mỗi nhóm dùng 2.400 tài khoản thanh toán, 100 tài khoản tranh một ghế lúc bắt đầu, 300 tài khoản thử đặt ghế đó sau khi bị giữ. Cùng IP ở bước tranh ghế đầu nhóm, các bước còn lại dùng nhiều IP loopback mô phỏng khách độc lập. Mỗi khách thanh toán được luân phiên để không vượt 3 lượt giữ ghế. Mỗi đơn chọn một cặp suất và ghế riêng.
- Kịch bản hỗn hợp gồm 70% đọc sơ đồ ghế, 10% thử đặt ghế đã bị giữ (mong đợi 409 đúng mã ghế) và 20% đặt vé trọn luồng. Một lượt đặt trọn luồng gửi 5 yêu cầu lần lượt để giữ ghế, tạo thanh toán, báo có qua webhook, đọc trạng thái thanh toán và đọc vé. Kịch bản chuyên thanh toán dùng 100% luồng này.
- k6 phát tải theo lịch cố định. Mặc định số VU tối đa bằng giá trị lớn hơn giữa 100 và tải mục tiêu mỗi giây. Trong chế độ đầy đủ, dừng tăng tải hỗn hợp khi hai bước liên tiếp trượt hoặc tỷ lệ lỗi vượt 2%. Các lần đo sau kiểm tra khả năng phục hồi, thanh toán và hủy một suất trong lúc worker hoàn tiền chạy.
- Đánh giá từng bước bằng `loadtest/report.py`. Xem `status`, `reasons`, `p95_by_op` và `audit.ok` trong `target/abc-*/results.json`. Mã thoát thành công cho biết runner chạy xong và đối soát đạt. Các mức quá tải vẫn được giữ trong báo cáo. `workflow` đo thời gian trọn luồng đặt vé thành công, còn p95 chung tính theo từng HTTP request.
- Runner dọn token, Java và container riêng khi kết thúc. Những tệp k6 theo từng mức và log nằm trong target. Chỉ chia sẻ các báo cáo tổng hợp, tránh chia sẻ dữ liệu đăng nhập tạm hoặc log thô của môi trường.

Các tiêu chí kiểm tra độ trễ, lỗi và tải thực hiện nằm trong `loadtest/report.py`. Đây là phép đo cục bộ với cấu hình và thời lượng cụ thể. Thời gian mạng, QR, đối soát và giới hạn của nhà cung cấp bên ngoài cần một bài kiểm thử riêng.


## Kaggle riêng tư

Notebook [kaggle.ipynb](kaggle.ipynb) cần Internet để cài Java 21, PostgreSQL và tải k6 đã ghim SHA-256. Gắn một dataset **private** chứa `cinema-abc.zip` hoặc nội dung đã bung của nó. Ở gốc gói cần có `before.jar`, `after.jar`, `LICENSE`, `loadtest/abc/run.py`, `loadtest/abc/flow.js`, `loadtest/report.py`, `loadtest/seed.sql`, `loadtest/k6/lib/conflicts.js` và `abc-manifest.json` ánh xạ đường dẫn tương đối dùng dấu / sang mã SHA-256 của từng tệp ngoài manifest. Chỉ đóng gói đúng danh sách này. Giữ notebook riêng tư.

Notebook kiểm tra SHA-256, chạy hai bản cùng pool 10 rồi đo thanh toán ở bản sau. Mỗi lượt tạo PostgreSQL riêng bằng `--native-pg` với quyền khởi tạo cụm của tài khoản hệ thống postgres. Các tiến trình nghe trên loopback. Thư mục kết quả lưu thông tin môi trường và JSON tổng hợp. So sánh hai bản trong cùng môi trường vì CPU, ổ đĩa và phiên bản PostgreSQL có thể khác máy cục bộ.
