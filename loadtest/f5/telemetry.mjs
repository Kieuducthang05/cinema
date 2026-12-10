// Independent process: no synchronous docker exec and no application-pool dependency for PG waits.
import fs from 'node:fs';
import os from 'node:os';
const [output,stop,base,seconds]=process.argv.slice(2);
const stream=fs.createWriteStream(output,{flags:'wx'});
const names=['hikaricp.connections.active','hikaricp.connections.pending','hikaricp.connections.acquire',
  'hikaricp.connections.usage','hikaricp.connections.timeout','tomcat.threads.busy','jvm.gc.pause',
  'process.cpu.usage','system.cpu.usage'];
const until=Date.now()+Number(seconds)*1000;
let previous=Date.now();
while(Date.now()<until&&!fs.existsSync(stop)){
  const started=Date.now(),row={t:new Date(started).toISOString(),gapMs:started-previous,freeMemory:os.freemem(),metrics:{}};
  previous=started;
  await Promise.all(names.map(async name=>{
    try{
      const response=await fetch(base+'/actuator/metrics/'+name,{headers:{Authorization:'Bearer '+process.env.F5_METRIC_TOKEN},signal:AbortSignal.timeout(1500)});
      if(!response.ok)throw Error('HTTP '+response.status);
      const data=await response.json();row.metrics[name]=Object.fromEntries(data.measurements.map(m=>[m.statistic,m.value]));
    }catch(error){row.metrics[name]={missing:true,error:error.name};}
  }));
  row.elapsedMs=Date.now()-started;
  stream.write(JSON.stringify(row)+'\n');
  await new Promise(r=>setTimeout(r,Math.max(0,1000-(Date.now()-started))));
}
stream.end();
await new Promise(r=>stream.on('finish',r));
