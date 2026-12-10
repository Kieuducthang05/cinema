# A4-F3 · Giảm vòng JDBC ở các câu đọc

Bản F3 giữ transaction ghi/rollback, khóa suất, unique constraint và conditional
confirm. Guard chỉ cần Pending ID; đọc booking lấy đủ seats trong cùng SELECT;
đọc suất dùng declared query. Các câu đọc độc lập không cần transaction bao ngoài,
vẫn dùng transaction của caller khi đang có. Default method ở port giữ tương thích
cho adapter in-memory/B; code business vẫn độc lập Spring.

Maven verify phải chạy lại cho code mới. BookingReadPersistenceTest kiểm tra số
statement, số transaction, đủ ghế, expiry và caller rollback trên PostgreSQL.
Không thay pool 10, durability hoặc cấu hình cache để đạt số đo.

`run.ps1` chạy trước/sau bằng công cụ F2 rồi full baseline A1/bản F3. Nó cần
plan.json và các JAR/fixture đã freeze dưới target/a4-f3, cùng công cụ F2 đã build.
Tên container/log chưa được tồn tại. Đọc protocol F3 trong docs trước khi dùng.
`build-a1.ps1` dựng A1 trong source archive riêng, không checkout hoặc merge nhánh.
Đường dẫn JDK ghim theo máy đo gốc; chỉnh khi chuyển máy và ghi lại môi trường.

`full.mjs` sinh runner tạm trong target từ a1-baseline.mjs bằng marker bắt buộc.
Mỗi scenario warm-up 50/60s, đo 50 rồi đo bắt buộc 100 kể cả khi 50 FAIL; sau đó
tìm khoảng giới hạn đến 800, tái dùng 50/100 và midpoint theo grader gốc. Quyết định này được
ghi trước tải để tránh thiếu dữ liệu 100 như F1; A1 mới và F3 cùng thứ tự; vẫn giữ lịch sử warm-up/50/100 của A1 gốc.
Không so mức tăng tốc với full run cũ như thể history/instrumentation giống hệt.
Không agent/JFR/native sampler trong full load; telemetry chuẩn giữ nguyên.

Snapshot là F2 (+24h so gốc), kiểm tra suất tương lai. Giữ cả so sánh A1 mới trên
fixture này và guardrail A1 lịch sử, không thay ngưỡng sau đo. Lưu mọi step FAIL,
dropped, warm-up, DB verification; A4 không đóng chỉ vì test chức năng PASS.

## Đọc và kiểm tra bằng chứng 02/12/2026

Báo cáo và JSON nằm trong docs/phase-2/A-toi-uu-ghe/minh-chung, mã A4-F3.
154 test mới PASS; kết quả full còn FAIL hiệu năng, A4 giữ Cần sửa.
Raw tập hợp ở target/a4-f3/evidence/{focus,full}; ZIP bàn giao giữ ngoài Git.
Trong ZIP, chạy auditor với replay-repo và results/focus hoặc results/full.
Exit0 của audit xác nhận tính nhất quán, không xác nhận mọi tiêu chí PASS.
Đọc các cờ commonLoadPassed, matchedGuardrailPassed, historicalGuardrailPassed
và allPerformanceCriteriaPassed trong analysis.json của full.

Dùng Python chuẩn để kiểm tra CRC/manifest và chạy lại cả hai audit từ ZIP:

```text
python loadtest/f3/replay.py <duong-dan>/cinema-A4-F3-2026-12-02.zip
```

Replay giải nén vào thư mục tạm, kiểm tra analysis.json tái tạo giống từng byte.
Không cần Docker/JDK/DB cho bước kiểm tra bộ bằng chứng này.
