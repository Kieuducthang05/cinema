"""Audit F4 trace coverage and decompose the same requests, including race abandon."""
import bisect,csv,hashlib,json,sys,re
from collections import Counter,defaultdict
from datetime import datetime
from pathlib import Path
repo=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(repo/'loadtest'))
sys.dont_write_bytecode=True
from report import verdict
root=repo/'target/a4-f4';role=sys.argv[1]
read=lambda p:json.loads(p.read_text(encoding='utf-8-sig'))
stamp=lambda s:datetime.fromisoformat(s.replace('Z','+00:00')).timestamp()
def rows(p):
    with p.open(encoding='utf-8-sig',newline='') as f:yield from csv.DictReader(f)
def stats(xs):
    xs=sorted(xs)
    if not xs:return dict(count=0,p95=None,total=0)
    x=(len(xs)-1)*.95;i=int(x)
    return dict(count=len(xs),p95=xs[i]+(xs[min(i+1,len(xs)-1)]-xs[i])*(x-i),total=sum(xs),mean=sum(xs)/len(xs),maximum=xs[-1])
log=(root/f'diagnostic-{role}.log').read_text(encoding='utf-8-sig')
base=Path(re.search(r'^OUTPUT (.+)$',log,re.M)[1].strip())
meta=read(base/'environment.json');plan=read(root/'plan.json')
assert meta.get('finished') and meta['scenarios']==plan['diagnostic']['scenarios']
assert meta['duration']==60 and meta['repeats']==2 and meta['f2Agent'] and meta['jfrEnabled']
assert meta['minimumRate']==meta['maxRate']==100 and meta['hikariMax']==10
assert meta['inputSnapshotSha256']==plan['fixture']['sha256']
assert meta['jarSha256']==hashlib.sha256((root/f'{role}.jar').read_bytes()).hexdigest()
assert meta['f2AgentSha256']==hashlib.sha256((repo/'target/a4-f2-tools/f2-agent.jar').read_bytes()).hexdigest()
facts=[]
for run in ('run-1','run-2'):
    app=(base/run/'app.log').read_text(encoding='utf-8-sig')
    for name in ('ApplicationFilterChain','HikariPool','ProxyConnection','PgStatement','PgConnection'):
        assert re.search(r'\[Byte Buddy\] TRANSFORM [^\n]*'+name,app),name
    assert '[Byte Buddy] ERROR' not in app
    # Windows terminate may skip the Java shutdown hook. Do not invent its status.
    shutdown=re.findall(r'F2_AGENT_ERRORS=(\d+) OPEN_LOANS=(\d+)',app)
    assert all(errors=='0' and loans=='0' for errors,loans in shutdown)
    exported=root/f'export-{role}'/run
    requests=list(rows(exported/'requests.csv'));spans=list(rows(exported/'spans.csv'))
    own=defaultdict(list)
    for s in spans:
        assert s['operation']!='UNKNOWN'
        if s['kind'] in ('SQL','Commit','Rollback'):assert int(s['backendPid'])>0
        own[s['id']].append(s)
    assert len({r['id'] for r in requests})==len(requests)
    assert set(own)<={r['id'] for r in requests}
    for r in requests:
        begin=stamp(r['start']);end=stamp(r['end']);events=[]
        for kind,key in [('Acquire','acquireMs'),('SQL','sqlMs'),('Commit','commitMs'),('Rollback','rollbackMs')]:
            assert abs(sum(float(s['ms']) for s in own[r['id']] if s['kind']==kind)-float(r[key]))<.0001
        for s in own[r['id']]:
            if s['kind'] not in ('SQL','Commit','Rollback','Acquire'):continue
            a=max(begin,stamp(s['start']));b=min(end,stamp(s['end']))
            if b>a:events.extend([(a,1,s['kind']),(b,-1,s['kind'])])
        active=Counter();budget=Counter();previous=begin
        for when,delta,kind in sorted(events):
            selected=next((k for k in ('SQL','Commit','Rollback','Acquire') if active[k]),None)
            if selected:budget[selected]+=(when-previous)*1000
            active[kind]+=delta;previous=when
        r['components']=dict(budget)
        residual=float(r['ms'])-sum(budget.values());assert residual>=-.05
        r['components']['Residual']=max(0,residual)
        r['startEpoch']=begin;r['endEpoch']=end
        r['native']=Counter()
    threads=defaultdict(list)
    for r in requests:threads[r['thread']].append(r)
    indexes={}
    for thread,items in threads.items():items.sort(key=lambda r:r['startEpoch']);indexes[thread]=[r['startEpoch'] for r in items]
    stacks={r['id']:r['stack'] for r in rows(exported/'stacks.csv')}
    for e in rows(exported/'jfr-events.csv'):
        items=threads.get(e['thread'],[])
        if not items:continue
        start=stamp(e['start']);i=bisect.bisect_right(indexes[e['thread']],start)-1
        if i<0:continue
        r=items[i]
        if stamp(e['end'])>r['endEpoch']+.001:continue
        stack=stacks[e['stack']]
        if e['type']=='jdk.ThreadPark' and 'ConcurrentBag.borrow' in stack:r['native']['HikariPark']+=float(e['ms'])
        if e['type']=='jdk.SocketRead' and 'org.postgresql.' in stack:r['native']['PgSocketRead']+=float(e['ms'])
    assert read(base/run/'seed-timing.json')['pastShowtimes']==0
    for result in read(base/'results.json'):
        if result['run']!=run:continue
        dest=base/result['directory'].replace('\\','/');data=read(dest/'summary.json')
        grade=verdict(data)
        for k in ('status','p95','checks','errors','dropped','achieved'):assert grade[k]==result[k]
        window=read(dest/'window.json');begin=stamp(window['started']);end=stamp(window['finished'])
        selected=[r for r in requests if begin<=r['startEpoch'] and r['endEpoch']<=end]
        holds=[r for r in selected if r['endpoint']=='hold'];abandons=[r for r in selected if r['endpoint']=='abandon']
        assert len(holds)==data['metrics']['http_reqs{phase:load}']['values']['count'],('hold coverage',run,result['scenario'])
        created=data['metrics'].get('bookings_created',{}).get('values',{}).get('count',0)
        abandoned=data['metrics'].get('bookings_abandoned',{}).get('values',{}).get('count',0)
        assert sum(r['status']=='201' for r in holds)==created
        assert len(abandons)==(created if result['scenario']=='race' else 0)
        assert sum(r['status']=='204' for r in abandons)==abandoned
        proof=read(dest/'verification.json')
        assert proof['passed'] and proof['rows']==proof['distinct']==created-abandoned and proof['conflicts']==proof['classified']
        groups=defaultdict(list)
        for r in selected:groups[(r['endpoint'],r['status'])].append(r)
        summaries=[]
        for (endpoint,status),items in sorted(groups.items()):
            latency=stats(float(r['ms']) for r in items);tail=[r for r in items if float(r['ms'])>=latency['p95']]
            total=sum(float(r['ms']) for r in tail)
            summaries.append(dict(endpoint=endpoint,status=int(status),latency=latency,
                tailSharesPercent={k:100*sum(r['components'].get(k,0) for r in tail)/total for k in ('Acquire','SQL','Commit','Rollback','Residual')},
                tailNativePercent={k:100*sum(r['native'].get(k,0) for r in tail)/total for k in ('HikariPark','PgSocketRead')},
                tailRequests=len(tail),meanBorrow=sum(int(r['acquireCount']) for r in items)/len(items),
                sqlErrors=sum(int(r['sqlErrors']) for r in items)))
        ids={r['id'] for r in selected};picked=[s for s in spans if s['id'] in ids]
        sg=defaultdict(list)
        for s in picked:sg[(s['kind'],s['operation'],s['sqlState'])].append(float(s['ms']))
        waits=[w for w in rows(dest/'waits.csv') if begin<=stamp(w['clientBefore'])<=end]
        backend=defaultdict(list)
        for s in picked:
            if s['kind'] in ('SQL','Commit','Rollback'):backend[s['backendPid']].append((stamp(s['start']),stamp(s['end']),s))
        for items in backend.values():items.sort(key=lambda s:s[0])
        starts={pid:[s[0] for s in items] for pid,items in backend.items()};matches=Counter()
        for w in waits:
            items=backend.get(w['pid'],[])
            if not items:continue
            a=stamp(w['clientBefore']);b=stamp(w['clientAfter']);i=bisect.bisect_right(starts[w['pid']],(a+b)/2)-1
            if i>=0 and items[i][0]<=a<=b<=items[i][1]:
                s=items[i][2];matches[(s['kind'],s['operation'],w['state'],w['wait_type'],w['wait_event'])]+=1
        telemetry=read(dest/'telemetry.json')
        pending=max((r.get('hikaricp.connections.pending',{}).get('VALUE',0) for r in telemetry if r.get('hikaricp.connections.pending')),default=0)
        facts.append(dict(**result,groups=summaries,spans=[dict(kind=k[0],operation=k[1],sqlState=k[2],**stats(xs)) for k,xs in sorted(sg.items())],
            pendingPeak=pending,proof=proof,matchedWaits=[dict(kind=k[0],operation=k[1],state=k[2],waitType=k[3],waitEvent=k[4],samples=n) for k,n in matches.most_common()]))
assert len(facts)==4
output=dict(role=role,evidenceConsistent=True,acceptanceReplaced=False,environment=meta,steps=facts)
(root/f'diagnostic-{role}-analysis.json').write_text(json.dumps(output,ensure_ascii=False,indent=2))
print(json.dumps([dict(run=f['run'],scenario=f['scenario'],p95=f['p95'],pendingPeak=f['pendingPeak'],groups=f['groups']) for f in facts],indent=2))
