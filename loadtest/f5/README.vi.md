# A4-F5 · Tái hiện nghẽn connection và nghiệm thu

Chạy từ repo gốc trên Windows, Java 21, Node và Docker. Chỉ thao tác container
có tên `cinema-a4-f5-*`. Giữ nguyên kết quả F1–F4, pool 10, durability,
workload k6, ngưỡng lịch sử và các bước quá tải.

## Chuẩn bị

1. `node loadtest/f5/prepare.mjs`: tạo protocol và snapshot riêng trước tải.
   Chỉ dịch hai cột lịch chiếu; snapshot gốc có 4.500 suất được giữ nguyên.
   JAR A1/F4 được sao chép với hash và nguồn bản build đã verify.
2. `node loadtest/f5/build-tools.mjs`: dựng agent/export/monitor từ nguồn F2,
   có mã nguồn sinh ra để kiểm tra. F2 không bị sửa. Agent F5 bổ sung ID request
   và booking, exporter giữ các trường này. Không ghi token, email hoặc tham số SQL.
3. `./loadtest/f5/calibrate.ps1`: kiểm tra acquire, SQL chậm, INSERT thua cuộc,
   rollback, commit và collector PostgreSQL độc lập trước phép đo chẩn đoán.
4. `./loadtest/f5/build.ps1 -Role before`: verify mới mã hiện tại, giữ JAR,
   XML, source và manifest. Nếu sửa production/test, build `-Role after` mới.

Mỗi tên phase chỉ được chạy một lần; không ghi đè log hoặc tự resume. Lỗi
khởi động/cú pháp được giữ riêng, dùng tên mới sau khi sửa công cụ.

## Chẩn đoán

```powershell
./loadtest/f5/run.ps1 -Mode focus -Role f4 -Name focus-f4-book-next -Scenarios 'book'
./loadtest/f5/export.ps1 -Name focus-f4-book-next
```

`focus` dùng agent/JFR, hai lượt warm-up 50 rồi đo 50 và 100, mỗi bước 60 giây.
Chọn scenario trước phase; báo cáo rõ khi chỉ đo riêng book hoặc race. Có thể
chạy cả browse/contention/race/book để phân biệt máy mới với lịch sử tải. Đây là
phép chẩn đoán, không dùng latency có profiler để chốt nghiệm thu.

Collector PostgreSQL dùng một connection riêng, ghi timestamp client trước/sau,
PID, query ID, wait event, transaction start và blocker; không vay pool ứng dụng.
Collector HTTP chạy ở tiến trình riêng, timeout 1,5 giây, ghi mẫu thiếu và khoảng
cách thực. Không spawn `docker exec psql` định kỳ trong cửa sổ tải. Việc lấy SQL
statistics trước/sau bước tải vẫn giữ như A1. Phân tích request/SQL/acquire/commit
phải loại phần lồng nhau; `Usage` không cộng thêm vào tổng phân rã.

Focus book ghi ID request/booking và trạng thái client vào k6.log. JFR giữ
booking ID phía server để đối chiếu kết quả không nhận được ở client. Mã chẩn
đoán chỉ tác động bản sao k6 trong target; không đổi workload gốc. Full không
bật agent/JFR hoặc ghi flow từng request.

Đợt chẩn đoán đã xác minh ngày 10/12 mang tên `focus-f4-book-03`: 36.006/36.006
request client/server đối chiếu được. `focus-f4-fresh-02` là probe bị hủy vì
header chưa khớp agent; chỉ giữ để truy nguyên công cụ, không dùng nghiệm thu.
Các tên trong ví dụ phải được thay bằng tên mới nếu đã có output.

## Đo nghiệm thu

```powershell
./loadtest/f5/run.ps1 -Mode full -Role a1
./loadtest/f5/run.ps1 -Mode full -Role f4
# Sau khi sửa và build mới:
./loadtest/f5/run.ps1 -Mode full -Role after
```

Full giữ thứ tự warm-up/50/100 rồi tìm giới hạn tới 800 theo grader A1, hai lượt
đủ bốn scenario. Chạy từng phase tuần tự; không build/export/audit nặng song song
tải. DB/app được tạo lại giữa hai lượt theo protocol. Đối soát book FAIL vẫn được
ghi và chạy tiếp lượt đã lên kế hoạch; metadata luôn được chốt ở finally. Không
coi phase kết thúc là tất cả tiêu chí PASS.

`a1/f4` dùng schema V9 và JAR trước C. `before/after` dùng mã hiện tại: migrate
V9 lên V10 bình thường, xác minh khách seed trước tải và ghi adaptation, dùng
profile benchmark (tắt rate/quota, vẫn có xác minh và khóa account). Không coi
đây là phép đo A thuần hoặc nghiệm thu C; C phải có verify với kiểm soát bật.

Trong đợt 10/12, `full-before` dừng trước tải vì health kiểm tra SMTP không dùng
trong chế độ memory. Sửa riêng `application-benchmark.yml` để tắt mail health,
thêm `BenchmarkReadinessTest` tái hiện 503 trước sửa và xác nhận 200 sau sửa.
Gate mới 187 test PASS; JAR `after` và phase `full-after` giữ nguyên mọi ngưỡng.
`current.ps1` thực hiện phase này và audit trên baseline đã đạt; không chạy lại
hoặc ghi đè các phase A1/F4/before đã lưu. Khi tạo lại DB lượt hai, runner dùng
snapshot ban đầu của lượt một (đã migrate/xác minh), không dùng dữ liệu sau tải.

Ngày 11/12 kiểm tra lại thấy `full-after` bị gián đoạn ở race/200 lượt một,
không có book/lượt hai và Docker Desktop đã tắt. Giữ nguyên raw/metadata, audit
phase dở thành FAIL do thiếu dữ liệu. Sau khi khởi động lại Docker, chạy lại
**toàn bộ hai lượt** bằng cùng JAR 187 test, fixture và protocol đã freeze:

```powershell
./loadtest/f5/current.ps1 -Name full-after-retry-01
```

Tên trên là bằng chứng của lần khôi phục, không được dùng lại. Ghi nhận host
đã khởi động lại và các dịch vụ nền theo restart policy; không ghép dữ liệu dở
vào phase mới. A1/F4 đã hoàn tất trước đó vẫn được giữ nguyên làm đối chứng.
Fixture có suất sớm nhất 09:00 ngày 11/12/2026 Asia/Bangkok. Khi chạy ở ngày
khác phải lập phase/protocol và fixture mới trước tải theo cùng quy tắc dịch
lịch, không chỉnh fixture hay protocol của các phép đo đã lưu.

```powershell
& 'C:/Users/ADMIN/AppData/Local/Programs/pgAdmin 4/python/python.exe' loadtest/f5/audit.py --phase full-f4 --baseline full-a1
```

Audit chấm lại raw và kiểm tra hash/fixture/SQL/DB/collector. Exit 0 chỉ xác nhận
bằng chứng nhất quán. Cờ tổng bắt buộc cả baseline common100, đủ hai lượt và
metadata hai phase hoàn tất, bên cạnh guardrail lịch sử/mới, mục tiêu SQL và
book workflow/atomicity. Giữ FAIL của các bước quá tải trong báo cáo công suất.
Chỉ ghi nghiệm thu kỹ thuật đạt khi mọi tiêu chí bắt buộc đạt; xác nhận của
người phụ trách A1/A4 được ghi riêng, không tự tạo xác nhận thay người duyệt.

Sau khi phase khôi phục đã audit, tạo báo cáo và manifest ngoài cửa sổ tải:

```powershell
& 'C:/Users/ADMIN/AppData/Local/Programs/pgAdmin 4/python/python.exe' loadtest/f5/report.py --current full-after-retry-01
# Cập nhật và kiểm tra tài liệu bàn giao trước khi chốt manifest:
node loadtest/f5/manifest.mjs
& 'C:/Users/ADMIN/AppData/Local/Programs/pgAdmin 4/python/python.exe' loadtest/f5/verify-handoff.py
```

`report.py` phải nhận đúng `--current`; mặc định `full-after` là phase bị gián
đoạn và không đạt. Manifest lưu SHA-256 của cả raw thành công/thất bại, JAR,
source, XML, protocol, công cụ và tài liệu bàn giao. Kiểm tra từng hash trước
khi chuyển bằng chứng. Không build hoặc export JFR trong lúc đang đo tải.
`verify-handoff.py` kiểm tra toàn bộ manifest, source/test so với archive đã
verify, POM trong JAR, 187 test, báo cáo so với audit và các link tài liệu.

Raw/JAR/JFR/source/XML/manifest dưới `loadtest/results/f5/` và `target/a4-f5/`,
ngoài Git. Báo cáo chính thức dẫn đến JSON trong `docs/phase-2/A-toi-uu-ghe/minh-chung/`.
