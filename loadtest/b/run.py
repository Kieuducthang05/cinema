"""Disposable PostgreSQL/Redis + local Java process + Docker k6. Never targets an existing DB.
Requires Docker, Java 21, and target/cinema-0.0.1-SNAPSHOT.jar built by mvn verify.
"""
import argparse,datetime,json,os,pathlib,secrets,socket,subprocess,time,urllib.request,uuid
ROOT=pathlib.Path(__file__).resolve().parents[2]
OUT=ROOT/'target'/'b-load'
OUT.mkdir(parents=True,exist_ok=True)
K6='grafana/k6:1.4.2'

def command(args,**kwargs):
    return subprocess.run(args,check=True,text=True,capture_output=True,**kwargs).stdout.strip()
def request(base,path,body=None,token=None):
    data=None if body is None else json.dumps(body).encode()
    headers={'Content-Type':'application/json'}
    if token: headers['Authorization']='Bearer '+token
    with urllib.request.urlopen(urllib.request.Request(base+path,data=data,headers=headers),timeout=20) as res:
        raw=res.read(); return json.loads(raw) if raw else None

def free_port():
    with socket.socket() as s: s.bind(('127.0.0.1',0)); return s.getsockname()[1]

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--duration',default='15s');parser.add_argument('--vus',type=int,default=5)
    args=parser.parse_args(); run=uuid.uuid4().hex[:10]; pg='cinema-b-pg-'+run; redis='cinema-b-redis-'+run
    containers=[]; app=None; results=[]
    def sql(statement):
        return command(['docker','exec','-i',pg,'psql','-U','cinema','-d','cinema','-At','-v','ON_ERROR_STOP=1'],input=statement)
    try:
        command(['docker','run','-d','--name',pg,'-e','POSTGRES_USER=cinema','-e','POSTGRES_DB=cinema',
            '-e','POSTGRES_PASSWORD=local-disposable-b-password','-p','127.0.0.1::5432','postgres:17-alpine',
            '-c','shared_preload_libraries=pg_stat_statements']); containers.append(pg)
        command(['docker','run','-d','--name',redis,'-p','127.0.0.1::6379','redis:7-alpine']);containers.append(redis)
        pgport=command(['docker','port',pg,'5432']).rsplit(':',1)[1]
        redisport=command(['docker','port',redis,'6379']).rsplit(':',1)[1]
        for _ in range(60):
            try: sql('select 1');break
            except subprocess.CalledProcessError: time.sleep(1)
        else: raise RuntimeError('PostgreSQL did not start')
        for cached in (False,True):
            port=free_port();base=f'http://127.0.0.1:{port}';container_base=f'http://host.docker.internal:{port}'
            env=os.environ.copy();env.update(DB_URL=f'jdbc:postgresql://localhost:{pgport}/cinema',DB_USERNAME='cinema',
                DB_PASSWORD='local-disposable-b-password',ADMIN_PASSWORD='local-admin-password',JWT_SECRET='local-b-load-jwt-secret-01234567890123456789',
                PAYMENT_PROVIDER='fake',FAKE_PAYMENT_WEBHOOK_SECRET='local-b-load-hmac-secret-0123456789',
                PAYMENT_REDIS_ENABLED=str(cached).lower(),REDIS_HOST='localhost',REDIS_PORT=redisport,
                REFUND_WORKER_INTERVAL='PT0.2S',PAYMENT_WORKERS_ENABLED='true')
            log=OUT/('app-redis-'+str(cached).lower()+'.log')
            with log.open('w',encoding='utf-8') as logs:
                app=subprocess.Popen(['java','-jar',str(ROOT/'target/cinema-0.0.1-SNAPSHOT.jar'),f'--server.port={port}',
                    '--spring.profiles.active=benchmark','--app.email.worker-enabled=false','--spring.data.redis.timeout=500ms',
                    '--spring.data.redis.connect-timeout=500ms'],cwd=ROOT,env=env,stdout=logs,stderr=subprocess.STDOUT,
                    creationflags=getattr(subprocess,'CREATE_NO_WINDOW',0))
                for _ in range(120):
                    if app.poll() is not None: raise RuntimeError('App stopped; see '+str(log))
                    try:
                        request(base,'/actuator/health');break
                    except Exception: time.sleep(1)
                else: raise RuntimeError('App did not become healthy')
                admin=request(base,'/api/auth/login',{'email':'admin@cinema.local','password':'local-admin-password'})['accessToken']
                sql('CREATE EXTENSION IF NOT EXISTS pg_stat_statements;')
                for mode in ('payment_poll','payment_idempotency','webhook_ingest','refund_drain'):
                    tag=mode+'-'+str(cached).lower(); count=max(args.vus,5)
                    cinema=request(base,'/api/cinemas',{'name':'B '+tag+' '+run,'address':'Disposable test'},admin)
                    hall=request(base,f"/api/cinemas/{cinema['id']}/auditoriums",{'name':'Hall','rows':1,'seatsPerRow':count,'vipRows':[],'coupleRows':[]},admin)
                    movie=request(base,'/api/movies',{'title':'B Test','description':'Disposable load fixture','durationMinutes':90,
                        'genre':'Test','ageRating':'P','releaseDate':'2026-01-01','posterUrl':'test'},admin)
                    starts=(datetime.datetime.now(datetime.timezone.utc)+datetime.timedelta(days=2)).isoformat()
                    show=request(base,'/api/showtimes',{'movieId':movie['id'],'auditoriumId':hall['id'],'startsAt':starts,'basePrice':100000},admin)
                    customers=[]
                    for i in range(count):
                        email=f'b-{run}-{tag}-{i}@loadtest.local';password='loadtest-password'
                        account=request(base,'/api/auth/register',{'email':email,'password':password,'fullName':'B load fixture'})
                        sql("UPDATE account SET email_verified_at=now() WHERE id='"+account['id']+"'::uuid;")
                        token=request(base,'/api/auth/login',{'email':email,'password':password})['accessToken']
                        customers.append({'token':token,'showtimeId':show['id'],'seatIds':[hall['seats'][i]['id']]})
                    fixture={'baseUrl':container_base,'adminToken':admin,'customers':customers}
                    fixture_path=OUT/'fixture.json'; fixture_path.write_text(json.dumps(fixture),encoding='utf-8')
                    sql('SELECT pg_stat_statements_reset();')
                    k6= subprocess.run(['docker','run','--rm','--user','0','--mount',f'type=bind,source={ROOT},target=/work','-w','/work',
                        '-e','PAYMENT_FIXTURE=/work/target/b-load/fixture.json','-e',f'BASE_URL={container_base}',
                        '-e','FAKE_PAYMENT_WEBHOOK_SECRET='+env['FAKE_PAYMENT_WEBHOOK_SECRET'],'-e','DURATION='+args.duration,
                        '-e','VUS='+str(args.vus),'-e',f'SUMMARY_FILE=/work/target/b-load/{tag}.json',K6,'run',f'loadtest/k6/{mode}.js'],
                        text=True,capture_output=True)
                    (OUT/(tag+'.log')).write_text(k6.stdout+'\n'+k6.stderr,encoding='utf-8')
                    if k6.returncode: raise RuntimeError('k6 failed: '+tag+'; see '+str(OUT/(tag+'.log')))
                    summary=json.loads((OUT/(tag+'.json')).read_text())
                    invariants=sql("SELECT json_build_object('attempts',count(*),'bookings',count(distinct pa.booking_id)) FROM payment_attempt pa JOIN booking b ON b.id=pa.booking_id WHERE b.showtime_id='"+show['id']+"'::uuid;")
                    stats=sql("SELECT coalesce(json_agg(x),'[]') FROM (SELECT calls,rows,total_exec_time,query FROM pg_stat_statements WHERE query LIKE '%payment_attempt%' ORDER BY total_exec_time DESC LIMIT 12) x;")
                    rows=json.loads(invariants)
                    if rows['attempts']!=count or rows['bookings']!=count: raise RuntimeError('Duplicate/missing payment attempts: '+invariants)
                    if mode=='refund_drain':
                        refunded=int(sql("SELECT count(*) FROM refund_request r JOIN booking b ON b.id=r.booking_id WHERE b.showtime_id='"+show['id']+"' AND r.status='SUCCEEDED';"))
                        if refunded!=count: raise RuntimeError('Refund queue not drained')
                    results.append({'scenario':mode,'redis':cached,'vus':args.vus,'duration':args.duration,
                        'metrics':summary['metrics'],'invariants':rows,'sql':json.loads(stats)})
                    print('PASS',tag,flush=True)
                app.terminate();app.wait(timeout=30);app=None
        (OUT/'report.json').write_text(json.dumps({'run':run,'provider':'fake','security':'benchmark profile: rate/quota disabled; email verification retained',
            'results':results},indent=2),encoding='utf-8')
        print('Report:',OUT/'report.json')
    finally:
        if app is not None: app.terminate();app.wait(timeout=30)
        for name in reversed(containers): subprocess.run(['docker','rm','-f',name],capture_output=True)

if __name__=='__main__': main()
