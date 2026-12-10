"""Independent audit and per-request F2 decomposition; quality failures remain data."""
import bisect,csv,hashlib,json,math,re,sys
import xml.etree.ElementTree as ET
from collections import Counter,defaultdict
from datetime import datetime,timedelta
from pathlib import Path
repo,root=map(Path,sys.argv[1:3]);sys.path.insert(0,str(repo/'loadtest'))
from report import verdict
def read(p):return json.loads(p.read_text(encoding='utf-8-sig'))
def rows(p):
    with p.open(encoding='utf-8-sig',newline='',buffering=1024*1024) as f:
        f._CHUNK_SIZE=1024*1024
        return list(csv.DictReader(f))
def iter_rows(p):
    with p.open(encoding='utf-8-sig',newline='',buffering=1024*1024) as f:
        f._CHUNK_SIZE=1024*1024
        yield from csv.DictReader(f)
def stamp(s):return datetime.fromisoformat(s.replace('Z','+00:00')).timestamp()
def quantile(data,p=.95):
    data=sorted(data)
    if not data:return None
    x=(len(data)-1)*p;i=int(x);return data[i]+(data[min(i+1,len(data)-1)]-data[i])*(x-i)
def stats(data):
    data=list(data)
    return dict(count=len(data),mean=sum(data)/len(data) if data else None,p50=quantile(data,.5),p95=quantile(data),maximum=max(data,default=None),total=sum(data))
def statrows(items,key):return stats(float(r[key]) for r in items)
def passes(group,name):return sum(c['passes'] for c in group.get('checks',[]) if c['name']==name)+sum(passes(g,name) for g in group.get('groups',[]))
def classify(query):
    q=' '.join(query.lower().split())
    if q.startswith('commit'):return 'COMMIT'
    if q.startswith('rollback'):return 'ROLLBACK'
    for prefix,tag in [('insert into booked_seat','INSERT_SEAT'),('insert into booking','INSERT_BOOKING'),('delete from booking','DELETE_BOOKING'),('update booking','UPDATE_BOOKING'),('select s.seat_id from booked_seat','CONFLICT_READ')]:
        if q.startswith(prefix):return tag
    return 'OTHER'

plan=read(root/'plan.json')
fixture=read(root/'fixture-transformation.json')
integrity=read(root/'integrity.json')
assert integrity['productionChangesOnlyExpected'] and not integrity['baseWorkloadChanged'] and integrity['f3Performed']
assert not integrity['gateInherited'] and integrity['testsRerun']
tests=Counter()
for path in (root/'verify').glob('TEST-*.xml'):
    attrs=ET.parse(path).getroot().attrib
    for k in ('tests','failures','errors','skipped'):tests[k]+=int(attrs.get(k,0))
assert dict(tests)==dict(tests=154,failures=0,errors=0,skipped=0)
before_tests=Counter()
for path in (root/'before-verify').glob('TEST-*.xml'):
    attrs=ET.parse(path).getroot().attrib
    for key in ('tests','failures','errors','skipped'):before_tests[key]+=int(attrs.get(key,0))
assert dict(before_tests)==dict(tests=148,failures=0,errors=0,skipped=0)
assert hashlib.sha256((root/'input-f2-snapshot.sql').read_bytes()).hexdigest()==fixture['diagnosticSha256']
assert hashlib.sha256((root/'original-input.sql').read_bytes()).hexdigest()==fixture['originalSha256']
old=(root/'original-input.sql').read_text().splitlines();new=(root/'input-f2-snapshot.sql').read_text().splitlines()
assert len(old)==len(new);inside=False;changed=0
for a,b in zip(old,new):
    if a.startswith('COPY public.showtime ('):inside=True;assert a==b;continue
    if inside and a=='\\.':inside=False
    if inside:
        x=a.split('\t');y=b.split('\t');assert len(x)==len(y)==9
        for i in range(9):
            if i in (3,4):assert datetime.fromisoformat(y[i])-datetime.fromisoformat(x[i])==timedelta(hours=24)
            else:assert x[i]==y[i]
        changed+=1
    else:assert a==b
assert changed==fixture['changedRows']==4500

calibration=root/'calibration'; cs=rows(calibration/'export/spans.csv'); cw=rows(calibration/'waits-jdbc.csv')
assert max(float(r['ms']) for r in cs if r['kind']=='Acquire')>=150
assert any(r['kind']=='SQL' and r['sqlState']=='23505' and float(r['ms'])>=150 for r in cs)
assert any(r['kind']=='SQL' and r['operation']=='SELECT_OTHER' and float(r['ms'])>=100 for r in cs)
assert all(any(r['kind']==kind for r in cs) for kind in ('Commit','Rollback','Usage'))
assert any(r['wait_type']=='Lock' and r['wait_event']=='transactionid' and r['blockers'] not in ('','{}') for r in cw)
assert 'F2_AGENT_ERRORS=0 OPEN_LOANS=0' in (calibration/'calibration.log').read_text()
calibration_summary=dict(passed=True,acquireMaximumMs=max(float(r['ms']) for r in cs if r['kind']=='Acquire'),
    failedInsertMaximumMs=max(float(r['ms']) for r in cs if r['sqlState']=='23505'),
    transactionIdWaitSamples=sum(r['wait_event']=='transactionid' for r in cw))

facts=[];metas={};db_checks=[];requests_by_run={};spans_by_run={}
for mode in ('before','after'):
    base=root/mode;meta=read(base/'environment.json');metas[mode]=meta
    assert meta['finished'] and meta['measurement']=='A4-F3-focus-'+mode
    assert meta['minimumRate']==meta['maxRate']==100 and meta['duration']==60 and meta['repeats']==2
    assert meta['scenarios']==['contention','book'] and meta['waitSamplingMs']==50
    assert meta['inputSnapshotSha256']==fixture['diagnosticSha256']
    assert meta['jarSha256']==plan['jarSha256'][mode]
    assert meta['commit']==plan[mode+'Commit']
    assert meta['f2AgentSha256']==plan['agentSha256']
    assert meta['f2Agent'] and meta['jfrEnabled']
    results=read(base/'results.json');assert len(results)==4
    assert {(r['run'],r['scenario'],r['target']) for r in results}=={(run,scenario,100) for run in ('run-1','run-2') for scenario in meta['scenarios']}
    for run in ('run-1','run-2'):
        assert read(base/run/'seed-timing.json')['pastShowtimes']==0
        assert (base/run/'seed-counts.txt').read_text()==(root/'before/run-1/seed-counts.txt').read_text()
        proof=read(base/run/'final-db-verification.json');held=paid=0
        for label in ('warmup','100'):
            data=read(base/run/'book'/label/'summary.json')
            held+=passes(data['root_group'],'hold creates one Pending Booking');paid+=passes(data['root_group'],'payment confirms the held Booking')
        assert proof['passed'] and held==paid==proof['held']==proof['paid']==proof['bookings']==proof['confirmed']==proof['seats']
        assert proof['pending']==proof['duplicateGroups']==proof['partialBookings']==proof['priceMismatches']==0
        db_checks.append(dict(mode=mode,run=run,**proof))
        if mode in ('before','after'):
            app_log=(base/run/'app.log').read_text(encoding='utf-8-sig')
            for name in ('ApplicationFilterChain','HikariPool','ProxyConnection','PgStatement','PgConnection'):
                assert re.search(r'\[Byte Buddy\] TRANSFORM [^\n]*'+name,app_log),name
            assert '[Byte Buddy] ERROR' not in app_log
            exported=base/run/'jfr-export'
            req=rows(exported/'requests.csv');spans=rows(exported/'spans.csv');native=iter_rows(exported/'jfr-events.csv')
            stack_dictionary={r['id']:r['stack'] for r in rows(exported/'stacks.csv')}
            ids={r['id'] for r in req};assert len(ids)==len(req)
            groups=defaultdict(list)
            for s in spans:
                assert s['id'] in ids and s['operation']!='UNKNOWN'
                if s['kind'] in ('SQL','Commit','Rollback'):assert int(s['backendPid'])>0
                groups[s['id']].append(s)
            for r in req:
                own=groups[r['id']]
                assert all(s['endpoint']==r['endpoint'] for s in own)
                for kind,key in [('Acquire','acquireMs'),('SQL','sqlMs'),('Commit','commitMs'),('Rollback','rollbackMs')]:
                    assert abs(sum(float(s['ms']) for s in own if s['kind']==kind)-float(r[key]))<.00001
                assert int(r['sqlCount'])==sum(s['kind']=='SQL' for s in own)
                assert int(r['acquireCount'])==sum(s['kind']=='Acquire' for s in own)
                # Hikari may run SQL validation inside getConnection. Allocate its time
                # to SQL once, instead of double-counting the inclusive acquire span.
                keys={'Acquire':'acquireMs','SQL':'sqlMs','Commit':'commitMs','Rollback':'rollbackMs'}
                r['rawInclusiveComponents']={key:float(r[key]) for key in keys.values()}
                begin=stamp(r['start']);end=begin+float(r['ms'])/1000;events=[]
                for span in own:
                    if span['kind'] not in keys:continue
                    a=max(begin,stamp(span['start']));b=min(end,stamp(span['start'])+float(span['ms'])/1000)
                    if b>a:events.extend([(a,1,span['kind']),(b,-1,span['kind'])])
                active=Counter();budget=Counter();previous=begin
                for when,delta,kind in sorted(events):
                    chosen=next((k for k in ('SQL','Commit','Rollback','Acquire') if active[k]),None)
                    if chosen:budget[chosen]+=(when-previous)*1000
                    active[kind]+=delta;previous=when
                for kind,key in keys.items():r[key]=budget[kind]
                residual=float(r['ms'])-sum(budget.values());assert residual>=-.02
                r['inclusiveOverlapMs']=sum(r['rawInclusiveComponents'].values())-sum(budget.values())
                r['residualMs']=max(0,residual);r['startEpoch']=stamp(r['start']);r['endEpoch']=stamp(r['end'])
                failures=[s for s in own if s['kind']=='SQL' and s['sqlState']]
                r['path']=(failures[0]['operation']+' '+failures[0]['sqlState']) if failures else ('409 without SQL exception' if r['status']=='409' else 'successful')
                r['socketMs']=0.;r['hikariParkMs']=0.;r['loggingMs']=0.;r['cpuSamples']=Counter()
            # Attribute native events to the containing request on the same Java thread.
            threads=defaultdict(list)
            for r in req:threads[r['thread']].append(r)
            indexes={}
            for thread,items in threads.items():items.sort(key=lambda r:r['startEpoch']);indexes[thread]=[r['startEpoch'] for r in items]
            for e in native:
                items=threads.get(e['thread'],[])
                if not items:continue
                when=stamp(e['start']);i=bisect.bisect_right(indexes[e['thread']],when)-1
                if i<0:continue
                r=items[i]
                if when>r['endEpoch'] or stamp(e['end'])>r['endEpoch']+.001:continue
                stack=stack_dictionary[e['stack']];ms=float(e['ms']);kind=e['type']
                if kind=='jdk.SocketRead' and 'org.postgresql.' in stack:r['socketMs']+=ms
                if kind=='jdk.ThreadPark' and 'com.zaxxer.hikari.util.ConcurrentBag.borrow' in stack:r['hikariParkMs']+=ms
                if kind in ('jdk.FileWrite','jdk.JavaMonitorEnter') and ('logback' in stack or 'org.slf4j' in stack):r['loggingMs']+=ms
                if kind=='jdk.ExecutionSample':
                    frame=next((f for f in stack.split(';') if f.startswith(('org.hibernate.','org.postgresql.','ch.qos.logback.','org.springframework.','tools.jackson.','com.fasterxml.'))),'other')
                    r['cpuSamples'][frame]+=1
            requests_by_run[run]=req;spans_by_run[run]=spans

    for result in results:
        dest=base/result['directory'].replace('\\','/');data=read(dest/'summary.json');grade=verdict(data)
        for key in ('status','achieved','p95','errors','checks','dropped'):assert result[key]==grade[key]
        if result['scenario']=='contention':
            proof=read(dest/'verification.json')
            assert proof['passed'] and proof['rows']==proof['distinct']==proof['created']-proof['abandoned']
            assert proof['conflicts']==proof['classified']
        window=read(dest/'window.json'); waits=rows(dest/'waits.csv')
        begin,end=stamp(window['started']),stamp(window['finished'])
        waits=[r for r in waits if begin<=stamp(r['clientBefore'])<=end]
        assert waits and all(stamp(r['clientAfter'])>=stamp(r['clientBefore']) for r in waits)
        ticks={(r['clientBefore'],r['clientAfter']) for r in waits}
        rtts=[(stamp(b)-stamp(a))*1000 for a,b in sorted(ticks)]
        offsets=[(stamp(r['stamp'])-(stamp(r['clientAfter'])+stamp(r['clientBefore']))/2)*1000 for r in waits]
        active=[r for r in waits if r['state']=='active']
        combinations=Counter((r['state'],r['wait_type'],r['wait_event'],r['operation']) for r in waits)
        wait_summary=dict(connectionSnapshots=len(waits),ticks=len(ticks),activeSnapshots=len(active),
            queryRoundTripMs=stats(rtts),serverMinusClientMidpointMs=stats(offsets),
            activeWaits=[dict(waitType=k[0],waitEvent=k[1],count=v) for k,v in Counter((r['wait_type'],r['wait_event']) for r in active).most_common()],
            states=[dict(state=k[0],waitType=k[1],waitEvent=k[2],operation=k[3],count=v) for k,v in combinations.most_common()],
            blockedSnapshots=sum(r['blockers'] not in ('','{}') for r in waits))
        telemetry=read(dest/'telemetry.json');pool={}
        for metric in ('hikaricp.connections.active','hikaricp.connections.pending','hikaricp.connections.idle','hikaricp.connections.timeout','hikaricp.connections.acquire','hikaricp.connections.usage'):
            values=[r[metric] for r in telemetry if r.get(metric)]
            pool[metric]=dict(first=values[0] if values else None,last=values[-1] if values else None,
                             peakValue=max((v.get('VALUE',0) for v in values),default=None))
        fact=dict(mode=mode,**result,httpRequests=data['metrics']['http_reqs{phase:load}']['values']['count'],
                  endpoints={key:data['metrics']['http_req_duration{endpoint:'+key+'}']['values']['p(95)']
                             for key in (['hold'] if result['scenario']=='contention' else ['hold','payment'])},
                  window=window,waits=wait_summary,pool=pool,database=read(dest/'database.json'))
        fact['k6BusinessCounters']={key:data['metrics'].get(key,{}).get('values',{}).get('count',0) for key in ('bookings_created','seat_conflicts','pending_customer_conflicts','busy_conflicts','free_again_conflicts')}
        fact['cpuTelemetry']={key:stats(r[key]['VALUE']*100 for r in telemetry if r.get(key) and 'VALUE' in r[key]) for key in ('process.cpu.usage','system.cpu.usage')}
        fact['telemetrySamples']=len(telemetry)
        fact['telemetrySpacingMs']=stats((stamp(b['t'])-stamp(a['t']))*1000 for a,b in zip(telemetry,telemetry[1:]))
        if mode in ('before','after'):
            selected=[r for r in requests_by_run[result['run']] if r['startEpoch']>=begin and r['endEpoch']<=end]
            expected={'hold'} if result['scenario']=='contention' else {'hold','payment'}
            assert set(r['endpoint'] for r in selected)==expected
            assert len(selected)==fact['httpRequests'],('HTTP coverage',result['run'],result['scenario'],len(selected),fact['httpRequests'])
            groups=defaultdict(list)
            for r in selected:groups[(r['endpoint'],r['status'])].append(r)
            fact['requestGroups']=[]
            for (endpoint,status),items in groups.items():
                group=dict(endpoint=endpoint,status=int(status),requests=len(items))
                for field in ('ms','acquireMs','sqlMs','commitMs','rollbackMs','residualMs','socketMs','hikariParkMs','loggingMs'):group[field]=statrows(items,field)
                group['sqlErrors']=sum(int(r['sqlErrors']) for r in items)
                group['meanAcquireCount']=sum(int(r['acquireCount']) for r in items)/len(items)
                group['meanSqlCount']=sum(int(r['sqlCount']) for r in items)/len(items)
                threshold=quantile(float(r['ms']) for r in items)
                tail=[r for r in items if float(r['ms'])>=threshold]
                total=sum(float(r['ms']) for r in tail)
                group['tailAtOrAboveP95']=dict(requests=len(tail),meanMs=total/len(tail),
                    componentSharesPercent={key:100*sum(float(r[key]) for r in tail)/total for key in ('acquireMs','sqlMs','commitMs','rollbackMs','residualMs','socketMs','hikariParkMs','loggingMs')})
                fact['requestGroups'].append(group)
            paths=defaultdict(list)
            for r in selected:paths[(r['endpoint'],r['status'],r['path'])].append(r)
            fact['pathGroups']=[dict(endpoint=k[0],status=int(k[1]),path=k[2],requests=len(items),
                p95=quantile(float(r['ms']) for r in items),meanMs=sum(float(r['ms']) for r in items)/len(items),
                meanSqlMs=sum(float(r['sqlMs']) for r in items)/len(items),meanResidualMs=sum(float(r['residualMs']) for r in items)/len(items)) for k,items in paths.items()]
            picked={r['id'] for r in selected};spans=[s for s in spans_by_run[result['run']] if s['id'] in picked]
            sg=defaultdict(list)
            for s in spans:sg[(s['kind'],s['operation'],s['sqlState'])].append(s)
            fact['spanGroups']=[dict(kind=k[0],operation=k[1],sqlState=k[2],**statrows(items,'ms')) for k,items in sorted(sg.items())]
            server=defaultdict(lambda:dict(calls=0,rows=0,totalMs=0))
            for s in rows(dest/'statements.csv'):
                k=classify(s['query']);server[k]['calls']+=int(s['calls']);server[k]['rows']+=int(s['rows']);server[k]['totalMs']+=float(s['total_exec_time'])
            fact['serverStatements']=dict(server)
            slow=sorted(selected,key=lambda r:float(r['ms']),reverse=True)[:20]
            fact['slowestRequests']=[{k:v for k,v in r.items() if k not in ('startEpoch','endEpoch')} for r in slow]
            # Join PG states to spans by PID and conservative client/server clock interval.
            backend=defaultdict(list)
            for s in spans:
                if s['kind'] in ('SQL','Commit','Rollback'):
                    backend[s['backendPid']].append((stamp(s['start']),stamp(s['end']),s))
            for items in backend.values():items.sort(key=lambda x:x[0])
            backend_start={pid:[x[0] for x in items] for pid,items in backend.items()}
            matched=Counter()
            for w in waits:
                items=backend.get(w['pid'],[])
                if not items:continue
                before,after=stamp(w['clientBefore']),stamp(w['clientAfter']);mid=(before+after)/2
                i=bisect.bisect_right(backend_start[w['pid']],mid)-1
                if i>=0 and items[i][0]<=before and after<=items[i][1]:
                    s=items[i][2];matched[(s['kind'],s['operation'],s['sqlState'],w['state'],w['wait_type'],w['wait_event'],w['operation'])]+=1
            fact['definiteWaitSpanMatches']=[dict(kind=k[0],operation=k[1],sqlState=k[2],state=k[3],waitType=k[4],waitEvent=k[5],serverOperation=k[6],samples=v) for k,v in matched.most_common()]
        facts.append(fact)

for key in ('inputSnapshotSha256','seedSha256','postgresImage','postgres','duration','javaHeap','javaAffinity','k6Affinity','hikariMax','f2WrapperSha256'):
    assert metas['before'][key]==metas['after'][key],key
summary=dict(executionComplete=True,evidenceConsistent=True,calibration=calibration_summary,fixture=fixture,
             inheritedTestGate='Fresh F3 154 PASS; before 148 PASS and identical-agent calibration inherited from A4/F2',steps=len(facts),
             requests=sum(f['httpRequests'] for f in facts),dbChecks=db_checks,
             allChecks100=all(f['checks']==1 for f in facts),allUnexpectedErrorsZero=all(f['errors']==0 for f in facts),
             totalDropped=sum(f['dropped'] for f in facts),deadlocks=sum(f['database']['deadlocks'] for f in facts),
             acceptanceReplaced=False,scope=['contention','book'],environments=metas)
summary['freshCandidateTests']=dict(tests)
(root/'analysis.json').write_text(json.dumps(dict(summary=summary,steps=facts),ensure_ascii=False,indent=2))
print(json.dumps({k:v for k,v in summary.items() if k not in ('environments','dbChecks')},ensure_ascii=False,indent=2))

comparisons=[]
for run in ('run-1','run-2'):
    for scenario in ('contention','book'):
        versions={}
        for mode in ('before','after'):
            fact=next(f for f in facts if f['mode']==mode and f['run']==run and f['scenario']==scenario)
            path=root/mode/fact['directory'].replace('\\','/')
            it=read(path/'summary.json')['metrics']['iterations']['values']['count']
            spans=fact['spanGroups']
            versions[mode]=dict(httpP95=fact['p95'],dropped=fact['dropped'],iterations=it,
                acquireCallsPerWorkflow=sum(g['count'] for g in spans if g['kind']=='Acquire')/it,
                sqlCallsPerWorkflow=sum(g['count'] for g in spans if g['kind']=='SQL')/it,
                commitApiCallsPerWorkflow=sum(g['count'] for g in spans if g['kind']=='Commit')/it,
                rollbackCallsPerWorkflow=sum(g['count'] for g in spans if g['kind']=='Rollback')/it,
                serverCommitCallsPerWorkflow=fact['serverStatements'].get('COMMIT',{}).get('calls',0)/it,
                acquireTotalMsPerWorkflow=sum(g['total'] for g in spans if g['kind']=='Acquire')/it,
                usageTotalMsPerWorkflow=sum(g['total'] for g in spans if g['kind']=='Usage')/it,
                requests=fact['requestGroups'])
        comparisons.append(dict(run=run,scenario=scenario,**versions))
summary['measurement']='A4-F3-focus'
summary['calibrationInheritedFromF2']=True
summary['comparisons']=comparisons
(root/'analysis.json').write_text(json.dumps(dict(summary=summary,steps=facts),ensure_ascii=False,indent=2))
print('F3_COMPARISON '+json.dumps([{k:v for k,v in c.items() if k in ('run','scenario')}|{role:{k:v for k,v in c[role].items() if k!='requests'} for role in ('before','after')} for c in comparisons],indent=2))
