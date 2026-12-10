"""Recompute F5 acceptance from raw summaries; exit 0 means consistent evidence only."""
import argparse,csv,hashlib,json,re,sys,xml.etree.ElementTree as ET
from collections import Counter
from datetime import datetime,timedelta
from pathlib import Path
sys.dont_write_bytecode=True
REPO=Path(__file__).resolve().parents[2];ROOT=REPO/'target/a4-f5'
sys.path.insert(0,str(REPO/'loadtest'))
from report import verdict
read=lambda p:json.loads(p.read_text(encoding='utf-8-sig'))
sha=lambda p:hashlib.sha256(p.read_bytes()).hexdigest()
ENDPOINTS={'browse':['showtimes','seatmap'],'contention':['hold'],'race':['hold'],'book':['hold','payment']}
def passes(g,n):return sum(c['passes'] for c in g.get('checks',[]) if c['name']==n)+sum(passes(c,n) for c in g.get('groups',[]))
def sql(folder,pattern):
    with (folder/'statements.csv').open(encoding='utf-8-sig',newline='') as f:rows=[r for r in csv.DictReader(f) if pattern in ' '.join(r['query'].lower().split())]
    calls=sum(int(r['calls']) for r in rows);n=sum(int(r['rows']) for r in rows)
    return dict(calls=calls,rows=n,rowsPerCall=n/calls if calls else None,totalMs=sum(float(r['total_exec_time']) for r in rows))
def collectors(folder):
    rows=[json.loads(line) for line in (folder/'telemetry.jsonl').read_text().splitlines() if line.strip()]
    with (folder/'waits.csv').open(newline='') as f:waits=list(csv.DictReader(f))
    stamps=sorted(set(r['clientBefore'] for r in waits));gaps=[(datetime.fromisoformat(b)-datetime.fromisoformat(a)).total_seconds() for a,b in zip(stamps,stamps[1:])]
    return dict(httpSamples=len(rows),httpMaxGapMs=max((r['gapMs'] for r in rows),default=0),
      httpMissingSamples=sum(any(m.get('missing',False) for m in r['metrics'].values()) for r in rows),
      pgSamples=len(stamps),pgMaxGapSeconds=max(gaps,default=0),
      pgWaits=dict(Counter(r['wait_type']+':'+r['wait_event'] for r in waits if r['state']=='active')),
      pgOperations=dict(Counter(r['operation']+':'+r['wait_event'] for r in waits if r['state']=='active')),
      minimumFreeMemory=min((r['freeMemory'] for r in rows),default=None))
def phase(name):
    base=REPO/'loadtest/results/f5'/name;meta=read(base/'environment.json');source=read(ROOT/(name+'-source.json'))
    assert source['jarSha256']==meta['jarSha256']==sha(ROOT/(meta['f5Role']+'.jar'))
    assert meta['inputSnapshotSha256']==source['fixtureSha256']==PLAN['fixture']['sha256']
    assert sha(ROOT/(name+'-runner.mjs'))==source['runnerSha256']
    if meta['f5Mode']=='full':assert meta['f5ProtocolSha256']==sha(ROOT/'protocol-before-full.json')
    assert meta['hikariMax']==10 and all(meta['durability'][k]=='on' for k in ('fsync','synchronous_commit','full_page_writes'))
    assert sha(base/'seed-snapshot.sql')==meta['snapshotSha256']
    facts=[];proofs=[]
    results=read(base/'results.json')
    for r in results:
        folder=base/r['directory'].replace('\\','/');d=read(folder/'summary.json');g=verdict(d)
        for k in ('status','p95','achieved','checks','errors','dropped'):assert r[k]==g[k],(name,folder,k)
        assert d['load']['duration']=='60s'
        if meta['f5Mode']=='full':assert read(folder/'drain.json')['passed']
        f=dict(**r,endpoints={e:d['metrics']['http_req_duration{endpoint:'+e+'}']['values']['p(95)'] for e in ENDPOINTS[r['scenario']]},
          iterations=d['metrics']['iterations']['values']['count'],requests=d['metrics']['http_reqs{phase:load}']['values']['count'],
          sql={k:sql(folder,p) for k,p in [('layout','from seat s1_0 where'),('occupancy','select s.seat_id as seatid'),('requestedSeats','select s.seat_id from booked_seat')]},
          database=read(folder/'database.json'),collectors=collectors(folder))
        if r['scenario'] in ('race','contention'):
            proof=read(folder/'verification.json')
            assert proof['passed'] and proof['rows']==proof['distinct']==proof['created']-proof['abandoned']
            assert proof['conflicts']==proof['classified'];f['verification']=proof
        facts.append(f)
    for run in ('run-1','run-2'):
        if not (base/run).exists():continue
        assert read(base/run/'seed-timing.json')['pastShowtimes']==0
        for scenario in meta['scenarios']:
            if not (base/run/scenario/'100/summary.json').exists():continue
            warm=read(base/run/scenario/'warmup/summary.json');assert warm['load']=={'rate':50,'duration':'60s'}
            if meta['f5Mode']=='full':assert read(base/run/scenario/'warmup/drain.json')['passed']
            subset=[r for r in facts if r['run']==run and r['scenario']==scenario]
            assert {50,100}<={r['target'] for r in subset}
        proofFile=base/run/'final-db-verification.json'
        if proofFile.exists():
            p=read(proofFile);held=paid=0
            for folder in (base/run/'book').iterdir():
                if folder.name=='warmup' or folder.name.isdigit():
                    d=read(folder/'summary.json');held+=passes(d['root_group'],'hold creates one Pending Booking');paid+=passes(d['root_group'],'payment confirms the held Booking')
            assert held==p['held'] and paid==p['paid']
            passed=held>0 and held==paid==p['bookings']==p['confirmed']==p['seats'] and p['pending']==p['duplicateGroups']==p['partialBookings']==p['priceMismatches']==0
            assert passed==p['passed']
            proofs.append(dict(run=run,**p))
    return dict(name=name,environment=meta,steps=facts,bookProofs=proofs,completed=bool(meta.get('finished') and meta.get('completed')))
def fixture():
    assert sha(ROOT/'input-snapshot.sql')==PLAN['fixture']['sha256']
    original=(REPO/'target/a4-f3/input-snapshot.sql').read_text().splitlines();changed=(ROOT/'input-snapshot.sql').read_text().splitlines()
    assert len(original)==len(changed);inside=False;count=0
    for a,b in zip(original,changed):
        if a.startswith('COPY public.showtime ('):inside=True;assert a==b;continue
        if inside and a=='\\.':inside=False
        if inside:
            x=a.split('\t');y=b.split('\t')
            for i in range(9):
                if i in (3,4):assert datetime.fromisoformat(y[i])-datetime.fromisoformat(x[i])==timedelta(days=PLAN['fixture']['shiftDays'])
                else:assert x[i]==y[i]
            count+=1
        else:assert a==b
    assert count==4500
def gates(role):
    directory=ROOT/(role+'-gate') if role in ('before','after') else REPO/'target/a4-f4'/('a1-gate' if role=='a1' else 'after-gate')
    totals={k:0 for k in ('tests','failures','errors','skipped')}
    files=list(directory.glob('TEST-*.xml'));assert files
    for file in files:
        for k in totals:totals[k]+=int(ET.parse(file).getroot().get(k,'0'))
    assert totals['tests']>0 and totals['failures']==totals['errors']==totals['skipped']==0
    return totals
def complete_common(p):
    common=[r for r in p['steps'] if r['target']==100]
    return len(common)==8 and {(r['run'],r['scenario']) for r in common}=={(run,s) for run in ('run-1','run-2') for s in ENDPOINTS}
def common_passed(p):
    return complete_common(p) and all(r['status']=='held' and r['checks']==1 and r['errors']==r['dropped']==0 for r in p['steps'] if r['target']==100)
PLAN=read(ROOT/'plan.json')
if __name__=='__main__':
    args=argparse.ArgumentParser();args.add_argument('--phase',required=True);args.add_argument('--baseline');a=args.parse_args()
    fixture();candidate=phase(a.phase);analysis=dict(evidenceConsistent=True,candidate=candidate,tests=gates(candidate['environment']['f5Role']))
    if a.baseline:
        baseline=phase(a.baseline);analysis['baseline']=baseline;analysis['baselineTests']=gates(baseline['environment']['f5Role'])
        for key in ('cpu','logicalCpus','memoryBytes','platform','release','node','k6','postgresImage','javaHeap','hikariMax','javaAffinity','k6Affinity','durability','inputSnapshotSha256'):
            assert candidate['environment'][key]==baseline['environment'][key],key
        historic=REPO/'target/a4-f3/full-evidence/historical-reference'
        if not historic.exists():historic=REPO/'target/a4-f3/evidence/full/historical-reference'
        old=read(historic/'results.json');comparisons=[]
        for r in candidate['steps']:
            if r['target']!=100:continue
            b=[x for x in baseline['steps'] if x['target']==100 and x['scenario']==r['scenario']]
            same=next(x for x in b if x['run']==r['run']);endpoints={}
            for endpoint,p95 in r['endpoints'].items():
                limit=max(read(historic/x['directory'].replace('\\','/')/'summary.json')['metrics']['http_req_duration{endpoint:'+endpoint+'}']['values']['p(95)'] for x in old if x['scenario']==r['scenario'] and x['target']==100)*1.1
                matched=max(x['endpoints'][endpoint] for x in b)*1.1
                endpoints[endpoint]=dict(p95=p95,historicalLimit=limit,matchedLimit=matched,historicalPassed=p95<=limit,matchedPassed=p95<=matched)
            layout=100*(1-(r['sql']['layout']['calls']/r['iterations'])/(same['sql']['layout']['calls']/same['iterations']))
            c=dict(run=r['run'],scenario=r['scenario'],endpoints=endpoints,layoutReductionPercent=layout)
            if r['scenario']=='contention':c['conflictRowReductionPercent']=100*(1-r['sql']['requestedSeats']['rowsPerCall']/same['sql']['occupancy']['rowsPerCall'])
            if r['scenario']=='browse':assert r['sql']['occupancy']['calls']>=r['iterations']
            comparisons.append(c)
        full=candidate['environment']['f5Mode']==baseline['environment']['f5Mode']=='full'
        flags=dict(fullUnprofiled=full and not candidate['environment']['jfrEnabled'] and not baseline['environment']['jfrEnabled'],
          bothPhasesCompleted=candidate['completed'] and baseline['completed'],bothRunsComplete=complete_common(candidate) and complete_common(baseline),
          baselineCommonLoadPassed=common_passed(baseline),commonLoadPassed=common_passed(candidate),
          historicalGuardrailPassed=bool(comparisons) and all(e['historicalPassed'] for c in comparisons for e in c['endpoints'].values()),
          matchedGuardrailPassed=bool(comparisons) and all(e['matchedPassed'] for c in comparisons for e in c['endpoints'].values()),
          layoutGoalPassed=len(comparisons)==8 and all(c['layoutReductionPercent']>=90 for c in comparisons),
          conflictGoalPassed=len([c for c in comparisons if c['scenario']=='contention'])==2 and all(c['conflictRowReductionPercent']>=80 for c in comparisons if c['scenario']=='contention'),
          bookWorkflowPassed=len(candidate['bookProofs'])==2 and all(p['passed'] for p in candidate['bookProofs']),
          databaseAtomicityPassed=len(candidate['bookProofs'])==2 and all(p['duplicateGroups']==p['partialBookings']==p['priceMismatches']==0 for p in candidate['bookProofs']))
        flags['independentCollectorCoverage']=all(r['collectors']['pgSamples']>=45 and r['collectors']['pgMaxGapSeconds']<=5 for p in (candidate,baseline) for r in p['steps'] if r['target']==100)
        analysis.update(comparisons=comparisons,acceptance=flags,allPerformanceCriteriaPassed=all(flags.values()))
    dest=ROOT/(a.phase+'-analysis.json');dest.write_text(json.dumps(analysis,ensure_ascii=False,indent=2),encoding='utf-8')
    print(json.dumps({k:v for k,v in analysis.items() if k not in ('candidate','baseline')},ensure_ascii=False,indent=2))
