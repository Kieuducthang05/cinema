"""Publish the measured result; never convert audit success into performance PASS."""
import hashlib,json
from pathlib import Path
repo=Path(__file__).resolve().parents[2];root=repo/'target/a4-f4'
read=lambda p:json.loads(p.read_text(encoding='utf-8-sig'))
plan=read(root/'plan.json');full=read(root/'full-analysis.json');full_fixture=read(root/'full-fixture.json')
before=read(root/'diagnostic-before-analysis.json');after=read(root/'diagnostic-after-analysis.json')
assert full['summary']['evidenceConsistent'] and before['evidenceConsistent'] and after['evidenceConsistent']
summary=full['summary'];passed=summary['allPerformanceCriteriaPassed']
status='Chờ nghiệm thu' if passed else 'Cần sửa'
build=read(root/'after-build.json')
data=dict(measurement='A4-F4',status=status,plan=plan,fullFixture=full_fixture,build=build,full=full,diagnosticBefore=before,diagnosticAfter=after)
if (root/'continuation.json').exists():data['continuation']=read(root/'continuation.json')
dest=repo/'docs/phase-2/A-toi-uu-ghe/minh-chung'
(dest/'2026-12-04-A4-F4-so-lieu.json').write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
lines=['# A4-F4 · Chẩn đoán race và đối chứng đọc ghế trước khi ghi','',
 f'Ngày 04/12/2026. **A4/AT-06: {status}.** Mã chưa commit, chưa push; commit gốc `{plan["baseCommit"]}`.',
 f'JAR ứng viên SHA-256 `{build["jarSha256"]}`. Verify mới: **{summary["tests"]["tests"]} test PASS**, 0 failure/error/skipped; baseline A1 mới **{summary["baselineTests"]["tests"]} test PASS**.','',
 '## Kết luận','',
 ('Các tiêu chí kỹ thuật hiệu năng đều đạt trong hai lượt đo. Chờ chủ việc xác nhận nghiệm thu A4 và A1; chưa tự chốt phần A.' if passed else 'Kết quả kiểm tra bằng chứng nhất quán, nhưng còn tiêu chí hiệu năng FAIL. Chưa đủ điều kiện đóng A4 hoặc phần A.'),'',
 '## Thay đổi và tính đúng','',
 'Trong transaction tạo booking, sau khóa suất và cleanup Hold hết hạn, đọc đúng tập ghế yêu cầu. Nếu đã chiếm, trả SeatsTakenException theo thứ tự request trước INSERT. Unique constraint vẫn quyết định cuộc đua xuất hiện sau phép đọc; lỗi INSERT vẫn rollback rồi đọc mới bằng thời điểm hiện tại. Không đổi schema/API/pool/durability/cache hoặc hợp đồng B/C.','',
 'Bốn test mới kiểm tra từ chối trước INSERT, lỗi suất hủy ưu tiên, rollback cả cleanup khi đơn nhiều ghế bị từ chối, và đặt lại ghế sau nhả. Các test hiện có tiếp tục kiểm tra cạnh tranh, tính nguyên tử, Hold hết hạn, payment/cancel và cache. Test mock đường unique conflict được điều chỉnh để mô phỏng precheck thấy trống rồi request khác thắng.','',
 'Số liệu SQL requestedSeats ở F4 bao gồm cả precheck và đọc mới sau lỗi INSERT; không coi mọi lời gọi là fallback. Mỗi lần đọc vẫn chỉ xét tập ID yêu cầu, tối đa tám ghế. Tổng rollback cũng gồm nhánh từ chối sớm, nên không dùng riêng bộ đếm rollback để suy ra số INSERT lỗi.','',
 '## Protocol và giới hạn','',
 f'Fixture chẩn đoán dịch lịch 4.500 suất F3 thêm {plan["fixture"]["shiftDays"]} ngày, hash `{plan["fixture"]["sha256"]}`. Trước full load, phát hiện browse preflight chỉ chọn hôm nay/ngày mai, nên tạo fixture full riêng dịch {full_fixture["shiftDays"]} ngày, bắt đầu {full_fixture["browsePreflightDate"]}; hash `{full_fixture["sha256"]}`. Giữ nguyên bộ chẩn đoán, không thay workload. Mỗi cặp trước/sau dùng chung fixture của cặp; chỉ starts_at/ends_at thay đổi. Audit so từng trường và kiểm tra không có suất quá khứ ở mọi lượt.','',
 'Diagnostic: hai lượt mỗi bản, race rồi contention, warm-up 50/60s và đo 100/60s, cùng agent F2/JFR/PG 20Hz. Trace bao gồm hold 201/409 và abandon 204. Thành phần lồng nhau được loại trùng trên cùng request. Các tỷ lệ SocketRead/HikariPark là quan sát đối chiếu, không cộng vào phần phân rã chính. Hook shutdown có thể không chạy khi Windows terminate; không suy ra hook PASS khi thiếu log.','',
 'Full: A1 và ứng viên có hai bộ bước browse/contention/race/book; warm-up 50, đo 50 rồi bắt buộc 100, tiếp tục đến 800 hoặc dừng theo grader. Không agent/JFR/native sampler/PG monitor F2. Giữ pool 10 và fsync/synchronous_commit/full_page_writes bật. Test/build/export không chạy cùng cửa sổ tải. Giữ toàn bộ FAIL/dropped/quá tải.','',
 'Hai bản chạy theo thứ tự cố định trên máy local, chưa cô lập mọi dao động theo thời điểm hoặc nguyên nhân vật lý storage. Không diễn giải chênh lệch có profiler thành tốc độ production, hoặc số COMMIT API thành số WAL fsync. Guardrail A1 lịch sử được giữ cùng đối chứng baseline mới; không thay ngưỡng sau đo.','',
 '## Chẩn đoán trước/sau','',
 '| Bản | Lượt | Scenario | P95 HTTP ms | Pending peak | SQL lỗi trong hold |',
 '| --- | --- | --- | ---: | ---: | ---: |']
if summary['continuationUsed']:
    # Insert before the diagnostic heading rather than inside a table.
    at=lines.index('## Chẩn đoán trước/sau')
    lines[at:at]=['Ứng viên full dừng sau run-1 vì đối soát book FAIL. Giữ nguyên toàn bộ raw, log lỗi và environment.json chưa có finished; không ghi giả hoàn tất. Protocol chạy tiếp được ghi trong continuation.json trước khi chạy riêng run-2 với cùng JAR/fixture/cấu hình. Run-2 dùng container DB mới và app mới, nên đây là hai bộ đo qua hai phase, không phải hai lượt liền mạch của protocol ban đầu. Không thay thế run-1 hoặc chuyển FAIL thành PASS. Audit tổng hợp cả hai nguồn và giữ riêng cờ chất lượng dữ liệu/lượt đo.','']
for label,diagnostic in [('F3',before),('Ứng viên',after)]:
    for f in diagnostic['steps']:
        errors=sum(g['sqlErrors'] for g in f['groups'] if g['endpoint']=='hold')
        lines.append(f'| {label} | {f["run"]} | {f["scenario"]} | {f["p95"]:.3f} | {f["pendingPeak"]} | {errors} |')
lines+=['','| Bản | Lượt | Scenario | Endpoint/status | Chờ connection ở đuôi ≥p95 | SQL | Commit | Rollback |',
 '| --- | --- | --- | --- | ---: | ---: | ---: | ---: |']
for label,diagnostic in [('F3',before),('Ứng viên',after)]:
    for f in diagnostic['steps']:
        for g in f['groups']:
            shares=g['tailSharesPercent']
            lines.append(f'| {label} | {f["run"]} | {f["scenario"]} | {g["endpoint"]}/{g["status"]} | {shares["Acquire"]:.1f}% | {shares["SQL"]:.1f}% | {shares["Commit"]:.1f}% | {shares["Rollback"]:.1f}% |')
lines+=['','Phần còn lại là xử lý ngoài bốn loại span; tổng các phần đã loại trùng không vượt thời gian request. Phân rã chi tiết từng nhóm status, SQLSTATE, native events và mẫu PG ghép PID/span nằm trong JSON.','','## Nghiệm thu tải 100','',
 '| Lượt | Scenario | Endpoint | P95 ms | Ngưỡng lịch sử ms | Ngưỡng baseline mới ms | Lịch sử / mới |',
 '| --- | --- | --- | ---: | ---: | ---: | --- |']
for c in full['comparisons']:
    for e,v in c['endpoints'].items():
        lines.append(f'| {c["run"]} | {c["scenario"]} | {e} | {v["p95"]:.3f} | {v["historicalLimit"]:.3f} | {v["matchedLimit"]:.3f} | {"PASS" if v["historicalPassed"] else "FAIL"} / {"PASS" if v["matchedPassed"] else "FAIL"} |')
lines+=['','| Tiêu chí | Kết quả |','| --- | --- |']
for key in ('commonLoadPassed','historicalGuardrailPassed','matchedGuardrailPassed','layoutGoalPassed','conflictGoalPassed','bookWorkflowPassed','databaseAtomicityPassed','allPerformanceCriteriaPassed'):
    lines.append(f'| {key} | {"PASS" if summary[key] else "FAIL"} |')
lines+=['','## Việc còn lại','']
for proof in summary['bookChecks']:
    if proof['role']=='after' and not proof['passed']:
        lines.append(f'Đối soát book {proof["run"]} FAIL: HTTP ghi nhận hold={proof["held"]}, payment={proof["paid"]}; DB có {proof["bookings"]} booking, {proof["confirmed"]} CONFIRMED, {proof["pending"]} PENDING. Ghế trùng={proof["duplicateGroups"]}, booking thiếu/thừa ghế={proof["partialBookings"]}, lệch giá={proof["priceMismatches"]}. Không suy số Pending từ hiệu hold−payment khi có request timeout/kết quả HTTP không rõ.\n')
for timeout in summary['hikariTimeoutLogEvidence']:
    if timeout['role']=='after':lines.append(f'Log ứng viên {timeout["run"]} ghi Hikari timeout, max {timeout["maximumWaitMs"]} ms, hàng chờ max {timeout["maximumWaiting"]}. Đây là bằng chứng chờ connection tại request lỗi; chưa xác định duy nhất nguyên nhân giữ connection. Số dòng log không được coi là số request lỗi độc lập.\n')
if not passed:
    failed=sorted({c['scenario']+'/'+e for c in full['comparisons'] for e,v in c['endpoints'].items() if not v['historicalPassed'] or not v['matchedPassed']})
    failed_load=sorted({c['scenario'] for c in full['comparisons'] if c['status']!='held' or c['checks']!=1 or c['errors']!=0 or c['dropped']!=0})
    lines.append('Guardrail endpoint còn FAIL: '+(', '.join(failed) if failed else 'không có')+'. Chất lượng bước tải 100 còn FAIL: '+(', '.join(failed_load) if failed_load else 'không có')+'. Xem số gốc từng lượt ở bảng và JSON; không gộp hai lượt hoặc chọn lượt nhanh thay cho điểm FAIL.')
    lines+=['','Giữ precheck ở trạng thái ứng viên chưa nghiệm thu. Cần tái hiện các điểm full còn FAIL và phân rã request/SQL/acquire/commit trên chính các ca đó; số đo chẩn đoán trước/sau không chứng minh toàn bộ kết quả full hoặc nguyên nhân vật lý duy nhất. Nếu đổi điều kiện CPU/storage/tải nền, chốt protocol và baseline tương ứng trước lượt đo mới, đồng thời giữ guardrail lịch sử. Chưa đổi pool/durability, chưa nới ngưỡng, chưa xác nhận đóng A4.']
else:
    lines.append('Đạt các tiêu chí kỹ thuật đã chốt. Chờ chủ việc xem xét bằng chứng, giới hạn môi trường và xác nhận A1/A4 trước khi đóng phần A.')
lines+=['','## Mức tải cao nhất đạt trong các mốc đã thử','',
 '| Bản | Lượt | Scenario | Target | Workflow/s thực tế | P95 ms |',
 '| --- | --- | --- | ---: | ---: | ---: |']
for c in summary['capacities']:
    b=c['best']
    lines.append(f'| {c["role"]} | {c["run"]} | {c["scenario"]} | {b["target"] if b else "Chưa có mức đạt"} | {format(b["achieved"],".2f") if b else "—"} | {format(b["p95"],".3f") if b else "—"} |')
lines+=['','Các mức trên chỉ thuộc các step đã đo, không phải cam kết công suất production. Mọi step FAIL và quá tải vẫn nằm trong số liệu đầy đủ.',
 f'Ứng viên: {summary["steps"]} step đo, {summary["requests"]:,} request phase:load. Có đủ 8 điểm scenario/lượt ở tải 100. Đối soát book và từng step tranh ghế đều được audit từ raw.',
 f'Chất lượng tải 100 của baseline mới: {"PASS" if summary["baselineCommonLoadPassed"] else "FAIL ở ít nhất một điểm; không coi baseline mới là bằng chứng môi trường ổn định"}. Các điểm baseline và mọi step quá tải nằm trong JSON.',
 '','## Bằng chứng và tái kiểm tra','',
 '[Số liệu đầy đủ](2026-12-04-A4-F4-so-lieu.json), [công cụ F4](../../../../loadtest/f4/README.vi.md). Raw ở các output trong JSON; JFR/build/gates/protocol/hash ở `target/a4-f4/`, ngoài Git. Chạy `python loadtest/f4/diagnose.py before`, `... after`, rồi `python loadtest/f4/audit.py` để kiểm lại; cần giữ nguyên raw và fixture tham chiếu.','',
 'A1 và A4 vẫn cần xác nhận nghiệm thu chủ việc. A2/A3/F2 giữ trạng thái đã nghiệm thu; B/C và tích hợp theo dõi riêng. Không commit, push hoặc merge trong đợt này.','']
(dest/'2026-12-04-A4-F4-race-precheck.md').write_text('\n'.join(lines),encoding='utf-8')
print(json.dumps(dict(status=status,tests=summary['tests'],allPerformanceCriteriaPassed=passed)))
