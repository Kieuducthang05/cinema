// Freeze a full-load fixture compatible with browse's unchanged today/tomorrow preflight.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
const root=path.resolve('target/a4-f4');
const dest=path.join(root,'input-full-snapshot.sql');
if(fs.existsSync(dest))throw Error('Preserve existing full fixture');
const original=fs.readFileSync('target/a4-f3/input-snapshot.sql');
const sha=b=>crypto.createHash('sha256').update(b).digest('hex');
const tomorrow=new Date(Date.now()+7*3600000+86400000).toISOString().slice(0,10);
let inside=false,count=0,shiftDays=null,minimum=Infinity,maximum=-Infinity;
const lines=original.toString().split(/(?<=\n)/).map(line=>{
  if(line.startsWith('COPY public.showtime (')){inside=true;return line;}
  if(inside&&line.trim()==='\\.'){inside=false;return line;}
  if(!inside)return line;
  const fields=line.trimEnd().split('\t');if(fields.length!==9)throw Error('Unexpected fixture columns');
  const start=new Date(fields[3].replace(' ','T').replace(/\+00$/,'+00:00'));
  if(shiftDays===null){
    const firstLocal=new Date(start.getTime()+7*3600000).toISOString().slice(0,10);
    shiftDays=Math.round((Date.parse(tomorrow)-Date.parse(firstLocal))/86400000);
  }
  for(const col of [3,4]){
    const t=new Date(fields[col].replace(' ','T').replace(/\+00$/,'+00:00')).getTime()+shiftDays*86400000;
    if(!Number.isFinite(t))throw Error('Invalid timestamp');
    fields[col]=new Date(t).toISOString().replace('T',' ').replace('.000Z','+00');
    if(col===3){minimum=Math.min(minimum,t);maximum=Math.max(maximum,t);}
  }
  count++;return fields.join('\t')+(line.endsWith('\r\n')?'\r\n':'\n');
});
if(count!==4500||inside||minimum<=Date.now()+6*3600000)throw Error('Need 4500 future showtimes and a six-hour run window');
if(new Date(minimum+7*3600000).toISOString().slice(0,10)!==tomorrow)throw Error('Expected tomorrow preflight');
fs.writeFileSync(dest,lines.join(''));
const plan={created:new Date().toISOString(),sourceSha256:sha(original),sha256:sha(fs.readFileSync(dest)),shiftDays,
  changedRows:count,changedColumns:['starts_at','ends_at'],minimumStart:new Date(minimum).toISOString(),maximumStart:new Date(maximum).toISOString(),
  browsePreflightDate:tomorrow,diagnosticFixtureRetained:true,workloadChanged:false,historicalThresholdsUnchanged:true,
  reason:'Before full load: unchanged browse preflight requires today/tomorrow. Use tomorrow-based fixture for both A1 and candidate; retain diagnostic +7-day fixture separately.'};
fs.writeFileSync(path.join(root,'full-fixture.json'),JSON.stringify(plan,null,2));
console.log(JSON.stringify(plan,null,2));
