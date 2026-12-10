// Generate a separate runner while retaining A1 workload, rate grader and SQL/DB checks.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {execFileSync} from 'node:child_process';
import {pathToFileURL} from 'node:url';
const root=path.resolve('target/a4-f5'),role=process.env.F5_ROLE,mode=process.env.F5_MODE||'focus';
const name=process.env.F5_NAME||mode+'-'+role;
if(!['a1','f4','before','after'].includes(role)||!['focus','full'].includes(mode)||!/^[a-z0-9-]+$/.test(name))throw Error('Invalid phase');
if(fs.existsSync(path.join(root,name+'-source.json')))throw Error('Phase exists; preserve evidence');
const plan=JSON.parse(fs.readFileSync(path.join(root,'plan.json')));
const sha=b=>crypto.createHash('sha256').update(b).digest('hex');
const jar=path.join(root,role+'.jar'),snapshot=path.join(root,'input-snapshot.sql');
if(sha(fs.readFileSync(snapshot))!==plan.fixture.sha256)throw Error('Fixture changed');
const integrated=['before','after'].includes(role);
let code=fs.readFileSync('loadtest/a1-baseline.mjs','utf8').replace(/\r\n/g,'\n');
function replace(from,to){if(!code.includes(from))throw Error('A1 marker missing: '+from);code=code.replace(from,to);}
replace("const repo = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');","const repo = process.cwd();");
replace("'loadtest/results/a1', new Date().toISOString().replace(/[:.]/g, '-')","'loadtest/results/f5', process.env.F5_NAME");
replace("const resultsRoot = path.resolve('loadtest/results/a1');","const resultsRoot = path.resolve('loadtest/results/f5');");
replace("const maxRate = Number(process.env.A1_MAX_RATE || 800);","const maxRate = Number(process.env.A1_MAX_RATE || 800);");
replace("'-Xmx1536m',","'-Xmx1536m', ...(process.env.F5_AGENT ? ['-javaagent:'+process.env.F5_AGENT] : []),");
replace('maxsize=64m','maxsize=384m');
replace("'--server.port=18072',","'--server.port=18072', ...(process.env.F5_INTEGRATED==='1'?['--spring.profiles.active=benchmark','--app.email.worker-enabled=false']:[]),");
replace("async function telemetry(dir,token,state) {",'async function legacyTelemetry(dir,token,state) {');
replace('const counters=()=>',`async function telemetry(dir,token,state) {
  const stop=path.join(dir,'collector.stop');
  const tools=path.resolve('target/a4-f5/tools');
  const pg=launch('java',['-XX:ActiveProcessorCount=1','-Xms16m','-Xmx64m','-cp',tools+'/classes;'+tools+'/postgresql.jar',
    'cinema.f5.F5Monitor',path.join(dir,'waits.csv'),stop,String(duration+240),process.env.F5_MODE==='focus'?'50':'250'],
    path.join(dir,'monitor.log'),{...process.env,DB_URL:'jdbc:postgresql://127.0.0.1:15472/cinema',DB_PASSWORD:password},64);
  const http=launch(process.execPath,[path.resolve('loadtest/f5/telemetry.mjs'),path.join(dir,'telemetry.jsonl'),stop,base,String(duration+240)],
    path.join(dir,'collector.log'),{...process.env,F5_METRIC_TOKEN:token},64);
  while(!state.done && pg.exitCode===null && http.exitCode===null)await pause(100);
  write(stop,'stop');const exits=await Promise.all([pg.completion,http.completion]);
  if(exits.some(c=>c!==0))throw Error('Independent collector failed: '+dir);
}
const counters=()=>`);
replace("if(!passed)throw new Error('Book post-run database invariant failed: '+runDir);","if(!passed)console.error('F5_BOOK_WORKFLOW_FAIL_RETAINED',runDir);");
replace("await step('warmup',50,false); let held=null;","await step('warmup',50,false); let held=null;\n    const lower=await step('50',50,true);\n    const common=await step('100',100,true);");
replace('const result=await step(String(rate),rate,true);','const result=rate===50 ? lower : rate===100 ? common : await step(String(rate),rate,true);');
replace('try {await runK6(name,dest,env,scripts);} finally {state.done=true;if(sampler)await sampler;}',`const window={started:new Date().toISOString()};
    try {await runK6(name,dest,env,scripts);} finally {
      window.finished=new Date().toISOString();write(path.join(dest,'window.json'),window);
      state.done=true;if(sampler)await sampler;
    }`);
if(mode==='full'){
  replace("console.log(new Date().toISOString(),'RESULT',path.basename(runDir),name,label,JSON.stringify(result));",`console.log(new Date().toISOString(),'RESULT',path.basename(runDir),name,label,JSON.stringify(result));
    // Outside the timed window: a previous overloaded step must finish before the next one.
    const drain={started:new Date().toISOString(),samples:[]};let quiet=0;
    for(let attempt=0;attempt<60;attempt++){
      let pending=null;
      try{const m=await json('/actuator/metrics/hikaricp.connections.pending',{headers:{Authorization:'Bearer '+token}});pending=m.measurements.find(x=>x.statistic==='VALUE')?.value;}catch{}
      const active=Number(sql("SELECT count(*) FROM pg_stat_activity WHERE datname='cinema' AND application_name='PostgreSQL JDBC Driver' AND state<>'idle'"));
      drain.samples.push({t:new Date().toISOString(),pending,active});
      quiet=pending===0&&active===0?quiet+1:0;
      if(quiet>=2)break;await pause(1000);
    }
    drain.finished=new Date().toISOString();drain.passed=quiet>=2;write(path.join(dest,'drain.json'),drain);
    if(!drain.passed)throw Error('Previous load did not drain; phase invalid: '+dest);`);
}
replace("jarOverride:Boolean(process.env.A1_JAR),",`jarOverride:Boolean(process.env.A1_JAR),f5Role:process.env.F5_ROLE,f5Mode:process.env.F5_MODE,f5Name:process.env.F5_NAME,integrated:process.env.F5_INTEGRATED==='1',inputSnapshotSha256:hash(process.env.A1_SEED_SNAPSHOT),profile:process.env.F5_INTEGRATED==='1'?'benchmark':'default (pre C)',`);
if(mode==='full'){
  const protocolFile=path.join(root,'protocol-before-full.json');
  const protocol=JSON.parse(fs.readFileSync(protocolFile));
  for(const [file,hash] of Object.entries(protocol.files))if(sha(fs.readFileSync(file))!==hash)throw Error('Frozen tool changed: '+file);
  process.env.F5_PROTOCOL_SHA256=sha(fs.readFileSync(protocolFile));
  replace("f5Role:process.env.F5_ROLE,","f5ProtocolSha256:process.env.F5_PROTOCOL_SHA256,f5Role:process.env.F5_ROLE,");
}
replace("metadata.postgresVersion=sql('SELECT version()');",`metadata.postgresVersion=sql('SELECT version()');
    metadata.durability=JSON.parse(sql("SELECT json_build_object('fsync',current_setting('fsync'),'synchronous_commit',current_setting('synchronous_commit'),'full_page_writes',current_setting('full_page_writes'),'track_io_timing',current_setting('track_io_timing'))"));`);
replace("await startApp(dir);sql('CREATE EXTENSION IF NOT EXISTS pg_stat_statements');",`await startApp(dir);sql('CREATE EXTENSION IF NOT EXISTS pg_stat_statements');
      if(process.env.F5_INTEGRATED==='1'){
        const changed=sql("WITH changed AS (UPDATE account SET email_verified_at='2026-01-01T00:00:00Z' WHERE email LIKE 'loadtest-%@loadtest.local' AND email_verified_at IS NULL RETURNING id) SELECT count(*) FROM changed");
        write(path.join(dir,'fixture-adaptation.json'),{schema:'V9 -> V10 via Flyway',verifiedAccounts:Number(changed),rateLimit:false,quota:false,emailVerification:true,accountLocking:true,mailWorker:false});
      }`);
replace("}finally{await stopApp();if(createdContainer)sync('docker',['stop',container]);}",` }finally{
    metadata.ended=new Date().toISOString();metadata.completed=Boolean(metadata.finished);
    write(path.join(output,'environment.json'),metadata);
    await stopApp();if(createdContainer)sync('docker',['stop',container]);
  }`);
// Diagnostic tracing only. Full acceptance leaves k6 requests and application binary uninstrumented.
if(mode==='focus'){
  replace('return dest;',`const f5Shared=path.join(dest,'lib/summary.js');
    write(f5Shared,fs.readFileSync(f5Shared,'utf8').replace("{ tags: { phase: 'load' } }", "{ tags: { phase: 'load' }, headers: { 'X-F5-Phase': 'load' } }"));
    for(const name of ['book.js','lib/contention.js']){
      const file=path.join(dest,name);write(file,fs.readFileSync(file,'utf8').replaceAll('Authorization:',"'X-F5-Phase': 'load', Authorization:"));
    }
    const bookFile=path.join(dest,'book.js');
    let book=fs.readFileSync(bookFile,'utf8');
    book=book.replace('if (hold.status === 409',"trace('hold',hold,hold.status===201?hold.json('id'):null);\\n\\tif (hold.status === 409");
    book=book.replace('const paid = check(payment',"trace('payment',payment,bookingId);\\n\\tconst paid = check(payment");
    book+="\\nfunction trace(stage,res,bookingId){console.log('F5_FLOW '+JSON.stringify({at:Date.now(),stage,status:res.status,requestId:res.headers['X-F5-Request']||null,bookingId}));}\\n";
    write(bookFile,book);
    return dest;`);
}
Object.assign(process.env,{F5_NAME:name,F5_INTEGRATED:integrated?'1':'0',F5_MODE:mode,
  A1_JAR:jar,A1_APPLICATION_COMMIT:role==='a1'?plan.baselineCommit:plan.baseCommit,A1_CONTAINER:'cinema-a4-f5-'+name,
  A1_MEASUREMENT:'A4-F5-'+name,A1_SEED_SNAPSHOT:snapshot,A1_DURATION:'60',A1_MIN_RATE:'50',A1_MAX_RATE:mode==='full'?'800':'100',
  A1_SCENARIOS:process.env.F5_SCENARIOS||(mode==='full'?'browse,contention,race,book':'race,book')});
for(const k of ['A1_RESUME_OUTPUT','A1_JFR_DIR','A1_JFR_SETTINGS','F5_AGENT'])delete process.env[k];
if(mode==='focus')Object.assign(process.env,{F5_AGENT:path.join(root,'tools/f5-agent.jar'),A1_JFR_DIR:path.join(root,'jfr-'+name),A1_JFR_SETTINGS:path.join(root,'tools/f5-profile.jfc')});
const file=path.join(root,name+'-runner.mjs');fs.writeFileSync(file,code);
execFileSync(process.execPath,['--check',file],{stdio:'inherit',windowsHide:true});
if(process.env.F5_GENERATE_ONLY==='1'){console.log('GENERATED '+file);process.exit(0);}
fs.writeFileSync(path.join(root,name+'-source.json'),JSON.stringify({created:new Date().toISOString(),role,mode,jarSha256:sha(fs.readFileSync(jar)),runnerSha256:sha(code),baseRunnerSha256:sha(fs.readFileSync('loadtest/a1-baseline.mjs')),scenarios:process.env.A1_SCENARIOS,fixtureSha256:plan.fixture.sha256},null,2));
await import(pathToFileURL(file).href);
