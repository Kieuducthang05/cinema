"""Audit matched A1/F3 full load and retain the fixed historical A1 guardrail."""
import csv,hashlib,json,re,sys
import xml.etree.ElementTree as ET
from pathlib import Path
repo,root=map(Path,sys.argv[1:3]);sys.path.insert(0,str(repo/'loadtest'))
from report import verdict
def read(p):return json.loads(p.read_text(encoding='utf-8-sig'))
def dest(base,r):return base/r['directory'].replace('\\','/')
def count_tests(folder,expected):
    values={k:0 for k in ('tests','failures','errors','skipped')}
    for p in folder.glob('TEST-*.xml'):
        a=ET.parse(p).getroot().attrib
        for k in values:values[k]+=int(a.get(k,0))
    assert values==dict(tests=expected,failures=0,errors=0,skipped=0),values
    return values
def passes(group,name):return sum(c['passes'] for c in group.get('checks',[]) if c['name']==name)+sum(passes(g,name) for g in group.get('groups',[]))
def iterations(data):return data['metrics']['iterations']['values']['count']
def sql(path,pattern):
    with path.open(encoding='utf-8-sig',newline='') as f:items=[r for r in csv.DictReader(f) if pattern in ' '.join(r['query'].lower().split())]
    calls=sum(int(r['calls']) for r in items);rows=sum(int(r['rows']) for r in items);time=sum(float(r['total_exec_time']) for r in items)
    return dict(calls=calls,rows=rows,rowsPerCall=rows/calls if calls else None,totalMs=time,meanMs=time/calls if calls else None)
def queries(folder):return {key:sql(folder/'statements.csv',pattern) for key,pattern in [('layout','from seat s1_0 where'),('occupancy','select s.seat_id as seatid'),('requestedSeats','select s.seat_id from booked_seat')]}
scenarios=['browse','contention','race','book'];endpoints={'browse':['showtimes','seatmap'],'contention':['hold'],'race':['hold'],'book':['hold','payment']}
plan=read(root/'plan.json');integrity=read(root/'integrity.json');a1build=read(root/'a1-build.json')
assert integrity['productionChangesOnlyExpected'] and not integrity['baseWorkloadChanged']
assert integrity['afterJarSha256']==plan['jarSha256']['after'] and integrity['a1JarSha256']==a1build['jarSha256']
assert a1build['verifyFresh'] and plan['testsFresh'] and plan['historicalThresholdsUnchanged']
assert hashlib.sha256((root/'input-snapshot.sql').read_bytes()).hexdigest()==plan['fixtureSha256']
tests=count_tests(root/'verify',154);a1tests=count_tests(root/'baseline-reference/verify',128)
versions={};proofs=[];warmups=[];capacities=[]
for role,base,measurement,commit,jar in [
    ('a1',root/'baseline-reference','A4-F3-full-a1','17e6b66ad0bda127113173d917faa91c47b98abc',a1build['jarSha256']),
    ('after',root,'A4-F3-full-after',plan['afterCommit'],plan['jarSha256']['after'])]:
    meta=read(base/'environment.json');results=read(base/'results.json')
    assert meta['finished'] and meta['measurement']==measurement and meta['commit']==commit and meta['jarSha256']==jar
    assert meta['inputSnapshotSha256']==plan['fixtureSha256'] and not meta['mandatoryCommonFirst'] and meta['mandatoryCommonAfter50']
    assert meta['scenarios']==scenarios and meta['maxRate']==800 and meta['minimumRate']==50 and meta['duration']==60 and meta['repeats']==2
    assert not meta['jfrEnabled'] and not (base/'resource-samples.csv').exists() and not list(base.rglob('waits.csv'))
    assert all(meta['durability'][k]=='on' for k in ('fsync','synchronous_commit','full_page_writes'))
    assert hashlib.sha256((base/'seed-snapshot.sql').read_bytes()).hexdigest()==meta['snapshotSha256']
    for run in ('run-1','run-2'):
        assert (base/run/'seed-counts.txt').read_text()==(root/'run-1/seed-counts.txt').read_text()
        assert read(base/run/'seed-timing.json')['pastShowtimes']==0
        for scenario in scenarios:
            subset=[r for r in results if r['run']==run and r['scenario']==scenario]
            assert len({r['target'] for r in subset})==len(subset)
            assert {50,100}<={r['target'] for r in subset}
            warm=read(base/run/scenario/'warmup/summary.json')
            assert warm['load']['rate']==50 and warm['load']['duration']=='60s'
            warmups.append(dict(role=role,run=run,scenario=scenario,**verdict(warm)))
            held=[r for r in subset if r['status']=='held'];best=max(held,key=lambda r:r['target'],default=None)
            capacities.append(dict(role=role,run=run,scenario=scenario,best=best))
            starts=[]
            for line in (base/'benchmark.log').read_text(encoding='utf-8-sig').splitlines():
                m=re.search(r'\S+Z START '+run+' '+scenario+r' (\S+) (\d+)$',line)
                if m:starts.append(m.group(1))
            assert starts[:3]==['warmup','50','100'],(role,run,scenario,starts)
        held=paid=0
        for p in (base/run/'book').iterdir():
            if p.is_dir() and (p.name=='warmup' or p.name.isdigit()):
                d=read(p/'summary.json');held+=passes(d['root_group'],'hold creates one Pending Booking');paid+=passes(d['root_group'],'payment confirms the held Booking')
        proof=read(base/run/'final-db-verification.json')
        assert proof['passed'] and held==paid==proof['held']==proof['paid']==proof['bookings']==proof['confirmed']==proof['seats']
        assert proof['pending']==proof['duplicateGroups']==proof['partialBookings']==proof['priceMismatches']==0
        proofs.append(dict(role=role,run=run,**proof))
    checked=[]
    for result in results:
        folder=dest(base,result);data=read(folder/'summary.json');grade=verdict(data)
        for k in ('status','achieved','p95','checks','errors','dropped'):assert result[k]==grade[k],(role,folder,k)
        fact=dict(**result,iterations=iterations(data),requests=data['metrics']['http_reqs{phase:load}']['values']['count'],
                  sql=queries(folder),endpoints={e:data['metrics']['http_req_duration{endpoint:'+e+'}']['values']['p(95)'] for e in endpoints[result['scenario']]},database=read(folder/'database.json'))
        if result['scenario'] in ('contention','race'):
            proof=read(folder/'verification.json')
            assert proof['passed'] and proof['rows']==proof['distinct']==proof['created']-proof['abandoned'] and proof['classified']==proof['conflicts']
            fact['verification']=proof
        checked.append(fact)
    versions[role]=dict(environment=meta,steps=checked)
for key in ('postgresImage','postgres','k6','cpu','logicalCpus','memoryBytes','platform','release','node','duration','minimumRate','maxRate','javaHeap','hikariMax','javaAffinity','k6Affinity','seedSha256','mandatoryCommonFirst','mandatoryCommonAfter50','durability'):
    assert versions['a1']['environment'][key]==versions['after']['environment'][key],key

# Historical A1 is immutable and remains an additional independent guardrail.
historic=root/'historical-reference';old=read(historic/'results.json')
for r in old:
    g=verdict(read(dest(historic,r)/'summary.json'))
    for k in ('status','achieved','p95','checks','errors','dropped'):assert r[k]==g[k]
assert len(old)==37
matched=versions['a1']['steps'];current=versions['after']['steps']
comparisons=[]
for r in current:
    if r['target']!=100:continue
    reference=next(b for b in matched if b['run']==r['run'] and b['scenario']==r['scenario'] and b['target']==100)
    if r['scenario'] in ('contention','race'):assert r['verification']['showtimeId']==reference['verification']['showtimeId']
    endpoint_stats={}
    for e,p95 in r['endpoints'].items():
        fresh_limit=max(b['endpoints'][e] for b in matched if b['scenario']==r['scenario'] and b['target']==100)*1.1
        old_limit=max(read(dest(historic,b)/'summary.json')['metrics']['http_req_duration{endpoint:'+e+'}']['values']['p(95)'] for b in old if b['scenario']==r['scenario'] and b['target']==100)*1.1
        endpoint_stats[e]=dict(p95=p95,baselineP95=reference['endpoints'][e],matchedLimit=fresh_limit,historicalLimit=old_limit,matchedPassed=p95<=fresh_limit,historicalPassed=p95<=old_limit)
    assert reference['sql']['layout']['calls']>0 and reference['iterations']>0
    reduction=100*(1-(r['sql']['layout']['calls']/r['iterations'])/(reference['sql']['layout']['calls']/reference['iterations']))
    c=dict(run=r['run'],scenario=r['scenario'],target=100,status=r['status'],p95=r['p95'],achieved=r['achieved'],checks=r['checks'],errors=r['errors'],dropped=r['dropped'],endpoints=endpoint_stats,layoutReductionPercent=reduction,
           sql=r['sql'],baselineSql=reference['sql'],iterations=r['iterations'],baselineIterations=reference['iterations'])
    if r['scenario']=='contention':
        assert r['sql']['requestedSeats']['rowsPerCall'] is not None and reference['sql']['occupancy']['rowsPerCall']>0
        c['conflictRowReductionPercent']=100*(1-r['sql']['requestedSeats']['rowsPerCall']/reference['sql']['occupancy']['rowsPerCall'])
    if r['scenario']=='browse':
        c['occupancyFreshReadVerified']=r['sql']['occupancy']['calls']>=r['iterations'];assert c['occupancyFreshReadVerified']
    comparisons.append(c)
assert len(comparisons)==8
matched_pass=all(e['matchedPassed'] for c in comparisons for e in c['endpoints'].values())
historical_pass=all(e['historicalPassed'] for c in comparisons for e in c['endpoints'].values())
load_pass=all(c['status']=='held' and c['checks']==1 and c['errors']==0 and c['dropped']==0 for c in comparisons)
layout_pass=all(c['layoutReductionPercent']>=90 for c in comparisons)
conflict_pass=all(c['conflictRowReductionPercent']>=80 for c in comparisons if c['scenario']=='contention')
summary=dict(executionComplete=True,evidenceConsistent=True,tests=tests,baselineTests=a1tests,commonComplete=True,
    matchedGuardrailPassed=matched_pass,historicalGuardrailPassed=historical_pass,commonLoadPassed=load_pass,
    layoutGoalPassed=layout_pass,conflictGoalPassed=conflict_pass,
    allPerformanceCriteriaPassed=bool(matched_pass and historical_pass and load_pass and layout_pass and conflict_pass),
    minimumLayoutReductionPercent=min(c['layoutReductionPercent'] for c in comparisons),
    minimumConflictRowReductionPercent=min(c['conflictRowReductionPercent'] for c in comparisons if c['scenario']=='contention'),
    steps=len(current),baselineSteps=len(matched),requests=sum(r['requests'] for r in current),baselineRequests=sum(r['requests'] for r in matched),
    totalDropped=sum(r['dropped'] for r in current),deadlocks=sum(r['database']['deadlocks'] for r in current),
    allChecks100=all(r['checks']==1 for r in current),allUnexpectedErrorsZero=all(r['errors']==0 for r in current),
    sqlChecks=sum(r['scenario'] in ('contention','race') for r in current),bookChecks=proofs,warmups=warmups,capacities=capacities)
(root/'analysis.json').write_text(json.dumps(dict(summary=summary,comparisons=comparisons,versions=versions),ensure_ascii=False,indent=2))
print(json.dumps({k:v for k,v in summary.items() if k not in ('bookChecks','warmups','capacities')},indent=2))
