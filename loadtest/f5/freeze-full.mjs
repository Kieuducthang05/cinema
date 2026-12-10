import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
const root=path.resolve('target/a4-f5'),file=path.join(root,'protocol-before-full.json');
if(fs.existsSync(file))throw Error('Keep the frozen full protocol');
const sha=file=>crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const files=['loadtest/a1-baseline.mjs','loadtest/f5/runner.mjs','loadtest/f5/telemetry.mjs','loadtest/f5/audit.py','target/a4-f5/tools/f5-agent.jar','target/a4-f5/tools/f5-profile.jfc','target/a4-f5/tools/classes/cinema/f5/F5Monitor.class'];
const plan={created:new Date().toISOString(),planSha256:sha(path.join(root,'plan.json')),files:Object.fromEntries(files.map(f=>[f,sha(f)])),
  unchanged:['A1 k6 workload','warmup50/measure50/measure100 then original capacity grader to800','two repeats on fresh DB/app per repeat','pool10','durability','historical endpoint guardrails'],
  differencesFromF4:['PG wait collector uses independent JDBC connection at250ms; HTTP sampler uses separate Node process','Outside timed window after each step, require two consecutive pool-pending0/PG-nonidle0 observations; up to60 attempts then invalidate phase','Book workflow FAIL is retained, metadata finalized, and remaining planned repeat still runs'],
  collectorQuality:'Each common100 step must have at least45 independent PG sample timestamps and no gap above5s; exact coverage/gaps/missing HTTP metrics are reported. These quality checks supplement, not relax, historical performance criteria.',
  interpretation:'Drain does not reset the DB, remove writes, change traffic or erase overload failures. Both paired versions use the same new protocol. Keep historical guardrails and report the timing-history difference.'};
fs.writeFileSync(file,JSON.stringify(plan,null,2));console.log(JSON.stringify(plan,null,2));
