import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {execFileSync} from 'node:child_process';
const root=path.resolve('target/a4-f5');
fs.mkdirSync(root,{recursive:true});
if(fs.existsSync(path.join(root,'plan.json')))throw Error('Preserve the existing F5 protocol');
const sha=b=>crypto.createHash('sha256').update(b).digest('hex');
const original=fs.readFileSync('target/a4-f3/input-snapshot.sql');
const tomorrow=new Date(Date.now()+7*3600000+86400000).toISOString().slice(0,10);
let inside=false,count=0,shiftDays=null,minimum=Infinity;
const snapshot=original.toString().split(/(?<=\n)/).map(line=>{
  if(line.startsWith('COPY public.showtime (')){inside=true;return line;}
  if(inside&&line.trim()==='\\.'){inside=false;return line;}
  if(!inside)return line;
  const fields=line.trimEnd().split('\t');
  if(fields.length!==9)throw Error('Unexpected showtime columns');
  if(shiftDays===null){
    const first=new Date(new Date(fields[3].replace(' ','T').replace(/\+00$/,'+00:00')).getTime()+7*3600000).toISOString().slice(0,10);
    shiftDays=Math.round((Date.parse(tomorrow)-Date.parse(first))/86400000);
  }
  for(const col of [3,4]){
    const t=new Date(fields[col].replace(' ','T').replace(/\+00$/,'+00:00')).getTime()+shiftDays*86400000;
    fields[col]=new Date(t).toISOString().replace('T',' ').replace('.000Z','+00');
    if(col===3)minimum=Math.min(minimum,t);
  }
  count++;return fields.join('\t')+(line.endsWith('\r\n')?'\r\n':'\n');
}).join('');
if(count!==4500||inside||minimum<Date.now()+6*3600000)throw Error('Fixture is not safe for a full run');
fs.writeFileSync(path.join(root,'input-snapshot.sql'),snapshot);
const git=(...args)=>execFileSync('git',args,{encoding:'utf8',windowsHide:true}).trim();
const plan={measurement:'A4-F5',created:new Date().toISOString(),baseCommit:git('rev-parse','HEAD'),
  baselineCommit:'17e6b66ad0bda127113173d917faa91c47b98abc',uncommitted:true,
  fixture:{sourceSha256:sha(original),sha256:sha(snapshot),shiftDays,changedRows:count,changedColumns:['starts_at','ends_at'],minimumStart:new Date(minimum).toISOString(),browseDate:tomorrow},
  invariants:{hikariMax:10,fsync:'on',synchronous_commit:'on',full_page_writes:'on',historicalThresholdsUnchanged:true},
  focus:{repeats:2,warmup:50,rates:[50,100],durationSeconds:60,agent:true,jfr:true},
  full:{repeats:2,scenarios:['browse','contention','race','book'],warmup:50,rates:[50,100],maxRate:800,durationSeconds:60,agent:false,jfr:false},
  acceptance:{layoutReductionPercent:90,conflictRowReductionPercent:80,p95Multiplier:1.1,requireBothRuns:true,requireBaselineCommonLoad:true,requireFinishedPhases:true},
  variants:{a1:'Verified historical A1 JAR/schema V9',f4:'Verified F4 JAR/schema V9; no C',before:'Current source before F5, V10, benchmark profile',after:'Candidate after diagnosis, V10, benchmark profile'},
  integratedFixture:'Restore the same V9 fixture, migrate normally to V10, mark loadtest accounts verified before load; record schema/data adaptation separately. C rate/quota disabled only for performance; verification/account locking remain.',
  decision:'Retain every failure and overload step. Independent JDBC wait collector and separate HTTP sampler; timestamps and missing samples explicit. Diagnose fresh versus full-history load before choosing code changes. No commit/push; owner acceptance separate.'};
fs.writeFileSync(path.join(root,'plan.json'),JSON.stringify(plan,null,2));
for(const role of ['a1','f4']){
  const source=role==='a1'?'target/a4-f4/a1.jar':'target/a4-f4/after.jar';
  fs.copyFileSync(source,path.join(root,role+'.jar'));
  fs.writeFileSync(path.join(root,role+'-build.json'),JSON.stringify({source,jarSha256:sha(fs.readFileSync(source)),historicalVerifiedBuild:true},null,2));
}
console.log(JSON.stringify(plan,null,2));
