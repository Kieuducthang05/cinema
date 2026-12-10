# A4-F4 · Chẩn đoán race và đối chứng precheck ghế

Chạy từ repo gốc trên Windows/Java 21/Docker. Chỉ dùng database test riêng.
Không commit/push. Không thay workload A1, pool 10, durability hoặc ngưỡng p95.

1. Chạy `node loadtest/f4/prepare.mjs` đúng một lần. Nó freeze protocol và dịch
   starts_at/ends_at của 4.500 suất trong fixture F3 thêm 7 ngày, giữ mọi dữ liệu
   khác. Nếu chuyển ngày/máy, đọc và cập nhật protocol trước khi đo.
2. Chạy Maven verify mới trên F3; lưu JAR `target/a4-f4/before.jar`, XML trong
   `before-gate/` và log `before-verify.log`. Giữ JAR này trong mọi đối chứng.
3. `./loadtest/f4/run.ps1 -Mode diagnostic -Role before`: hai lượt race/contention,
   warm-up 50/60s và đo 100/60s, dùng agent/JFR/PG monitor F2. Công cụ F2 phải
   được build/calibrate trước; hash agent và dữ liệu biến đổi được ghi lại.
4. Khi chạy xong, `./loadtest/f4/export.ps1 -Role before` export từng recording và
   chạy audit. Phân rã trên cùng request; SQL lồng trong Acquire không cộng hai
   lần. Bắt cả abandon, nhưng không đưa abandon vào p95 hold của bộ nghiệm thu.
5. Dựa trên trace, thử precheck hẹp sau cleanup trong transaction ghi. Giữ unique
   constraint và fresh read sau rollback cho cuộc đua thật. Kiểm thử mới phải
   kiểm tra rollback cleanup, không lưu đơn nhiều ghế dở và thứ tự lỗi hiện có.
   Chạy verify, lưu `after.jar`, `after-gate/`, `after-verify.log` trước khi đo.
6. Chạy diagnostic/after và export/after với cùng cách trên. Nếu cơ chế không
   giảm chi phí hoặc gây hồi quy, loại ứng viên; giữ dữ liệu của thử nghiệm.
7. `./loadtest/f4/build-a1.ps1` dựng/verify A1 từ archive source riêng. Không
   checkout hoặc merge. Thực hiện ngoài cửa sổ đo tải.
8. Chạy `node loadtest/f4/prepare-full.mjs` trước full load: tạo fixture riêng
   bắt đầu ngày mai để tương thích browse preflight hôm nay/ngày mai, chỉ dịch
   lịch, giữ nguyên fixture chẩn đoán. Hash và lý do được freeze trong
   `full-fixture.json`. Chạy full/a1 rồi full/after trên cùng fixture full.
   Mỗi bản có hai lượt đủ bốn scenario; warm-up 50,
   đo 50 rồi luôn đo 100, sau đó tăng tải đến 800 hoặc dừng theo grader gốc.
   Full không bật agent/JFR/monitor F2. Không chạy build/audit nặng song song tải.
9. `python loadtest/f4/audit.py` tính lại raw và giữ cả ngưỡng A1 lịch sử lẫn
   baseline mới cùng fixture. Exit 0 chỉ nghĩa bằng chứng nhất quán. Đọc
   `allPerformanceCriteriaPassed` và từng cờ trong `target/a4-f4/full-analysis.json`.

Runner ghi commit gốc, cờ mã chưa commit, hash production source và JAR. Các log,
source runner sinh ra và container đều có tên riêng, từ chối ghi đè hoặc tự resume.
Raw nằm dưới `loadtest/results/a1/`, build/JFR/analysis nằm dưới `target/a4-f4/`;
đều ngoài Git. Báo cáo chính thức phải liên kết số liệu và giữ mọi FAIL/dropped.

Trong đợt 04/12, full/after dừng sau run-1 vì book quá tải và đối soát workflow
FAIL. `continuation.json` được ghi trước phần chạy tiếp. Lệnh
`./loadtest/f4/run.ps1 -Mode full -Role after -RunOnly 2` chỉ thực hiện lượt hai
trên DB/app mới, cùng JAR/fixture/cấu hình; giữ nguyên nguồn run-1. Cuối lượt hai,
tool ghi và giữ book FAIL thay vì dừng trước khi chốt metadata. Không thay workload
trong cửa sổ tải hoặc thay tiêu chí. Audit phải đọc cả hai output, xác nhận run
không trùng/thay thế, phân biệt bằng chứng nhất quán với workflow/atomicity PASS.
DB bị khởi động lại giữa hai phase là giới hạn so sánh, không coi đây là hai lượt
liền mạch của phase ban đầu. Lỗi run-1 vẫn chặn nghiệm thu.
