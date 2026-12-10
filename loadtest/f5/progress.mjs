// Lightweight read-only observer, avoiding a new shell process for every load-status check.
import fs from 'node:fs';
import path from 'node:path';
const root=path.resolve('target/a4-f5'),seen=new Map();
const finalPhase=process.env.F5_FINAL_PHASE||'full-after';
const phases=[...new Set(['full-a1','full-f4','full-before','full-after',finalPhase])];
let last=Date.now(),latest='waiting for phase output';
process.stdin.on('data',data=>{if(data.toString().trim()==='stop')process.exit(0);});
for(const name of phases){
  const file=path.join(root,name+'.log');
  if(fs.existsSync(file)){
    const body=fs.readFileSync(file,'utf8');seen.set(file,Buffer.byteLength(body));
    for(const line of body.trim().split(/\r?\n/).slice(-2)){console.log(name+' '+line);latest=name+' '+line;}
  }
}
setInterval(()=>{
  if(fs.existsSync(path.join(root,'observer.stop'))){console.log('OBSERVER_STOPPED');process.exit(0);}
  for(const name of phases){
    const file=path.join(root,name+'.log');if(!fs.existsSync(file))continue;
    const start=seen.get(file)||0,size=fs.statSync(file).size;if(size===start)continue;
    const fd=fs.openSync(file,'r'),buffer=Buffer.alloc(size-start);fs.readSync(fd,buffer,0,buffer.length,start);fs.closeSync(fd);seen.set(file,size);
    for(const line of buffer.toString().split(/\r?\n/)){
      if(/START |RESULT |BOOK_DB |COMPLETE |Error|FAIL/.test(line)){console.log(name+' '+line);latest=name+' '+line;last=Date.now();}
    }
  }
  if(Date.now()-last>40000){console.log('IN_PROGRESS '+latest);last=Date.now();}
  if(fs.existsSync(path.join(root,finalPhase+'-analysis.json'))){console.log('FINAL_ANALYSIS_READY');process.exit(0);}
},1000);
