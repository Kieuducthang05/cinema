"""Partition same-request spans without double counting; correlate client observations by request ID."""
import csv,json,sys,statistics,bisect
from pathlib import Path
from datetime import datetime
from collections import Counter,defaultdict
sys.dont_write_bytecode=True
repo=Path(__file__).resolve().parents[2];root=repo/'target/a4-f5';name=sys.argv[1]
base=repo/'loadtest/results/f5'/name
read=lambda p:json.loads(p.read_text(encoding='utf-8-sig'))
def rows(p):
    with p.open(newline='',encoding='utf-8-sig') as f:return list(csv.DictReader(f))
def timestamp(s):return datetime.fromisoformat(s).timestamp()
def percentile(values,p):
    v=sorted(values);pos=(len(v)-1)*p;i=int(pos);return v[i]+(v[min(i+1,len(v)-1)]-v[i])*(pos-i)
def partition(request,spans):
    start,end=timestamp(request['start']),timestamp(request['end']);pieces=[]
    for s in spans:
        if s['kind'] not in ('Acquire','SQL','Commit','Rollback'):continue
        a=max(start,timestamp(s['start']));b=min(end,timestamp(s['end']))
        if b>a:pieces.append((a,b,s['kind']))
    boundaries=sorted({start,end}|{x for a,b,k in pieces for x in (a,b)})
    totals=defaultdict(float)
    for a,b in zip(boundaries,boundaries[1:]):
        active={k for x,y,k in pieces if x<=a and y>=b}
        chosen=next((k for k in ('Acquire','SQL','Commit','Rollback') if k in active),'Other')
        totals[chosen]+=(b-a)*1000
    assert abs(sum(totals.values())-float(request['ms']))<1
    return totals
meta=read(base/'environment.json');assert meta['finished'] and meta['f5Mode']=='focus'
output=[];client=[];request_index={}
for run in ('run-1','run-2'):
    export=root/('export-'+name)/run;requests=rows(export/'requests.csv');spans=defaultdict(list)
    for s in rows(export/'spans.csv'):spans[s['id']].append(s)
    for request in requests:request_index[(run,request['id'])]=request
    for scenario in meta['scenarios']:
        for rate in ('50','100'):
            folder=base/run/scenario/rate;window=read(folder/'window.json');start=timestamp(window['started']);end=timestamp(window['finished'])
            pg=rows(folder/'waits.csv');pg_by_pid=defaultdict(list);offsets=[]
            for sample in pg:
                midpoint=(timestamp(sample['clientBefore'])+timestamp(sample['clientAfter']))/2
                pg_by_pid[sample['pid']].append((midpoint,sample))
                offsets.append(timestamp(sample['stamp'])-midpoint)
            for samples in pg_by_pid.values():samples.sort(key=lambda item:item[0])
            group=[r for r in requests if start<=timestamp(r['start'])<=end and r['endpoint'] in ({'hold','abandon'} if scenario=='race' else {'hold','payment'} if scenario=='book' else {'hold'})]
            for endpoint,status in sorted({(r['endpoint'],r['status']) for r in group}):
                selected=[r for r in group if r['endpoint']==endpoint and r['status']==status]
                p95=percentile([float(r['ms']) for r in selected],.95)
                tail=[r for r in selected if float(r['ms'])>=p95];totals=defaultdict(float)
                for r in tail:
                    for kind,ms in partition(r,spans[r['id']]).items():totals[kind]+=ms
                total=sum(float(r['ms']) for r in tail)
                states=Counter(s['sqlState'] for r in selected for s in spans[r['id']] if s['sqlState'])
                waits=Counter(r['operation']+':'+r['wait_event'] for r in pg if r['state']=='active');tail_waits=Counter();matched_spans=0
                for r in tail:
                    for s in spans[r['id']]:
                        if s['kind'] not in ('SQL','Commit','Rollback') or s['backendPid']=='0':continue
                        samples=pg_by_pid.get(s['backendPid'],[]);times=[item[0] for item in samples]
                        matched=samples[bisect.bisect_left(times,timestamp(s['start'])):bisect.bisect_right(times,timestamp(s['end']))]
                        if matched:matched_spans+=1
                        tail_waits.update(s['kind']+':'+item['wait_type']+':'+item['wait_event'] for _,item in matched if item['state']=='active')
                output.append(dict(run=run,scenario=scenario,rate=int(rate),endpoint=endpoint,status=int(status),count=len(selected),p95=p95,
                    tailCount=len(tail),tailMeanMs=total/len(tail),tailPercent={k:100*v/total for k,v in totals.items()},sqlErrors=dict(states),pgWaits=dict(waits),
                    tailPgWaits=dict(tail_waits),tailSpansWithPgSamples=matched_spans,
                    serverClockOffsetSeconds={'min':min(offsets),'max':max(offsets)},
                    bookingIds=sum(bool(r.get('bookingId')) for r in selected)))
            if scenario=='book':
                for line in (folder/'k6.log').read_text(encoding='utf-8-sig').splitlines():
                    if 'F5_FLOW ' not in line:continue
                    # k6 console renders its message inside a quoted log field.
                    raw=line.split('F5_FLOW ',1)[1]
                    if '\\"' in raw:raw=raw.replace('\\"','"')
                    try:flow=json.JSONDecoder().raw_decode(raw)[0]
                    except json.JSONDecodeError:continue
                    request=request_index.get((run,str(flow.get('requestId'))))
                    client.append(dict(run=run,rate=int(rate),**flow,serverMatched=bool(request),serverBookingId=request.get('bookingId') if request else None,serverThrown=request.get('thrown') if request else None))
                expected=sum(x['count'] for x in output if x['run']==run and x['scenario']=='book' and x['rate']==int(rate))
                assert expected>0,'Missing request trace'
facts=dict(phase=name,groups=output,clientFlowCount=len(client),clientMatched=sum(f['serverMatched'] for f in client),
    clientFailures=[f for f in client if f['status'] not in (200,201)],
    clientCorrelationComplete=bool(client) and all(f['serverMatched'] for f in client))
(root/(name+'-diagnostic.json')).write_text(json.dumps(facts,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(facts,ensure_ascii=False,indent=2))
