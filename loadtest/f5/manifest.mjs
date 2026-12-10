import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
const repo=process.cwd(),root=path.resolve('target/a4-f5'),files=[];
function tree(dir){
  if(!fs.existsSync(dir))return;
  for(const entry of fs.readdirSync(dir,{withFileTypes:true})){
    const file=path.join(dir,entry.name);
    if(entry.isDirectory())tree(file);
    else if(entry.isFile()&&file!==path.join(root,'manifest.json'))files.push(file);
  }
}
for(const dir of ['target/a4-f5','loadtest/results/f5','loadtest/f5','loadtest/k6','loadtest/f2',
  'target/a4-f4/a1-gate','target/a4-f4/after-gate'])tree(path.resolve(dir));
const historic='target/a4-f3/full-evidence/historical-reference';
tree(path.resolve(fs.existsSync(historic)?historic:'target/a4-f3/evidence/full/historical-reference'));
for(const file of ['loadtest/a1-baseline.mjs','target/a4-f3/input-snapshot.sql','target/a4-f4/a1-build.json','target/a4-f4/after-build.json',
  'docs/phase-2/04-theo-doi-nghiem-thu.md','docs/phase-2/06-bien-ban-ban-giao.md',
  'docs/phase-2/A-toi-uu-ghe/README.md','docs/phase-2/A-toi-uu-ghe/ke-hoach.md',
  'docs/phase-2/A-toi-uu-ghe/bao-cao-thuc-hien.md','docs/phase-2/A-toi-uu-ghe/minh-chung/README.md',
  'docs/phase-2/A-toi-uu-ghe/minh-chung/2026-12-02-A4-bien-ban.md',
  'src/main/resources/application-benchmark.yml','src/test/java/vn/edu/uet/cinema/api/BenchmarkReadinessTest.java',
  'pom.xml','mvnw','mvnw.cmd','.mvn/wrapper/maven-wrapper.properties']){
  if(fs.existsSync(file))files.push(path.resolve(file));
}
const evidenceDir='docs/phase-2/A-toi-uu-ghe/minh-chung';
for(const name of fs.readdirSync(evidenceDir))if(/-A4-F5-.*\.(md|json)$/.test(name))files.push(path.resolve(evidenceDir,name));
const entries=[];
for(const file of [...new Set(files)].sort()){
  const hash=crypto.createHash('sha256');for await(const chunk of fs.createReadStream(file))hash.update(chunk);
  entries.push({path:path.relative(repo,file).replaceAll('\\','/'),bytes:fs.statSync(file).size,sha256:hash.digest('hex')});
}
fs.writeFileSync(path.join(root,'manifest.json'),JSON.stringify({created:new Date().toISOString(),scope:'Local F5 evidence, including failed probes, raw, source, gates, tools, JAR/JFR and formal report. No upload or publication.',files:entries},null,2));
console.log('MANIFEST_FILES '+entries.length+' BYTES '+entries.reduce((n,f)=>n+f.bytes,0));
