"""Create the F5 handoff from audited results; missing/failed phases remain explicit."""
import argparse,json,sys,re,xml.etree.ElementTree as ET
from pathlib import Path
from datetime import datetime,timezone,timedelta
sys.dont_write_bytecode=True
repo=Path(__file__).resolve().parents[2];root=repo/'target/a4-f5'
read=lambda p:json.loads(p.read_text(encoding='utf-8-sig'))
args=argparse.ArgumentParser();args.add_argument('--baseline',default='full-a1');args.add_argument('--pure',default='full-f4');args.add_argument('--current',default='full-after');a=args.parse_args()
def optional(name):
    p=root/(name+'-analysis.json');return read(p) if p.exists() else None
baseline=optional(a.baseline);pure=optional(a.pure);current=optional(a.current)
diagnostic=read(root/'focus-f4-book-03-diagnostic.json');plan=read(root/'plan.json');protocol=read(root/'protocol-before-full.json')
technical=bool(pure and current and pure.get('allPerformanceCriteriaPassed') and current.get('allPerformanceCriteriaPassed'))
stamp=datetime.now(timezone(timedelta(hours=7))).isoformat()
result=dict(updatedAt=stamp,measurement='A4-F5',technicalAcceptancePassed=technical,ownerAcceptance='Chưa có xác nhận mới của chủ việc A1/A4',
  plan=plan,protocol=protocol,diagnostic=diagnostic,baseline=baseline,pure=pure,current=current,
  discardedProbes=['focus-f4-fresh: generated syntax failure before load','focus-f4-fresh-02: collector probe, missing HTTP tracer header; aborted and preserved'],
  limitations=['Shared Windows/Docker host; unrelated background services left running.','F5 collectors and post-step drain differ from F4; paired versions use the same F5 protocol, with historical guardrails retained.','Fresh-focus book passed but does not isolate the physical storage cause of historical F4 failures.','Current benchmark disables C rate/quota; verification/account locking remain. C production load is separate.'])
selected={a.baseline,a.pure,a.current}
result['otherFullAttempts']={p.name.removesuffix('-analysis.json'):read(p) for p in root.glob('full-*-analysis.json') if p.name.removesuffix('-analysis.json') not in selected}
failed_start=repo/'loadtest/results/f5/full-before/environment.json'
result['startupFailures']=[]
if failed_start.exists() and not read(failed_start).get('completed'):
    result['startupFailures'].append(dict(phase='full-before',reason='Unused SMTP health probe in memory benchmark caused Application health timeout',
        loadStarted=any(failed_start.parent.rglob('summary.json')),environment=read(failed_start),log='target/a4-f5/full-before.log'))
result['interruption']=read(root/'full-after-interruption.json') if (root/'full-after-interruption.json').exists() else None
dest=repo/'docs/phase-2/A-toi-uu-ghe/minh-chung';prefix=stamp[:10]+'-A4-F5'
(dest/(prefix+'-so-lieu.json')).write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
lines=['# A4-F5 · Chẩn đoán connection và nghiệm thu lại phần A','',
  'Cập nhật '+stamp+'. **Kết luận kỹ thuật: '+('Đạt, chờ chủ việc xác nhận A1/A4.' if technical else 'Chưa đạt; giữ A4 ở trạng thái Cần sửa.')+'**','',
  '## Tổng quan kết quả','',
  '| Bản | Phase / bước đo / request phase:load | Tải chung 100 đạt | Giảm layout calls/workflow tối thiểu | Giảm contention rows/call tối thiểu |',
  '| --- | --- | --- | ---: | ---: |']
for label,p in [('A riêng',pure),('A+C/benchmark',current)]:
    if not p:
        lines.append(f'| {label} | Chưa có audit | Chưa xác nhận | — | — |');continue
    c=p['candidate'];common=[r for r in c['steps'] if r['target']==100]
    layout=[v['layoutReductionPercent'] for v in p['comparisons']]
    conflict=[v['conflictRowReductionPercent'] for v in p['comparisons'] if v.get('conflictRowReductionPercent') is not None]
    good=sum(r['status']=='held' and r['errors']==0 and r['checks']==1 and r['dropped']==0 for r in common)
    lines.append(f'| {label} | `{c["name"]}` / {len(c["steps"])} / {sum(r["requests"] for r in c["steps"]):,} | {good}/8 | {min(layout):.3f}% | {min(conflict):.3f}% |')
lines+=['','Tổng request chỉ cộng `phase:load` của các bước đo, không cộng warm-up; warm-up được ghi riêng. Đối soát book bao phủ cả warm-up và mọi bước tải. Bảng tổng quan không thay kết luận từng guardrail endpoint, chất lượng collector và đối soát book bên dưới. Bước quá tải vẫn giữ FAIL; đạt tải 100 không xác nhận mọi mức tới 800.','',
  '## Phạm vi và bản được đo','',
  '| Bản | JAR / source | Kiểm thử |','| --- | --- | --- |']
current_role=current['candidate']['environment']['f5Role'] if current else ('after' if (root/'after-build.json').exists() else 'before')
for role,label in [('a1','A1 trước tối ưu, schema V9'),('f4','A đã có precheck F4, schema V9'),(current_role,'Mã hiện tại A+C, schema V10/benchmark')]:
    build=read(root/(role+'-build.json'))
    gate=root/(role+'-gate') if role in ('before','after') else repo/'target/a4-f4'/('a1-gate' if role=='a1' else 'after-gate')
    count=sum(int(ET.parse(p).getroot().get('tests','0')) for p in gate.glob('TEST-*.xml'))
    lines.append(f'| {label} | `{build["jarSha256"]}` | {count} PASS; '+('verify mới F5' if role in ('before','after') else 'kế thừa gate của đúng JAR đã verify tại F4')+' |')
lines+=['','Working tree gốc `'+plan['baseCommit']+'`, chưa commit/push. F5 bổ sung công cụ đo và kiểm tra chất lượng nghiệm thu; mọi thay đổi production mới nếu có phải gắn build/gate riêng. Xác nhận chủ việc được ghi riêng, không suy từ test PASS.','',
  '## Protocol và thay đổi công cụ','',
  '- Giữ workload k6, seed lõi, warm-up 50 rồi đo 50/100, tìm giới hạn đến 800, hai lượt, pool 10 và durability bật. Chỉ dịch starts_at/ends_at của 4.500 suất; hash fixture `'+plan['fixture']['sha256']+'`.',
  '- Collector PostgreSQL dùng connection độc lập; collector HTTP chạy ở tiến trình riêng, ghi mẫu thiếu/khoảng cách. Không spawn docker exec định kỳ trong cửa sổ tải.',
  '- Sau mỗi bước tải, ngoài cửa sổ đo, đợi hai lần quan sát không còn hàng chờ pool hoặc transaction ứng dụng đang hoạt động. Không reset dữ liệu giữa các scenario, không xóa lịch sử quá tải. Baseline và ứng viên dùng cùng protocol mới.',
  '- Giữ book FAIL nếu có; chốt metadata và chạy tiếp lượt đã định trước. Cờ tổng bắt buộc baseline common100, đủ hai lượt và hai phase hoàn tất.',
  '- A+C: migrate V9→V10 bình thường, xác minh khách seed trước tải, tắt rate/quota và worker mail cho benchmark; kiểm tra xác minh/khóa account vẫn hoạt động. Đây không phải nghiệm thu tải bảo mật C.','',
  '## Chẩn đoán book trước full','',
  f'Đối chiếu **{diagnostic["clientMatched"]}/{diagnostic["clientFlowCount"]} request client/server**, không có request client FAIL trong các bước đo. Hai lượt book đối soát DB PASS (11.966/11.966 và 12.002/12.002); warm-up lượt một vẫn giữ FAIL 37 dropped, không dùng để chốt SLA.','',
  '| Lượt | Endpoint tải 100 | p95 server ms | Acquire ở đuôi p95 | SQL | Commit |','| --- | --- | ---: | ---: | ---: | ---: |']
if baseline:
    env=baseline['candidate']['environment']
    with (repo/'loadtest/results/f5'/baseline['candidate']['name']/'run-1/app.log').open(encoding='utf-8-sig') as f:head=f.read(8192)
    found=re.search(r'using Java (\S+)',head);java=found[1] if found else '21 (xem app.log)'
    position=lines.index('## Protocol và thay đổi công cụ')
    lines[position:position]=['## Môi trường','',
      '| Thành phần | Giá trị |','| --- | --- |',
      '| Host | '+env['platform']+' '+env['release']+'; '+env['cpu']+'; '+str(env['logicalCpus'])+' logical CPU; '+f'{env["memoryBytes"]/1024**3:.2f}'+' GiB RAM |',
      '| Java | OpenJDK '+java+'; `JAVA_HOME` ghim trong run.ps1; '+env['javaHeap']+' |',
      '| PostgreSQL | '+env['postgresVersion'].split(',')[0]+'; '+env['postgres']+' |',
      '| Công cụ | '+env['node']+' / '+env['k6']+' |',
      '| Affinity | '+env['javaAffinity']+'; '+env['k6Affinity']+' |',
      '| Durability | '+', '.join(k+'='+v for k,v in env['durability'].items())+' |','']
if result['startupFailures']:
    position=lines.index('## Môi trường') if '## Môi trường' in lines else lines.index('## Protocol và thay đổi công cụ')
    lines[position:position]=['## Sửa readiness của profile benchmark','',
      '`full-before` dừng trước tải vì MailHealthIndicator kiểm tra SMTP localhost trong khi chế độ mail là memory và worker benchmark tắt. Health trả 503; log và metadata FAIL được giữ nguyên, không gán số đo hiệu năng cho phase này.',
      'Thêm `management.health.mail.enabled=false` riêng trong `application-benchmark.yml`. Test HTTP thật `BenchmarkReadinessTest` với PostgreSQL và SMTP port 1 không chạy tái hiện RED 503 trước sửa; gate verify mới xác nhận GREEN 200 sau sửa. Profile production giữ cấu hình health của nó.',
      'Đóng gói JAR `after` và đo mới `full-after` theo đúng workload/pool/durability/ngưỡng F5. Các helper runner/collector/auditor đã freeze không thay đổi.','']
if result['interruption']:
    position=lines.index('## Protocol và thay đổi công cụ')
    lines[position:position]=['## Đợt đo bị gián đoạn và chạy lại','',
      '`full-after` bị gián đoạn trong race/200 lượt một; chưa có book hoặc lượt hai. Khi kiểm tra lại không còn tiến trình tải và Docker Desktop đã tắt. Không gán finished hoặc PASS cho dữ liệu này; giữ nguyên raw và metadata gốc.',
      'Chạy lại trọn hai lượt ở phase `'+a.current+'` với cùng JAR đã qua 187 test, fixture, runner/collector/auditor đã freeze, pool, durability và ngưỡng. Không ghép lượt đo dở vào phase mới. Ghi nhận môi trường được khởi động lại; số đo A1/F4 trước gián đoạn và ngưỡng lịch sử vẫn được giữ để đối chiếu.','']
for g in diagnostic['groups']:
    if g['rate']==100:
        p=g['tailPercent'];lines.append(f'| {g["run"]} | {g["endpoint"]}/{g["status"]} | {g["p95"]:.3f} | {p.get("Acquire",0):.1f}% | {p.get("SQL",0):.1f}% | {p.get("Commit",0):.1f}% |')
baseline_lines=[]
if baseline:
    baseline_lines+=['','## Baseline F5 tại tải chung 100','',
      '| Lượt | Scenario/endpoint | p95 ms | Workflow/s | Lỗi % / checks % / dropped |','| --- | --- | ---: | ---: | --- |']
    for r in baseline['candidate']['steps']:
        if r['target']!=100:continue
        for endpoint,p95 in r['endpoints'].items():
            baseline_lines.append(f'| {r["run"]} | {r["scenario"]}/{endpoint} | {p95:.3f} | {r["achieved"]:.2f} | {100*r["errors"]:.4f} / {100*r["checks"]:.4f} / {r["dropped"]} |')
lines+=['','Các phần được tính trên cùng request và loại trùng span lồng nhau. Mẫu PostgreSQL ghép PID/thời gian client với Commit có WALWrite/WalSync. Không đồng nhất số COMMIT API với số fsync; không kết luận duy nhất về storage vật lý. Docker clock có độ lệch, ghép mẫu bằng timestamp client trước/sau thay vì so UTC server trực tiếp. Hai probe lỗi công cụ được giữ riêng và loại khỏi kết luận chẩn đoán/nghiệm thu.','',
  '## Kết quả nghiệm thu full','',
  '| Tiêu chí | A riêng | Mã hiện tại A+C/benchmark |','| --- | --- | --- |']
if baseline_lines:
    position=lines.index('## Kết quả nghiệm thu full');lines[position:position]=baseline_lines+['']
keys=[('fullUnprofiled','Full không profiler/JFR'),('bothPhasesCompleted','Hai phase hoàn tất'),('bothRunsComplete','Đủ hai lượt/bốn scenario'),('baselineCommonLoadPassed','Baseline tải 100 đạt'),('commonLoadPassed','Ứng viên tải 100 đạt'),('historicalGuardrailPassed','Guardrail lịch sử'),('matchedGuardrailPassed','Guardrail baseline mới'),('layoutGoalPassed','Layout giảm ≥90% calls/workflow'),('conflictGoalPassed','Contention giảm ≥80% rows/call'),('bookWorkflowPassed','Đối soát book'),('databaseAtomicityPassed','Atomicity DB'),('independentCollectorCoverage','Chất lượng collector độc lập')]
for key,label in keys:
    values=[('PASS' if p['acceptance'].get(key) else 'FAIL') if p else 'Chưa chạy/Chưa audit' for p in (pure,current)]
    lines.append('| '+label+' | '+' | '.join(values)+' |')
for label,p in [('A riêng',pure),('A+C/benchmark',current)]:
    if not p:continue
    c=p['candidate'];lines+=['',f'### {label}: endpoint tại tải 100','',
      '| Lượt | Scenario/endpoint | p95 ms | Ngưỡng lịch sử ms | Ngưỡng mới ms | Lịch sử / mới |','| --- | --- | ---: | ---: | ---: | --- |']
    for comparison in p['comparisons']:
        for endpoint,e in comparison['endpoints'].items():
            lines.append(f'| {comparison["run"]} | {comparison["scenario"]}/{endpoint} | {e["p95"]:.3f} | {e["historicalLimit"]:.3f} | {e["matchedLimit"]:.3f} | '+('PASS' if e['historicalPassed'] else 'FAIL')+' / '+('PASS' if e['matchedPassed'] else 'FAIL')+' |')
    lines+=['',f'### {label}: SQL sơ đồ tĩnh trước/sau tại tải 100','',
      '| Lượt | Scenario | Calls A1 → ứng viên | Calls/workflow A1 → ứng viên | Giảm | SQL tổng ms A1 → ứng viên |','| --- | --- | --- | --- | ---: | --- |']
    for comparison in p['comparisons']:
        r=next(r for r in c['steps'] if r['run']==comparison['run'] and r['scenario']==comparison['scenario'] and r['target']==100)
        b=next(b for b in p['baseline']['steps'] if b['run']==r['run'] and b['scenario']==r['scenario'] and b['target']==100)
        x,y=b['sql']['layout'],r['sql']['layout']
        lines.append(f'| {r["run"]} | {r["scenario"]} | {x["calls"]} → {y["calls"]} | {x["calls"]/b["iterations"]:.6f} → {y["calls"]/r["iterations"]:.6f} | {comparison["layoutReductionPercent"]:.3f}% | {x["totalMs"]:.3f} → {y["totalMs"]:.3f} |')
    lines+=['',f'### {label}: SQL xung đột contention trước/sau tại tải 100','',
      '| Lượt | Rows/call A1 → ứng viên | SQL mean ms A1 → ứng viên | Giảm rows/call |','| --- | --- | --- | ---: |']
    for comparison in p['comparisons']:
        if comparison['scenario']!='contention':continue
        r=next(r for r in c['steps'] if r['run']==comparison['run'] and r['scenario']=='contention' and r['target']==100)
        b=next(b for b in p['baseline']['steps'] if b['run']==r['run'] and b['scenario']=='contention' and b['target']==100)
        x,y=b['sql']['occupancy'],r['sql']['requestedSeats']
        lines.append(f'| {r["run"]} | {x["rowsPerCall"]:.6f} → {y["rowsPerCall"]:.6f} | {x["totalMs"]/x["calls"]:.6f} → {y["totalMs"]/y["calls"]:.6f} | {comparison["conflictRowReductionPercent"]:.3f}% |')
    lines+=['','Requested-seat SQL của ứng viên gồm precheck và fresh read sau rollback. SQL CSV gồm setup sau khi reset statistics; HTTP phase:load loại setup. Thời gian pg_stat_statements chỉ là thời gian statement trên DB, không thay thời gian acquire/HTTP/commit hoặc số fsync.']
    lines+=['',f'### {label}: mức tải cao nhất đạt trong các bước đã thử','',
      '| Lượt | Scenario | Target/s | Workflow/s | p95 ms |','| --- | --- | ---: | ---: | ---: |']
    for run in ('run-1','run-2'):
        for scenario in ('browse','contention','race','book'):
            held=[r for r in c['steps'] if r['run']==run and r['scenario']==scenario and r['status']=='held']
            best=max(held,key=lambda r:r['target']) if held else None
            lines.append(f'| {run} | {scenario} | '+(f'{best["target"]} | {best["achieved"]:.2f} | {best["p95"]:.3f}' if best else 'Chưa có mức đạt | — | —')+' |')
    lines+=['',f'### {label}: mọi bước tải và giới hạn đã thử','',
      '`held` = PASS theo grader baseline của bước tải; `broke` = FAIL, lý do được giữ nguyên. Guardrail endpoint lịch sử/mới được chấm riêng tại tải chung 100 ở bảng trên.','',
      '| Lượt | Scenario | Target/s | Đạt/s | p95 ms | Dropped | Lỗi % / checks % | Kết quả |','| --- | --- | ---: | ---: | ---: | ---: | --- | --- |']
    for r in c['steps']:lines.append(f'| {r["run"]} | {r["scenario"]} | {r["target"]} | {r["achieved"]:.2f} | {r["p95"]:.3f} | {r["dropped"]} | {100*r["errors"]:.4f} / {100*r["checks"]:.4f} | {r["status"]} '+('; '.join(r['reasons']))+' |')
    lines+=['',f'### {label}: warm-up giữ nguyên','',
      '| Lượt | Scenario | p95 ms | Dropped | Lỗi ngoài dự kiến |','| --- | --- | ---: | ---: | ---: |']
    for run in ('run-1','run-2'):
        for scenario in c['environment']['scenarios']:
            d=read(repo/'loadtest/results/f5'/c['name']/run/scenario/'warmup/summary.json');m=d['metrics']
            lines.append(f'| {run} | {scenario} | {m["http_req_duration{phase:load}"]["values"]["p(95)"]:.3f} | {m.get("dropped_iterations",{}).get("values",{}).get("count",0)} | {m["http_req_failed{phase:load}"]["values"]["rate"]:.5f} |')
    lines+=['',f'### {label}: đối soát DB','',
      '| Lượt | Hold / payment | Booking / confirmed / pending | Ghế trùng / đơn dở / sai giá | Kết quả |','| --- | --- | --- | --- | --- |']
    for b in c['bookProofs']:lines.append(f'| {b["run"]} | {b["held"]} / {b["paid"]} | {b["bookings"]} / {b["confirmed"]} / {b["pending"]} | {b["duplicateGroups"]} / {b["partialBookings"]} / {b["priceMismatches"]} | '+('PASS' if b['passed'] else 'FAIL')+' |')
    lines+=['',f'### {label}: đối soát tranh ghế tại tải 100','',
      '| Lượt | Scenario | Tạo / nhả booking | 409 đã phân loại | Ghế còn / ghế phân biệt |','| --- | --- | --- | ---: | --- |']
    for r in c['steps']:
        if r['target']==100 and 'verification' in r:
            v=r['verification'];lines.append(f'| {r["run"]} | {r["scenario"]} | {v["created"]} / {v["abandoned"]} | {v["conflicts"]} | {v["rows"]} / {v["distinct"]} |')
lines+=['','## Giới hạn và bàn giao','',
  'Máy Windows/Docker dùng chung; dịch vụ nền không bị dừng. Chênh lệch F4/F5 không được diễn giải thành mức tăng tốc production do một thay đổi duy nhất. Giữ raw của mọi bước quá tải, mẫu thiếu, probe bị hủy và số đo lịch sử. Công suất chỉ áp dụng các mức đã thử.','',
  'A2/A3 giữ nghiệm thu đã có; AT-02–AT-05 chạy hồi quy trong verify hiện tại. AT-01/AT-06 và xác nhận A1/A4 phải đối chiếu đúng JAR/source ở trên. B và INT vẫn theo dõi riêng.','',
  '[Số liệu đầy đủ]('+prefix+'-so-lieu.json), [công cụ và cách chạy lại](../../../../loadtest/f5/README.vi.md). Raw ở `loadtest/results/f5/`, build/source/gate/JFR/protocol ở `target/a4-f5/`, ngoài Git. Audit exit 0 chỉ xác nhận nhất quán; đọc cờ tổng và từng tiêu chí. Không commit/push/merge trong đợt này.']
(dest/(prefix+'-connection-va-nghiem-thu.md')).write_text('\n'.join(lines)+'\n',encoding='utf-8')
print(json.dumps({'technicalAcceptancePassed':technical,'report':str(dest/(prefix+'-connection-va-nghiem-thu.md'))},ensure_ascii=False))
