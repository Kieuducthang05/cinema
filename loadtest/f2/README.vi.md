# Bộ chẩn đoán A4-F2

Chỉ chạy local trên DB riêng. Giữ JAR ứng dụng; agent gắn vào tiến trình Java test,
không phải dependency production. `runner.mjs` tạo bản runner trong target/ từ
a1-baseline.mjs với các marker phải khớp; không sửa bộ chạy A1/F1.

1. Kiểm tra Java 21, Docker và thư viện Maven đã có. `build.ps1` ghim đường dẫn
   JDK/cache của máy đo gốc; chỉnh các đường dẫn đó khi chuyển máy, giữ phiên bản.
2. `build.ps1` biên dịch agent, exporter, monitor và harness, tạo JFC. Agent dùng
   Byte Buddy 1.18.11; calibration dùng PG JDBC 42.7.13, Hikari 7.0.2 và SLF4J 2.x.
3. `calibrate.ps1` cần tên container mới và port 15473 trống. Nó tạo DB riêng,
   kiểm tra acquire bị chặn, SQL trùng 23505/rollback/commit, rồi dừng container.
4. `fixture.py <repo>` tạo snapshot chẩn đoán từ đầu vào F1, dịch đúng starts_at
   và ends_at của 4.500 suất thêm 24 giờ. Không ghi đè fixture đã có. Nếu fixture
   lại hết thời điểm, lập phép đo mới và ghi thay đổi trước khi chạy.
5. `run.ps1` chạy theo protocol F2: control rồi profile, mỗi mode hai lượt
   contention/book, warm-up 50/60s và đo 100/60s, không sweep quá tải. Mỗi mode
   cần tên container chưa tồn tại, port 15472/18072 trống. Giữ nguyên JAR/hash.
   Control có telemetry và monitor PG 20Hz; profile thêm agent + JFR. Không
   bật native CPU/RAM sampler. Script từ chối log/container cũ để giữ bằng chứng.
6. Export JFR bằng `java -cp target/a4-f2-tools/classes cinema.f2.F2Export
   <recording.jfr> <output-directory>`. Recording được dump sau lượt, giữ local.

Agent chỉ trace request có X-F2-Phase=load, do bản k6 chẩn đoán gửi ở cả hai mode.
Ghi endpoint nhóm, request ID nội bộ, status, SQL category/SQLSTATE và backend PID;
không ghi UUID của khách, URL đầy đủ, SQL bind, mật khẩu hoặc token. Monitor có một
connection JDBC riêng trên CPU 6, lấy mẫu pg_stat_activity khoảng mỗi 50 ms,
ghi đồng hồ client trước/sau và server để xác định sai số ghép thời gian.

Acquire là thời gian HikariPool.getConnection(long). Usage tính từ checkout đến
ProxyConnection.close; usage bao SQL và transaction, không cộng lại vào tổng.
SQL đo PgStatement.execute(CachedQuery,ParameterList,int), có cả exception.
Commit/rollback đo API PgConnection, gồm cả lời gọi không cần gửi lệnh DB.
Không cộng p95 của các loại span thành p95 request. Phân rã trên cùng request;
phần còn lại trong filter gồm Hibernate, xử lý Java, serialization và logging.
Request span nằm trong filter Tomcat; thời gian trước filter không nằm trong span.

Kiểm tra agent thực sự transform đủ năm class trong app.log, mọi request/span
có coverage phù hợp với k6 và không có lỗi Byte Buddy/UNKNOWN trước khi diễn giải.
Wait samples là ảnh chụp tức thời; không thấy lock không chứng minh không có lock.
ClientRead khi idle không phải bằng chứng DB đang bận. Bộ này dùng tìm nguyên nhân,
không thay guardrail hoặc kết quả nghiệm thu A1/A4/F1. Xem báo cáo F2 trong docs/.

## Đọc số liệu sau tải

`audit.py <repo> <evidence-root>` dùng report.py, kiểm tra calibration/fixture,
coverage và phân rã cùng request. SQL lồng trong Acquire được phân bổ vào SQL
một lần; raw inclusive vẫn giữ trong requests.csv/span CSV và rawInclusiveComponents.
Thứ tự phân bổ khoảng chồng lấp: SQL, Commit, Rollback, Acquire; Usage báo riêng.
Exporter dùng stack ID ở jfr-events.csv và từ điển stacks.csv, giữ nguyên các
sự kiện thuộc sáu loại đã chọn và tối đa 48 frame; audit giải mã trước đối chiếu.
Exporter/audit được hoàn thiện sau phép đo; agent và JAR đang đo giữ nguyên.
Lấy mẫu telemetry ngủ 1 giây sau mỗi tick, cadence thực tế còn phụ thuộc thời
gian HTTP/docker exec; xem telemetrySpacingMs, không dùng pending peak=0 để
kết luận mọi request đều không chờ connection.
