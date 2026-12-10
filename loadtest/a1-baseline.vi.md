# Chạy lại baseline A1 trên Windows

Bộ chạy này dùng kịch bản k6 hiện có cho browse, contention, race và book. Nó tạo PostgreSQL riêng, chạy ứng dụng từ JAR và lưu hai lượt đo theo cùng snapshot dữ liệu. Kết quả dùng để so sánh A2/A3 trên cùng môi trường.

## Chuẩn bị

Cần Java 21, Docker Desktop đang chạy, Node 18+ và k6 v2.3.0. Chạy từ thư mục gốc repo. Maven verify cần Docker cho Testcontainers.

```powershell
$env:JAVA_HOME = Split-Path (Split-Path (Get-Command java).Source)
.\mvnw.cmd verify
```

Bộ chạy mặc định tìm k6 tại `target/a1-tools/k6-v2.3.0-windows-amd64/k6.exe`. Có thể đặt `A1_K6` thành đường dẫn k6 đã cài. Dùng đúng phiên bản ghi trong môi trường baseline. [Hướng dẫn load test](README.vi.md)

## Chạy phép đo

```powershell
$env:A1_K6 = 'C:\duong-dan\k6.exe'
$env:A1_DURATION = '60'
$env:A1_MAX_RATE = '800'
node loadtest/a1-baseline.mjs
```

Mỗi scenario có warm-up 50 iteration/giây trong 60 giây, rồi đo từ 50 và tăng gấp đôi. Dừng khi một step vượt tiêu chí hoặc đạt trần cấu hình. Nếu có step đạt trước step hỏng, chạy thêm một mức ở giữa. Nếu đạt đến trần, báo throughput ít nhất bằng trần đã đo.

Bộ chạy ghim Java vào logical CPU 0–3 và k6 vào CPU 4–5 trên Windows. JVM dùng ActiveProcessorCount=4, heap 512–1536 MB, Hikari tối đa 10 kết nối. PostgreSQL dùng image postgres:17-alpine, quota 2 CPU và RAM 1536 MB. Cổng riêng là 15472 cho DB và 18072 cho app. Máy cần có ít nhất 6 logical CPU cho cấu hình này. Docker Desktop chia sẻ phần cứng máy chủ, vì vậy ghi môi trường và tác vụ nền khi so sánh các lần chạy.

Container mang tên `cinema-a1-baseline`, có label `cinema.task=A1`. Bộ chạy dừng container sau khi kết thúc và giữ dữ liệu để đối soát. Trước lượt mới, lưu đủ kết quả và snapshot, kiểm tra label của container do A1 tạo rồi xóa đúng container đó nếu cần giải phóng tên.

## Dữ liệu và cách đo

- Chạy migrations rồi seed một lần trên DB mới. Dump trước khi tạo booking và phục hồi dump cho lượt thứ hai, giữ nguyên các ID của seed.
- `book` dành vùng ghế riêng cho mỗi step. Offset tăng theo giá trị lớn hơn giữa lượt đến dự kiến và tổng lượt hoàn tất/lượt bị bỏ, cộng một slot đệm. Cách này tránh dùng lại ghế khi k6 tạo thêm iteration tại ranh giới thời gian.
- Kịch bản gốc được sao chép vào `target/a1-instrumented-k6`. Bản sao chỉ thêm nhãn endpoint và submetric p95. Các kịch bản gốc tiếp tục là nguồn cho luồng request, kiểm tra và phân loại xung đột.
- SQL dùng pg_stat_statements reset trước mỗi step đo. Thống kê bao gồm cả preflight/setup của step. P95 HTTP dùng tag phase:load để loại request chuẩn bị. Telemetry lấy khoảng mỗi giây và có thể bỏ mẫu nếu endpoint quá tải.
- Sau mỗi step contention/race, đối chiếu số dòng ghế với số đơn tạo trừ số đơn bỏ, xác nhận không có dòng ghế trùng và mọi 409 thuộc nhóm đã biết.

Để dùng snapshot cũ cho bản cải tiến A2/A3, trước khi chạy đặt `A1_SEED_SNAPSHOT` thành đường dẫn file seed-snapshot.sql đã lưu. Kiểm tra các suất cần đo còn trong tương lai và dùng cùng phiên bản PostgreSQL. Nếu tích hợp B/C làm đổi seed hoặc giao thức thanh toán, cập nhật fixture và mô tả phép đo tương ứng.

## Đầu ra

Mỗi lần chạy lưu dưới `loadtest/results/a1/<UTC timestamp>/`, được Git bỏ qua. environment.json có commit, hash JAR, hash seed/snapshot, cấu hình phần cứng và phiên bản công cụ. results.json chứa kết quả step.

Mỗi step có summary.json, k6.log, telemetry.json, statements.csv và database.json. Contention/race thêm verification.json. Token đăng nhập tạm được xóa sau scenario. Giữ snapshot và dữ liệu thô ở nơi chia sẻ nội bộ, gắn đường dẫn cùng checksum từ báo cáo A1. Báo cáo tóm tắt và hướng dẫn được quản lý trong Git.

## Tiêu chí

Dùng tiêu chí của [báo cáo gốc](report.py). p95 phase:load tối đa 200 ms, lỗi HTTP ngoài kỳ vọng tối đa 1%, checks ít nhất 99%, không dropped iteration và đạt ít nhất 95% tải mục tiêu. Kịch bản book cần được kiểm tra thêm để phát hiện ghế bị dùng lại giữa các step. Sai lệch bất biến DB làm phép đo không đạt tính đúng dù tốc độ vẫn tốt.

## Đo A2 trên cùng seed

Để đo lại đường tranh ghế, dùng A1_CONTAINER cho tên container riêng và A1_SCENARIOS để chọn contention,race. Bộ chạy vẫn làm nóng 50, đo 50 rồi 100 như tiền tố của baseline A1. Snapshot chỉ định qua A1_SEED_SNAPSHOT giữ nguyên dữ liệu và ID giữa các phiên bản.

```powershell
$env:A1_CONTAINER = 'cinema-a2-baseline'
$env:A1_MEASUREMENT = 'A2'
$env:A1_SCENARIOS = 'contention,race'
$env:A1_MAX_RATE = '100'
$env:A1_DURATION = '60'
$env:A1_SEED_SNAPSHOT = (Resolve-Path 'loadtest/results/a1/2026-11-30T20-39-28-199Z/seed-snapshot.sql').Path
node loadtest/a1-baseline.mjs
```

Kết quả lưu trong thư mục mới dưới loadtest/results/a1, trường measurement trong environment.json phân biệt lượt A2. Khi bắt đầu phép đo baseline đầy đủ mới, bỏ các biến chọn scenario và dùng lại MAX_RATE của phép đo đó.

## Đối chiếu book sau mỗi lượt

Runner ghi run-N/final-db-verification.json sau khi cả bốn kịch bản đã ngừng tạo tải. Tổng check giữ ghế và thanh toán thành công, kể cả warm-up và các step quá tải, phải khớp booking/ghế CONFIRMED của nhóm khách book 1–2000. Kiểm tra thêm giá ghế theo loại/basePrice, không booking ghi một phần và không ghế trùng. Nếu đối chiếu sai, runner dừng và giữ dữ liệu để điều tra. Các câu SQL này chạy sau mọi step nên không thay đổi pg_stat_statements đã xuất của phép đo. seed-timing.json lưu thời điểm bắt đầu/kết thúc dải suất và số suất đã qua giờ khi bắt đầu lượt.

## Đối chứng hẹp và ghi thời gian chờ

A1_JAR chọn JAR cần chạy, A1_APPLICATION_COMMIT ghi đầy đủ SHA mã ứng dụng tương ứng; metadata giữ riêng toolingCommit và checksum JAR. A1_MIN_RATE mặc định 50; đặt 100 cùng MAX_RATE=100 để chỉ đo tải 100 sau warm-up 50. Mặc định và chuỗi tăng tải đầy đủ giữ nguyên.

Khi cần chẩn đoán, A1_JFR_DIR bật ghi JFR và A1_JFR_SETTINGS trỏ tới tệp cấu hình JFC. Runner dump bản ghi trước khi dừng JVM, sau các step đo. Đối chứng trước/sau cần dùng cùng cấu hình JFR. Không dùng bộ đo hẹp hoặc có JFR để thay kết quả của bộ nghiệm thu đầy đủ; ghi rõ protocol trong báo cáo. Chỉ chia sẻ phần trích xuất cần thiết của bản ghi.

Runner dừng sớm nếu seed-timing.json cho thấy có suất đã qua giờ. Với snapshot cũ, kiểm tra cả khoảng thời gian dự kiến chạy; khi fixture hết hiệu lực cần dựng snapshot mới rồi đo lại mã trước/sau cùng dữ liệu. Khi chạy lại bộ đầy đủ, đặt A1_MIN_RATE=50 và xóa các biến override JAR/JFR/commit/recovery nếu đã dùng cho đối chứng.
