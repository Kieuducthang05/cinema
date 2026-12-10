"""Regrade raw F4 full load; evidence consistency is distinct from acceptance."""
import csv,hashlib,json,re,subprocess,sys,xml.etree.ElementTree as ET
from pathlib import Path
from datetime import datetime,timedelta
repo=Path(__file__).resolve().parents[2];root=repo/'target/a4-f4'
sys.path.insert(0,str(repo/'loadtest'))
sys.dont_write_bytecode=True
from report import verdict
read=lambda p:json.loads(p.read_text(encoding='utf-8-sig'))
sha=lambda p:hashlib.sha256(p.read_bytes()).hexdigest()
plan=read(root/'plan.json')
fixture=read(root/'full-fixture.json')
assert plan['historicalThresholdsUnchanged']
assert fixture['historicalThresholdsUnchanged'] and not fixture['workloadChanged']
assert sha(repo/'target/a4-f3/input-snapshot.sql')==fixture['sourceSha256']
workload_files=subprocess.check_output(['git','ls-tree','-r','--name-only',plan['baseCommit'],'--','loadtest/k6','loadtest/a1-baseline.mjs','loadtest/f2/F2Agent.java'],cwd=repo,text=True).splitlines()
assert workload_files
for file in workload_files:
    original_bytes=subprocess.check_output(['git','show',plan['baseCommit']+':'+file],cwd=repo)
    assert (repo/file).read_bytes().replace(b'\r\n',b'\n')==original_bytes.replace(b'\r\n',b'\n'),file
assert sha(root/'input-full-snapshot.sql')==fixture['sha256']
original=(repo/'target/a4-f3/input-snapshot.sql').read_text().splitlines();changed=(root/'input-full-snapshot.sql').read_text().splitlines()
assert len(original)==len(changed);inside=False;count=0
for a,b in zip(original,changed):
    if a.startswith('COPY public.showtime ('):inside=True;assert a==b;continue
    if inside and a=='\\.':inside=False
    if inside:
        x=a.split('\t');y=b.split('\t');assert len(x)==len(y)==9
        for i in range(9):
            if i in (3,4):assert datetime.fromisoformat(y[i])-datetime.fromisoformat(x[i])==timedelta(days=fixture['shiftDays'])
            else:assert x[i]==y[i]
        count+=1
    else:assert a==b
assert count==4500
def gates(role):
    totals={k:0 for k in ('tests','failures','errors','skipped')}
    files=list((root/f'{role}-gate').glob('TEST-*.xml'));assert files
    for p in files:
        a=ET.parse(p).getroot().attrib
        for k in totals:totals[k]+=int(a.get(k,0))
    assert totals['tests']>0 and totals['failures']==totals['errors']==totals['skipped']==0
    return totals
def passes(group,name):return sum(c['passes'] for c in group.get('checks',[]) if c['name']==name)+sum(passes(g,name) for g in group.get('groups',[]))
def sql(folder,pattern):
    with (folder/'statements.csv').open(encoding='utf-8-sig',newline='') as f:items=[r for r in csv.DictReader(f) if pattern in ' '.join(r['query'].lower().split())]
    calls=sum(int(r['calls']) for r in items);rows=sum(int(r['rows']) for r in items)
    return dict(calls=calls,rows=rows,rowsPerCall=rows/calls if calls else None,totalMs=sum(float(r['total_exec_time']) for r in items))
endpoints={'browse':['showtimes','seatmap'],'contention':['hold'],'race':['hold'],'book':['hold','payment']}
versions={};proofs=[]
pool_timeouts=[]
for role in ('a1','after'):
    phase_names=[f'full-{role}']
    if role=='after' and (root/'continuation.json').exists():phase_names.append('full-after-r2')
    parts=[];results=[];run_bases={};run_logs={}
    for phase in phase_names:
        log=(root/f'{phase}.log').read_text(encoding='utf-8-sig')
        base=Path(re.search(r'^OUTPUT (.+)$',log,re.M)[1].strip());meta=read(base/'environment.json')
        if not meta.get('finished'):
            continuation=read(root/'continuation.json')
            assert role=='after' and phase=='full-after' and str(base)==continuation['originalOutput']
            assert 'Book post-run database invariant failed:' in log and not read(base/'run-1/final-db-verification.json')['passed']
            assert continuation['jarSha256']==meta['jarSha256'] and continuation['fixtureSha256']==fixture['sha256']
        assert meta['measurement']=='A4-F4-'+phase and meta['f4Role']==role
        assert meta['applicationUncommitted']==(role=='after')
        assert meta['jarSha256']==sha(root/f'{role}.jar')
        assert meta['inputSnapshotSha256']==fixture['sha256']
        assert meta['scenarios']==plan['full']['scenarios'] and meta['duration']==60 and meta['repeats']==2
        assert meta['minimumRate']==50 and meta['maxRate']==800 and meta['mandatoryCommonAfter50']
        assert not meta['jfrEnabled'] and not list(base.rglob('waits.csv')) and not (base/'resource-samples.csv').exists()
        assert meta['hikariMax']==10 and all(meta['durability'][k]=='on' for k in ('fsync','synchronous_commit','full_page_writes'))
        assert sha(base/'seed-snapshot.sql')==meta['snapshotSha256']
        part_results=read(base/'results.json')
        for run in {r['run'] for r in part_results}:
            assert run not in run_bases,'Never replace a failed run with a new run'
            run_bases[run]=base;run_logs[run]=log
        results.extend(dict(**r,rawOutput=str(base)) for r in part_results)
        parts.append(dict(phase=phase,environment=meta,output=str(base)))
    assert set(run_bases)=={'run-1','run-2'}
    if len(parts)>1:assert parts[1]['environment'].get('f4RunOnly')==2 and parts[1]['environment']['finished']
    meta=parts[0]['environment'];facts=[]
    for run in ('run-1','run-2'):
        base=run_bases[run];log=run_logs[run]
        app_log=(base/run/'app.log').read_text(encoding='utf-8-sig')
        timeouts=[tuple(map(int,m)) for m in re.findall(r'request timed out after (\d+)ms \(total=(\d+), active=(\d+), idle=(\d+), waiting=(\d+)\)',app_log)]
        if timeouts:pool_timeouts.append(dict(role=role,run=run,matchingLogEntries=len(timeouts),maximumWaitMs=max(t[0] for t in timeouts),maximumWaiting=max(t[4] for t in timeouts),source=str(base/run/'app.log')))
        assert read(base/run/'seed-timing.json')['pastShowtimes']==0
        assert (base/run/'seed-counts.txt').read_text()==(run_bases['run-1']/'run-1/seed-counts.txt').read_text()
        for scenario in endpoints:
            starts=re.findall(r'\S+Z START '+run+' '+scenario+r' (\S+) \d+',log)
            assert starts[:3]==['warmup','50','100']
            subset=[r for r in results if r['run']==run and r['scenario']==scenario]
            assert {50,100}<={r['target'] for r in subset}
            assert len({r['target'] for r in subset})==len(subset)
            warm=read(base/run/scenario/'warmup/summary.json')
            assert warm['load']['rate']==50 and warm['load']['duration']=='60s'
        proof=read(base/run/'final-db-verification.json');held=paid=0
        for folder in (base/run/'book').iterdir():
            if folder.name=='warmup' or folder.name.isdigit():
                d=read(folder/'summary.json');held+=passes(d['root_group'],'hold creates one Pending Booking');paid+=passes(d['root_group'],'payment confirms the held Booking')
        assert held==proof['held'] and paid==proof['paid']
        expected=held>0 and held==paid==proof['bookings']==proof['confirmed']==proof['seats'] and proof['pending']==proof['duplicateGroups']==proof['partialBookings']==proof['priceMismatches']==0
        assert proof['passed']==expected,'Audit the failure, never assert it away'
        atomic=proof['duplicateGroups']==proof['partialBookings']==proof['priceMismatches']==0 and proof['seats']==proof['bookings'] and proof['confirmed']+proof['pending']==proof['bookings']
        proofs.append(dict(role=role,run=run,atomicityPassed=atomic,**proof))
    for r in results:
        base=Path(r['rawOutput'])
        folder=base/r['directory'].replace('\\','/');d=read(folder/'summary.json');grade=verdict(d)
        assert r['target']==d['load']['rate']
        for k in ('status','p95','achieved','checks','errors','dropped'):assert r[k]==grade[k]
        assert d['load']['duration']=='60s'
        fact=dict(**r,endpoints={e:d['metrics']['http_req_duration{endpoint:'+e+'}']['values']['p(95)'] for e in endpoints[r['scenario']]},
            iterations=d['metrics']['iterations']['values']['count'],requests=d['metrics']['http_reqs{phase:load}']['values']['count'],
            sql={k:sql(folder,p) for k,p in [('layout','from seat s1_0 where'),('occupancy','select s.seat_id as seatid'),('requestedSeats','select s.seat_id from booked_seat')]},database=read(folder/'database.json'))
        if r['scenario'] in ('race','contention'):
            p=read(folder/'verification.json');assert p['passed'] and p['rows']==p['distinct']==p['created']-p['abandoned'] and p['conflicts']==p['classified']
            fact['verification']=p
        facts.append(fact)
    versions[role]=dict(environment=meta,phases=parts,steps=facts,tests=gates(role),runOutputs={run:str(base) for run,base in run_bases.items()})
build=read(root/'a1-build.json')
assert build['verifyFresh'] and build['commit']==plan['baselineCommit'] and build['jarSha256']==sha(root/'a1.jar')
assert versions['a1']['tests']['tests']==128 and versions['after']['tests']['tests']>=154
for run in ('run-1','run-2'):
    assert (Path(versions['a1']['runOutputs'][run])/run/'seed-counts.txt').read_text()==(Path(versions['after']['runOutputs'][run])/run/'seed-counts.txt').read_text()
candidate=read(root/'after-build.json')
assert candidate['verifyFresh'] and candidate['uncommitted'] and candidate['jarSha256']==sha(root/'after.jar')
for file,hash_value in candidate['sources'].items():assert sha(repo/file)==hash_value
for key in ('postgresImage','postgres','k6','cpu','logicalCpus','memoryBytes','platform','release','node','duration','minimumRate','maxRate','javaHeap','hikariMax','javaAffinity','k6Affinity','seedSha256','durability','inputSnapshotSha256','backgroundContainers'):
    # Dedicated phase container names differ; other background containers are compared separately below.
    if key=='backgroundContainers':continue
    assert versions['a1']['environment'][key]==versions['after']['environment'][key],key
def background(meta):return sorted(s for s in meta['backgroundContainers'].splitlines() if not s.startswith('cinema-a4-f4-'))
assert background(versions['a1']['environment'])==background(versions['after']['environment'])
for version in versions.values():
    for part in version['phases']:
        for key in ('postgresImage','postgres','k6','cpu','logicalCpus','memoryBytes','platform','release','node','duration','minimumRate','maxRate','javaHeap','hikariMax','javaAffinity','k6Affinity','seedSha256','durability','inputSnapshotSha256','jarSha256'):
            assert part['environment'][key]==version['environment'][key],key
        assert background(part['environment'])==background(version['environment'])
for f,h in versions['after']['environment']['f4ProductionSourceSha256'].items():assert sha(repo/f)==h
historic=repo/'target/a4-f3/full-evidence/historical-reference'
if not historic.exists():historic=repo/'target/a4-f3/evidence/full/historical-reference'
old=read(historic/'results.json');assert len(old)==37
for r in old:
    g=verdict(read(historic/r['directory'].replace('\\','/')/'summary.json'))
    for k in ('status','p95','checks','errors','dropped'):assert r[k]==g[k]
comparisons=[]
for r in versions['after']['steps']:
    if r['target']!=100:continue
    baseline=[b for b in versions['a1']['steps'] if b['scenario']==r['scenario'] and b['target']==100]
    same=next(b for b in baseline if b['run']==r['run'])
    if r['scenario'] in ('race','contention'):assert same['verification']['showtimeId']==r['verification']['showtimeId']
    es={}
    for e,p95 in r['endpoints'].items():
        historical=max(read(historic/b['directory'].replace('\\','/')/'summary.json')['metrics']['http_req_duration{endpoint:'+e+'}']['values']['p(95)'] for b in old if b['scenario']==r['scenario'] and b['target']==100)*1.1
        matched=max(b['endpoints'][e] for b in baseline)*1.1
        es[e]=dict(p95=p95,historicalLimit=historical,matchedLimit=matched,historicalPassed=p95<=historical,matchedPassed=p95<=matched)
    layout=100*(1-(r['sql']['layout']['calls']/r['iterations'])/(same['sql']['layout']['calls']/same['iterations']))
    c=dict(run=r['run'],scenario=r['scenario'],p95=r['p95'],status=r['status'],checks=r['checks'],errors=r['errors'],dropped=r['dropped'],endpoints=es,layoutReductionPercent=layout)
    if r['scenario']=='contention':
        a=r['sql']['requestedSeats']['rowsPerCall'];b=same['sql']['occupancy']['rowsPerCall'];assert a is not None and b>0
        c['conflictRowReductionPercent']=100*(1-a/b)
    if r['scenario']=='browse':assert r['sql']['occupancy']['calls']>=r['iterations']
    comparisons.append(c)
assert len(comparisons)==8
flags=dict(commonLoadPassed=all(c['status']=='held' and c['checks']==1 and c['errors']==c['dropped']==0 for c in comparisons),
    historicalGuardrailPassed=all(e['historicalPassed'] for c in comparisons for e in c['endpoints'].values()),
    matchedGuardrailPassed=all(e['matchedPassed'] for c in comparisons for e in c['endpoints'].values()),
    layoutGoalPassed=all(c['layoutReductionPercent']>=90 for c in comparisons),
    conflictGoalPassed=all(c['conflictRowReductionPercent']>=80 for c in comparisons if c['scenario']=='contention'),
    bookWorkflowPassed=all(p['passed'] for p in proofs if p['role']=='after'),
    databaseAtomicityPassed=all(p['atomicityPassed'] for p in proofs if p['role']=='after'))
capacities=[]
for role,version in versions.items():
    for run in ('run-1','run-2'):
        for scenario in endpoints:
            best=max((r for r in version['steps'] if r['run']==run and r['scenario']==scenario and r['status']=='held'),key=lambda r:r['target'],default=None)
            capacities.append(dict(role=role,run=run,scenario=scenario,best=best))
summary=dict(evidenceConsistent=True,allPerformanceCriteriaPassed=all(flags.values()),**flags,
    continuationUsed=(root/'continuation.json').exists(),
    continuousCandidatePhaseCompleted=bool(versions['after']['environment'].get('finished')),
    baselineCommonLoadPassed=all(r['status']=='held' and r['checks']==1 and r['errors']==r['dropped']==0 for r in versions['a1']['steps'] if r['target']==100),
    tests=versions['after']['tests'],baselineTests=versions['a1']['tests'],steps=len(versions['after']['steps']),
    requests=sum(r['requests'] for r in versions['after']['steps']),bookChecks=proofs,capacities=capacities)
summary.update(totalDropped=sum(r['dropped'] for r in versions['after']['steps']),
    hikariTimeoutLogEvidence=pool_timeouts,
    deadlocks=sum(r['database']['deadlocks'] for r in versions['after']['steps']),
    allChecks100=all(r['checks']==1 for r in versions['after']['steps']),
    allUnexpectedErrorsZero=all(r['errors']==0 for r in versions['after']['steps']))
(root/'full-analysis.json').write_text(json.dumps(dict(summary=summary,comparisons=comparisons,versions=versions),ensure_ascii=False,indent=2))
print(json.dumps(dict(summary=summary,comparisons=comparisons),indent=2))
