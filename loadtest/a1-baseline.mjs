// Reproducible A1 runner. Requires Windows, Node 18+, Docker, Java 21 and the built JAR.
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import crypto from 'node:crypto';
import { spawn, execFileSync, execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { fileURLToPath } from 'node:url';
const exec = promisify(execFile);
const repo = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
process.chdir(repo);
const recovering = Boolean(process.env.A1_RESUME_OUTPUT);
const output = process.env.A1_RESUME_OUTPUT ? path.resolve(process.env.A1_RESUME_OUTPUT)
  : path.resolve('loadtest/results/a1', new Date().toISOString().replace(/[:.]/g, '-'));
const resultsRoot = path.resolve('loadtest/results/a1');
if (!output.startsWith(resultsRoot + path.sep)) {
  throw new Error('A1 output must stay inside loadtest/results/a1');
}
const k6 = path.resolve(process.env.A1_K6 || 'target/a1-tools/k6-v2.3.0-windows-amd64/k6.exe');
const jar = path.resolve(process.env.A1_JAR || 'target/cinema-0.0.1-SNAPSHOT.jar');
const applicationCommit = process.env.A1_APPLICATION_COMMIT;
const jfrDir = process.env.A1_JFR_DIR ? path.resolve(process.env.A1_JFR_DIR) : null;
const jfrSettings = process.env.A1_JFR_SETTINGS;
if (jfrDir && !jfrSettings) throw new Error('A1_JFR_SETTINGS is required when profiling');
if (applicationCommit && !/^[a-f0-9]{40}$/i.test(applicationCommit)) {
  throw new Error('A1_APPLICATION_COMMIT must be a full Git commit hash');
}
const container = process.env.A1_CONTAINER || 'cinema-a1-baseline';
const scenarios = (process.env.A1_SCENARIOS || 'browse,contention,race,book').split(',');
const base = 'http://127.0.0.1:18072';
const maxRate = Number(process.env.A1_MAX_RATE || 800);
const minimumRate = Number(process.env.A1_MIN_RATE || 50);
const duration = Number(process.env.A1_DURATION || 60);
const password = crypto.randomBytes(24).toString('hex');
const adminPassword = crypto.randomBytes(24).toString('hex');
const jwt = crypto.randomBytes(48).toString('hex');
const pause = ms => new Promise(resolve => setTimeout(resolve, ms));
const write = (file, value) => fs.writeFileSync(file, typeof value === 'string' ? value : JSON.stringify(value, null, 2));
const sync = (cmd, args, options = {}) => execFileSync(cmd, args, { encoding: 'utf8', windowsHide: true, maxBuffer: 32 * 1024 * 1024, ...options }).trim();
const hash = file => crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
function sql(query, database = 'cinema') {
  return sync('docker', ['exec', '-i', container, 'psql', '-X', '-qAt', '-v', 'ON_ERROR_STOP=1', '-U', 'cinema', '-d', database, '-c', query]);
}
async function json(url, options = {}) {
  const response = await fetch(base + url, { signal: AbortSignal.timeout(2000), ...options });
  if (!response.ok) throw new Error(url + ' HTTP ' + response.status);
  return response.json();
}
function launch(command, args, logfile, env = process.env, affinity) {
  const log = fs.openSync(logfile, 'a');
  const child = spawn(command, args, { cwd: repo, env, stdio: ['ignore', log, log], windowsHide: true });
  fs.closeSync(log);
  child.completion = new Promise((resolve, reject) => { child.on('error', reject); child.on('exit', resolve); });
  if (affinity) sync('powershell.exe', ['-NoProfile', '-NonInteractive', '-Command',
    '$p=Get-Process -Id ' + child.pid + '; $p.ProcessorAffinity=' + affinity]);
  return child;
}
let app;
let createdContainer = false;
async function stopApp() {
  if (app) {
    if (app.exitCode === null) {
      if (jfrDir) {
        fs.mkdirSync(jfrDir,{recursive:true});
        try {sync(path.join(process.env.JAVA_HOME,'bin/jcmd.exe'),[String(app.pid),'JFR.dump','name=A4',
          'filename='+path.join(jfrDir,'app-'+app.pid+'.jfr')]);}
        catch(error) {console.warn('JFR dump failed:',error.message);}
      }
      app.kill();
    }
    await app.completion; app=null;
  }
}
async function startApp(dir) {
  app = launch('java', ['-XX:ActiveProcessorCount=4', '-Xms512m', '-Xmx1536m',
    ...(jfrDir ? ['-XX:StartFlightRecording=name=A4,settings='+jfrSettings+',maxsize=64m'] : []), '-jar',
    jar, '--server.port=18072',
    '--server.tomcat.mbeanregistry.enabled=true', '--spring.datasource.hikari.maximum-pool-size=10'],
    path.join(dir, 'app.log'), { ...process.env, DB_URL: 'jdbc:postgresql://127.0.0.1:15472/cinema',
      DB_USERNAME: 'cinema', DB_PASSWORD: password, ADMIN_PASSWORD: adminPassword, JWT_SECRET: jwt,
      SPRING_PROFILES_ACTIVE: 'benchmark', PAYMENT_PROVIDER: 'fake' }, 15);
  for (let i = 0; i < 150; i++) {
    if (app.exitCode !== null) throw new Error('Application exited: see app.log');
    try { await json('/actuator/health'); return; } catch {}
    await pause(1000);
  }
  throw new Error('Application health timeout');
}
function instrumentScripts() {
  const dest = path.resolve('target/a1-instrumented-k6');
  fs.cpSync('loadtest/k6', dest, { recursive: true });
  const bt = String.fromCharCode(96), dollar = String.fromCharCode(36);
  const urls = [dollar+'{BASE_URL}/api/showtimes?date='+dollar+'{date}',
    dollar+'{BASE_URL}/api/showtimes/'+dollar+'{showtime.id}/seats'];
  const edits = [
    ...urls.map((url, i) => ['browse.js', bt+url+bt+', LOAD',
      bt+url+bt+', { ...LOAD, tags: { ...LOAD.tags, endpoint: "'+['showtimes','seatmap'][i]+'" } }']),
    ['lib/contention.js', '...LOAD,\n\t\theaders:', '...LOAD,\n        tags: { ...LOAD.tags, endpoint: "hold" },\n\t\theaders:'],
    ['book.js', '{ ...LOAD, headers, responseCallback:', '{ ...LOAD, tags: { ...LOAD.tags, endpoint: "hold" }, headers, responseCallback:'],
    ['book.js', '{ ...LOAD, headers: { Authorization:', '{ ...LOAD, tags: { ...LOAD.tags, endpoint: "payment" }, headers: { Authorization:']
  ];
  for (const [name, from, to] of edits) {
    const file = path.join(dest, name), body = fs.readFileSync(file,'utf8').replace(/\r\n/g,'\n');
    if (!body.includes(from)) throw new Error('Instrumentation source changed: '+name);
    write(file, body.replace(from,to));
  }
  const shared = path.join(dest,'lib/summary.js'), body = fs.readFileSync(shared,'utf8').replace(/\r\n/g,'\n');
  const marker = "'http_req_duration{phase:load}': ['max>=0'],";
  if (!body.includes(marker)) throw new Error('Summary source changed');
  write(shared, body.replace(marker, marker+'\n'+['showtimes','seatmap','hold','payment']
    .map(name => '        "http_req_duration{endpoint:'+name+'}": ["max>=0"],').join('\n')));
  return dest;
}
const metric = (data,name,stat) => data.metrics[name]?.values?.[stat] ?? 0;
function verdict(data) {
  const target=data.load.rate, exhausted=metric(data,'seats_exhausted','count');
  const achieved=(metric(data,'iterations','count')-exhausted)/duration;
  const p95=metric(data,'http_req_duration{phase:load}','p(95)');
  const errors=metric(data,'http_req_failed{phase:load}','rate'), checks=metric(data,'checks','rate');
  const dropped=metric(data,'dropped_iterations','count'), reasons=[];
  if (!data.metrics['http_req_duration{phase:load}'] || p95>200) reasons.push('p95 > 200ms');
  if (errors>0.01) reasons.push('unexpected errors > 1%');
  if (checks<0.99) reasons.push('checks < 99%');
  if (dropped) reasons.push('dropped iterations');
  if (achieved<target*0.95) reasons.push('achieved < 95%');
  return {target,achieved,p95,errors,checks,dropped,exhausted,reasons,
    status:exhausted?'exhausted':reasons.length?'broke':'held'};
}
const results=recovering ? JSON.parse(fs.readFileSync(path.join(output,'results.json'),'utf8')).filter(r=>r.scenario!=='book') : [];
async function runK6(name,dir,env,scripts) {
  fs.mkdirSync(dir,{recursive:true});
  const args=['run','--quiet','-e','BASE_URL='+base,'-e','RESULTS_DIR='+dir];
  for (const [key,value] of Object.entries(env)) args.push('-e',key+'='+value);
  const child=launch(k6,[...args,path.join(scripts,name+'.js')],path.join(dir,'k6.log'),process.env,48);
  if (await child.completion !== 0) throw new Error('k6 failed: '+path.join(dir,'k6.log'));
}
async function telemetry(dir,token,state) {
  const rows=[];
  while (!state.done) {
    const row={t:new Date().toISOString()};
    await Promise.all(['hikaricp.connections.active','hikaricp.connections.pending','hikaricp.connections.acquire',
      'tomcat.threads.busy','jvm.gc.pause','process.cpu.usage','system.cpu.usage'].map(async name=>{
      try {const data=await json('/actuator/metrics/'+name,{headers:{Authorization:'Bearer '+token}});
        row[name]=Object.fromEntries(data.measurements.map(m=>[m.statistic,m.value]));}
      catch {row[name]=null;}
    }));
    try {
      const data=await exec('docker',['exec',container,'psql','-X','-qAt','-U','cinema','-d','cinema','-c',
        "SELECT json_build_object('active',count(*),'lock',count(*) FILTER(WHERE wait_event_type='Lock'),'lwlock',count(*) FILTER(WHERE wait_event_type='LWLock')) FROM pg_stat_activity WHERE datname='cinema' AND state='active' AND pid<>pg_backend_pid()"],
        {windowsHide:true,encoding:'utf8',timeout:3000});
      row.postgres=JSON.parse(data.stdout);
    } catch {row.postgres=null;}
    rows.push(row); await pause(1000);
  }
  write(path.join(dir,'telemetry.json'),rows);
}
const counters=()=>JSON.parse(sql("SELECT json_build_object('deadlocks',deadlocks,'rollbacks',xact_rollback) FROM pg_stat_database WHERE datname='cinema'"));
// Runs after all load has stopped; these diagnostic queries never enter step SQL statistics.
function verifyBookRun(runDir) {
  const bookDir=path.join(runDir,'book');
  let held=0,paid=0;
  const passes=(group,name)=>(group.checks||[]).filter(check=>check.name===name)
    .reduce((total,check)=>total+check.passes,0)+(group.groups||[])
    .reduce((total,child)=>total+passes(child,name),0);
  const steps=fs.readdirSync(bookDir,{withFileTypes:true})
    .filter(entry=>entry.isDirectory() && (entry.name==='warmup'||/^\d+$/.test(entry.name)));
  for(const step of steps){
    const data=JSON.parse(fs.readFileSync(path.join(bookDir,step.name,'summary.json'),'utf8'));
    held+=passes(data.root_group,'hold creates one Pending Booking');
    paid+=passes(data.root_group,'payment confirms the held Booking');
  }
  const observed=JSON.parse(sql(`WITH selected AS (
    SELECT b.* FROM booking b JOIN account a ON a.id=b.customer_id
    WHERE a.email IN (SELECT 'loadtest-'||i||'@loadtest.local' FROM generate_series(1,2000) i)
  ) SELECT json_build_object(
    'bookings',(SELECT count(*) FROM selected),
    'confirmed',(SELECT count(*) FROM selected WHERE status='CONFIRMED'),
    'pending',(SELECT count(*) FROM selected WHERE status='PENDING'),
    'seats',(SELECT count(*) FROM booked_seat s JOIN selected b ON b.id=s.booking_id),
    'duplicateGroups',(SELECT count(*) FROM (SELECT showtime_id,seat_id FROM booked_seat GROUP BY showtime_id,seat_id HAVING count(*)>1) d),
    'partialBookings',(SELECT count(*) FROM booking b WHERE (SELECT count(*) FROM booked_seat s WHERE s.booking_id=b.id)<>1),
    'priceMismatches',(SELECT count(*) FROM selected b JOIN booked_seat s ON s.booking_id=b.id
      JOIN seat t ON t.id=s.seat_id JOIN showtime h ON h.id=b.showtime_id
      WHERE s.price<>CASE t.type WHEN 'VIP' THEN h.base_price+20000 WHEN 'COUPLE' THEN h.base_price*2+10000 ELSE h.base_price END)
  )`));
  const passed=held>0 && held===paid && observed.bookings===held && observed.confirmed===paid
    && observed.pending===0 && observed.seats===held && observed.duplicateGroups===0
    && observed.partialBookings===0 && observed.priceMismatches===0;
  write(path.join(runDir,'final-db-verification.json'),{passed,held,paid,...observed,
    scope:'Book customers 1-2000 including warm-up and every capacity step; duplicates/partial bookings checked globally'});
  console.log('BOOK_DB',path.basename(runDir),passed?'PASS':'FAIL',held,paid);
  if(!passed)throw new Error('Book post-run database invariant failed: '+runDir);
}
function verify(data,dir,name) {
  const id=JSON.parse(fs.readFileSync(path.join(dir,'contention.json'),'utf8')).showtimeId;
  if (!/^[a-f0-9-]{36}$/i.test(id)) throw new Error('Invalid showtime ID');
  const created=metric(data,'bookings_created','count'), abandoned=metric(data,'bookings_abandoned','count');
  const conflicts=metric(data,'booking_conflicts','count');
  const classified=['seat_conflicts','pending_customer_conflicts','busy_conflicts','free_again_conflicts']
    .reduce((n,key)=>n+metric(data,key,'count'),0);
  const [rows,distinct]=sql("SELECT count(*),count(DISTINCT seat_id) FROM booked_seat WHERE showtime_id='"+id+"'").split('|').map(Number);
  const passed=created>0 && (name==='race'||metric(data,'seat_conflicts','count')>0)
    && conflicts===classified && rows===created-abandoned && rows===distinct;
  write(path.join(dir,'verification.json'),{passed,showtimeId:id,created,abandoned,conflicts,classified,rows,distinct});
  if (!passed) throw new Error('SQL invariant failed: '+dir);
}
async function scenario(name,runDir,scripts) {
  let index=0,slots=0;
  const dir=path.join(runDir,name),tokens=path.join(runDir,'tokens-'+name+'.json');
  if (name!=='browse') await runK6('login',path.join(dir,'login'),
    {FIRST:{contention:2001,race:4001,book:1}[name],COUNT:2000,TOKENS_FILE:tokens},scripts);
  const token=(await json('/api/auth/login',{method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({email:'admin@cinema.local',password:adminPassword})})).accessToken;
  async function step(label,rate,measured) {
    const dest=path.join(dir,label); fs.mkdirSync(dest,{recursive:true});
    const env={RATE:rate,DURATION:duration+'s',STEP:index++,SLOT_OFFSET:slots};
    if (name!=='browse') env.TOKENS_FILE=tokens;
    const state={done:false}; let sampler,before;
    if (measured) {sql('SELECT pg_stat_statements_reset()');before=counters();sampler=telemetry(dest,token,state);}
    console.log(new Date().toISOString(),'START',path.basename(runDir),name,label,rate);
    try {await runK6(name,dest,env,scripts);} finally {state.done=true;if(sampler)await sampler;}
    const data=JSON.parse(fs.readFileSync(path.join(dest,'summary.json'),'utf8')), result=verdict(data);
    if (name==='book') {
      // Reserve the larger arrival/completion count and one boundary slot between processes.
      slots += Math.max(rate * duration,
        metric(data,'iterations','count') + metric(data,'dropped_iterations','count')) + 1;
    }
    if (measured) {
      const after=counters();
      write(path.join(dest,'database.json'),{deadlocks:after.deadlocks-before.deadlocks,rollbacks:after.rollbacks-before.rollbacks});
      write(path.join(dest,'statements.csv'),sql("COPY (SELECT queryid,calls,total_exec_time,mean_exec_time,rows,query FROM pg_stat_statements WHERE dbid=(SELECT oid FROM pg_database WHERE datname='cinema') AND query NOT LIKE '%pg_stat%' ORDER BY total_exec_time DESC) TO STDOUT WITH CSV HEADER")+'\n');
      if (name==='race'||name==='contention') verify(data,dest,name);
      results.push({run:path.basename(runDir),scenario:name,directory:path.relative(output,dest),...result});
      write(path.join(output,'results.json'),results);
    }
    console.log(new Date().toISOString(),'RESULT',path.basename(runDir),name,label,JSON.stringify(result));
    return result;
  }
  try {
    await step('warmup',50,false); let held=null;
    for (let rate=minimumRate;rate<=maxRate;rate*=2) {
      const result=await step(String(rate),rate,true);
      if(result.status!=='held') {
        if(result.status==='broke'&&held&&rate-held>1) {const mid=Math.floor((held+rate)/2);await step(String(mid),mid,true);}
        break;
      }
      held=rate;
    }
  } finally {if(fs.existsSync(tokens))fs.unlinkSync(tokens);}
}
async function main() {
  if(process.platform!=='win32')throw new Error('Windows runner; use kaggle.ipynb on Linux.');
  if (os.cpus().length < 6 || !Number.isInteger(duration) || duration < 1
      || !Number.isInteger(maxRate) || maxRate < 50
      || !Number.isInteger(minimumRate) || minimumRate < 50 || minimumRate > maxRate) {
    throw new Error('A1 requires at least 6 logical CPUs, positive integer duration and max rate >= 50');
  }
  if (!/^[a-zA-Z0-9][a-zA-Z0-9_.-]*$/.test(container)
      || new Set(scenarios).size !== scenarios.length
      || scenarios.some(name => !['browse', 'contention', 'race', 'book'].includes(name))) {
    throw new Error('Invalid container name or scenario list');
  }
  const existing=sync('docker',['ps','-a','--filter','name=^/'+container+'$','--format','{{.Names}}']);
  if(existing && !recovering)throw new Error('Dedicated A1 container exists; inspect before reusing');
  if(recovering && (!existing || sync('docker',['inspect',container,'--format','{{index .Config.Labels "cinema.task"}}'])!=='A1'))throw new Error('Recovery requires the original dedicated A1 container');
  fs.mkdirSync(output,{recursive:true});console.log('OUTPUT',output);
  const metadata={started:new Date().toISOString(),commit:applicationCommit || sync('git',['rev-parse','HEAD']),
    toolingCommit:sync('git',['rev-parse','HEAD']),jarOverride:Boolean(process.env.A1_JAR),
    jfrEnabled:Boolean(jfrDir),jfrProfile:jfrDir?'custom profile; dump after timed steps':null,
    seedSha256:hash('loadtest/seed.sql'),jarSha256:hash(jar),
    node:process.version,k6:sync(k6,['version']),cpu:os.cpus()[0].model,logicalCpus:os.cpus().length,
    memoryBytes:os.totalmem(),platform:os.platform(),release:os.release(),maxRate,minimumRate,duration,repeats:2,
    container, scenarios, measurement: process.env.A1_MEASUREMENT || 'A1',
    javaAffinity:'logical CPUs 0-3 (mask 15)',k6Affinity:'logical CPUs 4-5 (mask 48)',
    postgres:'postgres:17-alpine, 2 CPU quota, 1536m RAM',javaHeap:'512m-1536m, ActiveProcessorCount=4',hikariMax:10,
    instrumentation:'copied k6 scripts under target; endpoint tags and summary submetrics only',
    backgroundContainers:sync('docker',['ps','--format','{{.Names}} {{.Image}}'])};
  write(path.join(output,'environment.json'),metadata);
  if(recovering){
    const saved=JSON.parse(fs.readFileSync(path.join(output,'environment-before-recovery.json'),'utf8'));
    metadata.started=saved.started;metadata.resumed=new Date().toISOString();
    metadata.snapshotSha256=saved.snapshotSha256;
    metadata.recovery='Book rerun from original seed snapshot after fixing offset to use actual iterations. Earlier book results are superseded.';
    write(path.join(output,'environment.json'),metadata);
    const oldBook=path.join(output,'run-1/book');
    if(fs.existsSync(oldBook))fs.renameSync(oldBook,path.join(output,'run-1/book-superseded-offset'));
    write(path.join(output,'results.json'),results);
  }
  const scripts=instrumentScripts();
  try {
    if(recovering)sync('docker',['start',container]);
    else sync('docker',['run','-d','--name',container,'--label','cinema.task=A1','--cpus=2','--memory=1536m',
      '-p','127.0.0.1:15472:5432','-e','POSTGRES_DB=cinema','-e','POSTGRES_USER=cinema',
      '-e','POSTGRES_PASSWORD='+password,'postgres:17-alpine','-c','shared_preload_libraries=pg_stat_statements','-c','track_io_timing=on']);
    createdContainer=true;
    for(let i=0;i<60;i++){try{sql('SELECT 1');break;}catch{if(i===59)throw new Error('PostgreSQL not ready');await pause(1000);}}
    if(recovering)sql("ALTER ROLE cinema PASSWORD '"+password+"'");
    if(process.env.A1_SEED_SNAPSHOT)sync('docker',['cp',path.resolve(process.env.A1_SEED_SNAPSHOT),container+':/tmp/a1-seed-snapshot.sql']);
    metadata.postgresVersion=sql('SELECT version()');metadata.postgresImage=sync('docker',['inspect',container,'--format','{{.Image}}']);
    write(path.join(output,'environment.json'),metadata);
    for(let run=1;run<=2;run++){
      const dir=path.join(output,'run-'+run);fs.mkdirSync(dir,{recursive:true});
      if(run>1||recovering||process.env.A1_SEED_SNAPSHOT){
        if(run===1)sql('DROP DATABASE cinema WITH (FORCE)','postgres');
        sql('CREATE DATABASE cinema','postgres');
        sync('docker',['exec',container,'psql','-X','-q','-v','ON_ERROR_STOP=1','-U','cinema','-d','cinema','-f','/tmp/a1-seed-snapshot.sql']);
      }
      await startApp(dir);sql('CREATE EXTENSION IF NOT EXISTS pg_stat_statements');
      if(run===1 && !recovering){
        if(!process.env.A1_SEED_SNAPSHOT)sql(fs.readFileSync('loadtest/seed.sql','utf8'));
        sync('docker',['exec',container,'sh','-c','pg_dump -U cinema -d cinema --no-owner --no-privileges > /tmp/a1-seed-snapshot.sql']);
        sync('docker',['cp',container+':/tmp/a1-seed-snapshot.sql',path.join(output,'seed-snapshot.sql')]);
        metadata.snapshotSha256=hash(path.join(output,'seed-snapshot.sql'));write(path.join(output,'environment.json'),metadata);
      }
      write(path.join(dir,'seed-counts.txt'),sql("SELECT 'account',count(*) FROM account UNION ALL SELECT 'showtime',count(*) FROM showtime UNION ALL SELECT 'seat',count(*) FROM seat UNION ALL SELECT 'booking',count(*) FROM booking"));
      const seedTiming=JSON.parse(sql("SELECT json_build_object('checkedAt',now(),'firstStart',min(starts_at),'lastStart',max(starts_at),'pastShowtimes',count(*) FILTER(WHERE starts_at<=now())) FROM showtime"));
      write(path.join(dir,'seed-timing.json'),seedTiming);
      if(seedTiming.pastShowtimes>0)throw new Error('Seed has past Showtimes; create a fresh matched baseline snapshot before measuring');
      const names=recovering && run===1 ? ['book'] : scenarios;
      for(const name of names)await scenario(name,dir,scripts);
      if(names.includes('book'))verifyBookRun(dir);
      await stopApp();if(run<2)sql('DROP DATABASE cinema WITH (FORCE)','postgres');
    }
    metadata.finished=new Date().toISOString();write(path.join(output,'environment.json'),metadata);console.log('COMPLETE',output);
  }finally{await stopApp();if(createdContainer)sync('docker',['stop',container]);}
}
main().catch(error=>{console.error(error.stack);process.exitCode=1;});
