// Mandatory common-load point, followed by the unchanged capacity grading rules.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {fileURLToPath,pathToFileURL} from 'node:url';
const repo=process.env.F3_REPO || path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../..');
const source=path.join(repo,'loadtest/a1-baseline.mjs');
let code=fs.readFileSync(source,'utf8').replace(/\r\n/g,'\n');
function replace(from,to){if(!code.includes(from))throw Error('F3 marker changed: '+from);code=code.replace(from,to);}
replace("jarOverride:Boolean(process.env.A1_JAR),","jarOverride:Boolean(process.env.A1_JAR),mandatoryCommonFirst:true,inputSnapshotSha256:hash(process.env.A1_SEED_SNAPSHOT),f3Role:process.env.F3_ROLE,");
replace("await step('warmup',50,false); let held=null;","await step('warmup',50,false); let held=null;\n    const common=await step('100',100,true);");
replace('const result=await step(String(rate),rate,true);','const result=rate===100 ? common : await step(String(rate),rate,true);');
const target=path.join(repo,'target/a4-f3-full-runner.mjs');
fs.writeFileSync(target,code);
const sha=data=>crypto.createHash('sha256').update(data).digest('hex');
fs.writeFileSync(path.join(repo,'target/a4-f3/full-runner-source.json'),JSON.stringify({baseSha256:sha(fs.readFileSync(source)),generatedSha256:sha(code),commonFirst:true,reason:'Always retain 100 even if a lower adaptive step fails; same ordering for matched A1/F3'},null,2));
if(!process.env.F3_GENERATE_ONLY)await import(pathToFileURL(target).href);
