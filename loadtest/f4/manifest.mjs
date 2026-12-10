// Hash the reviewable local evidence after audits; recordings stay local separately.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
const repo=process.cwd(),root=path.resolve('target/a4-f4'),files=new Set();
function add(file){files.add(path.resolve(file));}
function tree(dir){for(const ent of fs.readdirSync(dir,{withFileTypes:true})){const f=path.join(dir,ent.name);if(ent.isDirectory())tree(f);else add(f);}}
for(const ent of fs.readdirSync(root,{withFileTypes:true})){
  if(ent.isFile()&&/\.(json|md|mjs|log|jar|sql)$/.test(ent.name)&&ent.name!=='manifest.json')add(path.join(root,ent.name));
}
for(const dir of ['before-gate','after-gate','a1-gate','export-before','export-after'])tree(path.join(root,dir));
const phases=['diagnostic-before','diagnostic-after','full-a1','full-after'];
if(fs.existsSync(path.join(root,'continuation.json')))phases.push('full-after-r2');
for(const phase of phases){
  const log=fs.readFileSync(path.join(root,phase+'.log'),'utf8');
  const match=log.match(/^OUTPUT (.+)$/m);if(!match)throw Error('Missing phase output: '+phase);
  tree(match[1].trim());
}
tree('loadtest/f4');
for(const name of fs.readdirSync('target'))if(/^a4-f4.*\.mjs$/.test(name))add(path.join('target',name));
add('target/a4-f3/input-snapshot.sql');
tree('target/a4-f3/full-evidence/historical-reference');
for(const f of ['src/main/java/vn/edu/uet/cinema/persistence/booking/JpaBookingRepository.java',
  'src/test/java/vn/edu/uet/cinema/persistence/booking/BookingPersistenceTest.java',
  'src/test/java/vn/edu/uet/cinema/persistence/booking/JpaBookingRepositoryTest.java',
  'docs/phase-2/A-toi-uu-ghe/minh-chung/2026-12-04-A4-F4-race-precheck.md',
  'docs/phase-2/A-toi-uu-ghe/minh-chung/2026-12-04-A4-F4-so-lieu.json'])add(f);
const entries=[];
for(const f of [...files].sort()){
  if(/tokens-[^/\\]+\.json$/.test(f))throw Error('Unremoved authentication token file');
  entries.push({file:path.relative(repo,f).replaceAll('\\','/'),bytes:fs.statSync(f).size,
    sha256:crypto.createHash('sha256').update(fs.readFileSync(f)).digest('hex')});
}
fs.writeFileSync(path.join(root,'manifest.json'),JSON.stringify({created:new Date().toISOString(),recordings:'Separate local JFR; exported events and raw benchmark evidence included',files:entries},null,2));
console.log('MANIFEST',entries.length,'files');
