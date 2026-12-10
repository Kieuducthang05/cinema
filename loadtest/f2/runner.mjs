// F2 diagnostic wrapper: leaves the A1/F1 runner and application binary unchanged.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {fileURLToPath,pathToFileURL} from 'node:url';
const repo=process.env.F2_REPO || path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../..');
const base=path.join(repo,'loadtest/a1-baseline.mjs');
let code=fs.readFileSync(base,'utf8').replace(/\r\n/g,'\n');
const replacements=[];
function replace(from,to){if(!code.includes(from))throw Error('F2 base marker changed: '+from);code=code.replace(from,to);replacements.push(from);}
replace("'-Xmx1536m',","'-Xmx1536m', ...(process.env.F2_AGENT ? ['-javaagent:'+process.env.F2_AGENT] : []),");
replace('maxsize=64m','maxsize=256m');
replace("'tomcat.threads.busy','jvm.gc.pause'","'hikaricp.connections.usage','hikaricp.connections.idle','hikaricp.connections.max','hikaricp.connections.timeout','tomcat.threads.busy','jvm.gc.pause'");
replace('return dest;',`// Same identifying header in both modes; only phase:load requests are traced.
  const summaryFile=path.join(dest,'lib/summary.js');
  write(summaryFile,fs.readFileSync(summaryFile,'utf8').replace("{ tags: { phase: 'load' } }", "{ tags: { phase: 'load' }, headers: { 'X-F2-Phase': 'load' } }"));
  for(const name of ['book.js','lib/contention.js']){
    const file=path.join(dest,name);write(file,fs.readFileSync(file,'utf8').replaceAll('Authorization:',"'X-F2-Phase': 'load', Authorization:"));
  }
  return dest;`);
replace('const state={done:false}; let sampler,before;',`const state={done:false}; let sampler,before,waitMonitor;
    if(measured){
      const tools=path.resolve('target/a4-f2-tools');
      waitMonitor=launch(path.join(process.env.JAVA_HOME,'bin/java.exe'),[
        '-XX:ActiveProcessorCount=1','-Xms32m','-Xmx96m','-cp',tools+'/classes;'+tools+'/postgresql.jar',
        'cinema.f2.F2Monitor',path.join(dest,'waits.csv'),path.join(dest,'monitor.stop'),String(duration+120)],
        path.join(dest,'monitor.log'),{...process.env,DB_URL:'jdbc:postgresql://127.0.0.1:15472/cinema',DB_PASSWORD:password},64);
      await pause(800);
      if(waitMonitor.exitCode!==null)throw Error('F2 monitor did not start');
    }`);
replace('try {await runK6(name,dest,env,scripts);} finally {state.done=true;if(sampler)await sampler;}',`const window={started:new Date().toISOString()};
    try {await runK6(name,dest,env,scripts);} finally {
      window.finished=new Date().toISOString();write(path.join(dest,'window.json'),window);
      state.done=true;if(sampler)await sampler;
      if(waitMonitor){write(path.join(dest,'monitor.stop'),'stop');if(await waitMonitor.completion!==0)throw Error('F2 monitor failed');}
    }`);
replace("jarOverride:Boolean(process.env.A1_JAR),","jarOverride:Boolean(process.env.A1_JAR),f2Mode:process.env.F2_MODE,waitSamplingMs:50,f2Agent:Boolean(process.env.F2_AGENT),f2WrapperSha256:process.env.F2_WRAPPER_SHA256,f2AgentSha256:process.env.F2_AGENT_SHA256,inputSnapshotSha256:hash(process.env.A1_SEED_SNAPSHOT),");
const target=path.join(repo,'target/a4-f2-runner.mjs');
fs.writeFileSync(target,code);
const hash=s=>crypto.createHash('sha256').update(s).digest('hex');
process.env.F2_WRAPPER_SHA256=hash(fs.readFileSync(fileURLToPath(import.meta.url)));
process.env.F2_AGENT_SHA256=process.env.F2_AGENT ? hash(fs.readFileSync(process.env.F2_AGENT)) : '';
fs.writeFileSync(path.join(repo,'target/a4-f2-tools/generated-runner.json'),JSON.stringify({baseSha256:hash(fs.readFileSync(base)),generatedSha256:hash(code),replacements:replacements.length},null,2));
if(!process.env.F2_GENERATE_ONLY)await import(pathToFileURL(target).href);
