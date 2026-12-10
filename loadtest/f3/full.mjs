// Preserve A1 warm-up/50/100 order, retaining 100 even if 50 fails.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {fileURLToPath,pathToFileURL} from 'node:url';
const repo=process.env.F3_REPO || path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../..');
const source=path.join(repo,'loadtest/a1-baseline.mjs');
let code=fs.readFileSync(source,'utf8').replace(/\r\n/g,'\n');
function replace(from,to){if(!code.includes(from))throw Error('F3 marker changed: '+from);code=code.replace(from,to);}
replace("jarOverride:Boolean(process.env.A1_JAR),","jarOverride:Boolean(process.env.A1_JAR),mandatoryCommonFirst:false,mandatoryCommonAfter50:true,inputSnapshotSha256:hash(process.env.A1_SEED_SNAPSHOT),f3Role:process.env.F3_ROLE,");
replace("await step('warmup',50,false); let held=null;","await step('warmup',50,false); let held=null;\n    const lower=await step('50',50,true);\n    const common=await step('100',100,true);");
replace('const result=await step(String(rate),rate,true);','const result=rate===50 ? lower : rate===100 ? common : await step(String(rate),rate,true);');
replace("metadata.postgresVersion=sql('SELECT version()');",`metadata.postgresVersion=sql('SELECT version()');
    metadata.durability=JSON.parse(sql("SELECT json_build_object('fsync',current_setting('fsync'),'synchronous_commit',current_setting('synchronous_commit'),'full_page_writes',current_setting('full_page_writes'),'wal_sync_method',current_setting('wal_sync_method'),'track_io_timing',current_setting('track_io_timing'))"));`);
const target=path.join(repo,'target/a4-f3-full-runner.mjs');
fs.writeFileSync(target,code);
const sha=data=>crypto.createHash('sha256').update(data).digest('hex');
fs.writeFileSync(path.join(repo,'target/a4-f3/full-runner-source.json'),JSON.stringify({baseSha256:sha(fs.readFileSync(source)),generatedSha256:sha(code),commonFirst:false,mandatoryCommonAfter50:true,reason:'Always retain 100 even if 50 fails; preserve original A1 warming order for both matched versions'},null,2));
if(!process.env.F3_GENERATE_ONLY)await import(pathToFileURL(target).href);
