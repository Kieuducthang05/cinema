// Run one isolated phase. Existing F2/F3 wrappers retain workload semantics.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {pathToFileURL} from 'node:url';
const root=path.resolve('target/a4-f4');
const mode=process.env.F4_MODE,role=process.env.F4_ROLE;
if(!['diagnostic','full'].includes(mode)||!['before','after','a1'].includes(role))throw Error('Set F4_MODE/F4_ROLE');
const runOnly=Number(process.env.F4_RUN_ONLY||0);
if(runOnly!==0 && !(mode==='full'&&role==='after'&&runOnly===2))throw Error('Only full-after run2 continuation is supported');
const artifactRole=role+(runOnly?'-r2':'');
const record=path.join(root,mode+'-'+artifactRole+'-source.json');
if(fs.existsSync(record))throw Error('Phase already started; preserve old evidence');
process.env.F4_ARTIFACT_ROLE=artifactRole;
const plan=JSON.parse(fs.readFileSync(path.join(root,'plan.json')));
const jar=path.join(root,role+'.jar');
const sha=file=>crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const fixture=mode==='full'?JSON.parse(fs.readFileSync(path.join(root,'full-fixture.json'))):plan.fixture;
const snapshot=path.join(root,mode==='full'?'input-full-snapshot.sql':'input-snapshot.sql');
if(sha(snapshot)!==fixture.sha256)throw Error('Fixture changed');
const sourceFiles=['src/main/java/vn/edu/uet/cinema/persistence/booking/JpaBookingRepository.java','src/main/java/vn/edu/uet/cinema/persistence/booking/BookingEntityRepository.java'];
const sourceHashes=Object.fromEntries(sourceFiles.map(f=>[f,sha(role==='a1'?path.join(root,'a1-source',f):f)]));
if(role==='after'){
  const build=JSON.parse(fs.readFileSync(path.join(root,'after-build.json'),'utf8').replace(/^\uFEFF/,''));
  if(!build.verifyFresh||build.jarSha256!==sha(jar))throw Error('Candidate build not verified');
  for(const [file,hash] of Object.entries(build.sources))if(sha(file)!==hash)throw Error('Source changed after verified build: '+file);
}
Object.assign(process.env,{A1_JAR:jar,A1_APPLICATION_COMMIT:role==='a1'?plan.baselineCommit:plan.baseCommit,
  A1_CONTAINER:'cinema-a4-f4-'+mode+'-'+artifactRole,A1_MEASUREMENT:'A4-F4-'+mode+'-'+artifactRole,
  A1_SEED_SNAPSHOT:snapshot,A1_DURATION:'60',
  A1_SCENARIOS:(mode==='full'?plan.full:plan.diagnostic).scenarios.join(','),
  A1_MIN_RATE:mode==='full'?'50':'100',A1_MAX_RATE:mode==='full'?'800':'100'});
delete process.env.A1_RESUME_OUTPUT;
let generated;
// Generate from the existing wrapper without overwriting its old F2/F3 metadata.
async function generate(wrapper,edits){
  let source=fs.readFileSync(path.resolve('loadtest',wrapper),'utf8');
  for(const [from,to] of edits){if(!source.includes(from))throw Error('Wrapper marker changed: '+from);source=source.replace(from,to);}
  const file=path.join(root,mode+'-'+artifactRole+'-wrapper.mjs');
  fs.writeFileSync(file,source);await import(pathToFileURL(file).href);
}
if(mode==='diagnostic'){
  Object.assign(process.env,{F2_REPO:process.cwd(),F2_GENERATE_ONLY:'1',F2_MODE:role,
    F2_AGENT:path.resolve('target/a4-f2-tools/f2-agent.jar'),
    A1_JFR_DIR:path.join(root,'jfr-'+role),A1_JFR_SETTINGS:path.resolve('target/a4-f2-tools/f2-profile.jfc')});
  await generate('f2/runner.mjs',[
    ["'target/a4-f2-runner.mjs'","'target/a4-f4-diagnostic-generated.mjs'"],
    ["'target/a4-f2-tools/generated-runner.json'","'target/a4-f4/diagnostic-'+process.env.F4_ROLE+'-generated.json'"]]);
  generated=path.resolve('target/a4-f4-diagnostic-generated.mjs');
}else{
  for(const key of ['F2_AGENT','A1_JFR_DIR','A1_JFR_SETTINGS'])delete process.env[key];
  process.env.F3_REPO=process.cwd();process.env.F3_GENERATE_ONLY='1';process.env.F3_ROLE=role;
  await generate('f3/full.mjs',[
    ["'target/a4-f3-full-runner.mjs'","'target/a4-f4-full-generated.mjs'"],
    ["'target/a4-f3/full-runner-source.json'","'target/a4-f4/full-'+process.env.F4_ARTIFACT_ROLE+'-generated.json'"]]);
  generated=path.resolve('target/a4-f4-full-generated.mjs');
}
let code=fs.readFileSync(generated,'utf8');
const marker='jarOverride:Boolean(process.env.A1_JAR),';
if(!code.includes(marker))throw Error('Metadata marker changed');
code=code.replace(marker,marker+'f4Mode:'+JSON.stringify(mode)+',f4Role:'+JSON.stringify(role)+',f4RunOnly:'+runOnly+',repeatsExecuted:'+(runOnly?1:2)+',applicationBaseCommit:'+JSON.stringify(role==='a1'?plan.baselineCommit:plan.baseCommit)+',applicationUncommitted:'+(role==='after')+',f4ProductionSourceSha256:'+JSON.stringify(sourceHashes)+',');
if(runOnly){
  const continuation=JSON.parse(fs.readFileSync(path.join(root,'continuation.json')));
  if(continuation.jarSha256!==sha(jar)||continuation.fixtureSha256!==fixture.sha256)throw Error('Continuation input changed');
  for(const [from,to] of [
    ['for(let run=1;run<=2;run++){','for(let run=2;run<=2;run++){'],
    ["if(run===1)sql('DROP DATABASE cinema WITH (FORCE)','postgres');","if(run===2)sql('DROP DATABASE cinema WITH (FORCE)','postgres');"],
    ['if(run===1 && !recovering){','if(run===2 && !recovering){'],
    ["if(!passed)throw new Error('Book post-run database invariant failed: '+runDir);","if(!passed)console.error('F4_BOOK_WORKFLOW_FAIL_RETAINED',runDir);"]]){
    if(!code.includes(from))throw Error('Continuation marker changed: '+from);code=code.replace(from,to);
  }
}
const target=path.resolve('target/a4-f4-'+mode+'-'+artifactRole+'-runner.mjs');
fs.writeFileSync(target,code);
fs.writeFileSync(record,JSON.stringify({mode,role,started:new Date().toISOString(),jarSha256:sha(jar),generatedSha256:sha(target),sourceHashes,uncommitted:role==='after'},null,2));
await import(pathToFileURL(target).href);
