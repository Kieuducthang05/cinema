// Freeze matched input and the protocol before collecting F4 measurements.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {execFileSync} from 'node:child_process';
const root=path.resolve('target/a4-f4');
fs.mkdirSync(root,{recursive:true});
const sha=b=>crypto.createHash('sha256').update(b).digest('hex');
const dest=path.join(root,'input-snapshot.sql');
if(fs.existsSync(dest))throw Error('Preserve existing F4 fixture');
const original=fs.readFileSync('target/a4-f3/input-snapshot.sql');
let inside=false,count=0,min=null;
const shiftDays=7;
const lines=original.toString().split(/(?<=\n)/).map(line=>{
  if(line.startsWith('COPY public.showtime (')){inside=true;return line;}
  if(inside&&line.trim()==='\\.'){inside=false;return line;}
  if(!inside)return line;
  const eol=line.endsWith('\r\n')?'\r\n':'\n';
  const fields=line.trimEnd().split('\t');
  if(fields.length!==9)throw Error('Unexpected fixture columns');
  for(const col of [3,4]){
    const parsed=new Date(fields[col].replace(' ','T').replace(/\+00$/,'+00:00'));
    if(!Number.isFinite(parsed.getTime()))throw Error('Invalid fixture timestamp');
    const shifted=new Date(parsed.getTime()+shiftDays*86400000);
    fields[col]=shifted.toISOString().replace('T',' ').replace('.000Z','+00');
    if(col===3)min=min===null?shifted.getTime():Math.min(min,shifted.getTime());
  }
  count++;return fields.join('\t')+eol;
});
if(count!==4500||inside||min<=Date.now()+86400000)throw Error('Fixture must retain 4500 future showtimes');
fs.writeFileSync(dest,lines.join(''));
const git=(...args)=>execFileSync('git',args,{encoding:'utf8',windowsHide:true}).trim();
const plan={measurement:'A4-F4',created:new Date().toISOString(),baseCommit:git('rev-parse','HEAD'),
  baselineCommit:'17e6b66ad0bda127113173d917faa91c47b98abc',uncommitted:true,
  fixture:{sourceSha256:sha(original),sha256:sha(fs.readFileSync(dest)),shiftDays,changedRows:count,
    changedColumns:['starts_at','ends_at'],minimumStart:new Date(min).toISOString()},
  diagnostic:{scenarios:['race','contention'],repeats:2,warmupRate:50,rate:100,durationSeconds:60,agent:true,jfr:true},
  full:{scenarios:['browse','contention','race','book'],repeats:2,mandatoryRates:[50,100],maxRate:800,durationSeconds:60,agent:false,jfr:false},
  historicalThresholdsUnchanged:true,hikariMax:10,durability:['fsync=on','synchronous_commit=on','full_page_writes=on'],
  decision:'Diagnose F3 race first; trial a narrow occupied-seat precheck only with regression tests. Retain every failed/overload result. No commit or push.'};
fs.writeFileSync(path.join(root,'plan.json'),JSON.stringify(plan,null,2));
console.log(JSON.stringify(plan,null,2));
