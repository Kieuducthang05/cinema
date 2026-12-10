import fs from 'node:fs';
import path from 'node:path';
import {execFileSync} from 'node:child_process';
const root=path.resolve('target/a4-f5/tools');
if(fs.existsSync(path.join(root,'f5-agent.jar')))throw Error('Preserve built tools');
fs.mkdirSync(path.join(root,'classes'),{recursive:true});
for(const file of ['byte-buddy.jar','postgresql.jar','hikari.jar','slf4j.jar'])fs.copyFileSync(path.join('target/a4-f2-tools',file),path.join(root,file));
for(const name of ['Agent','Export','Calibration','Monitor']){
  let code=fs.readFileSync('loadtest/f2/F2'+name+'.java','utf8').replaceAll('cinema.f2','cinema.f5').replaceAll('F2','F5');
  if(name==='Agent'){
    code=code.replace('public String thrown;','public String thrown; public String bookingId;');
    code=code.replace('return o.getClass().getMethod(method).invoke(o);','var m=o.getClass().getMethod(method);m.trySetAccessible();return m.invoke(o);');
    code=code.replace('public static Context enter(@Advice.Argument(0) Object request){return requestStart(request);}',`public static Context enter(@Advice.Argument(0) Object request,@Advice.Argument(1) Object response){
      Context c=requestStart(request);if(c!=null)try{response.getClass().getMethod("setHeader",String.class,String.class).invoke(response,"X-F5-Request",Long.toString(c.event.requestId));}catch(Exception e){ERRORS.incrementAndGet();}return c;
    }`);
    code=code.replace('  public static void premain(',`  public static class BookingAdvice {
    @Advice.OnMethodExit(suppress=Throwable.class)
    public static void exit(@Advice.Return Object result){
      Context c=CURRENT.get();if(c!=null&&result!=null)try{c.event.bookingId=String.valueOf(call(result,"id"));}catch(Exception e){ERRORS.incrementAndGet();}
    }
  }
  public static void premain(`);
    code=code.replace('      .installOn(instrumentation);',`      .type(named("vn.edu.uet.cinema.api.booking.BookingController$BookingResponse"))
      .transform((b,t,c,m,d)->b.visit(Advice.to(BookingAdvice.class).on(named("from").and(isStatic()))))
      .installOn(instrumentation);`);
  }
  if(name==='Export'){
    code=code.replace('"sqlErrors","acquireCount"','"sqlErrors","acquireCount","bookingId","thrown"');
    code=code.replace('e.getInt("acquireCount"));','e.getInt("acquireCount"),e.getString("bookingId"),e.getString("thrown"));');
  }
  if(name==='Monitor'){
    code=code.replace('long until=System.nanoTime()', 'long interval=Long.parseLong(args[3])*1_000_000L;long until=System.nanoTime()');
    code=code.replace('50_000_000L-(System.nanoTime()-begin)','interval-(System.nanoTime()-begin)');
    code=code.replace("WHEN query ILIKE '%for share%'", "WHEN query ILIKE '%from account%for update%' THEN 'LOCK_ACCOUNT'\n           WHEN query ILIKE '%for share%'");
    code=code.replace('"f2-monitor"','"f5-monitor"');
  }
  fs.writeFileSync(path.join(root,'F5'+name+'.java'),code);
}
const jdk='C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/bin';
const cp=['byte-buddy.jar','postgresql.jar','hikari.jar','slf4j.jar'].map(f=>path.join(root,f)).join(';');
execFileSync(path.join(jdk,'javac.exe'),['-cp',cp,'-d',path.join(root,'classes'),...['Agent','Export','Calibration','Monitor'].map(n=>path.join(root,'F5'+n+'.java'))],{stdio:'inherit',windowsHide:true});
fs.writeFileSync(path.join(root,'MANIFEST.MF'),'Premain-Class: cinema.f5.F5Agent\nClass-Path: byte-buddy.jar\n\n');
execFileSync(path.join(jdk,'jar.exe'),['cfm',path.join(root,'f5-agent.jar'),path.join(root,'MANIFEST.MF'),'-C',path.join(root,'classes'),'.'],{stdio:'inherit',windowsHide:true});
fs.writeFileSync(path.join(root,'f5-profile.jfc'),fs.readFileSync('target/a4-f2-tools/f2-profile.jfc','utf8').replaceAll('cinema.f2','cinema.f5'));
console.log('BUILT F5 tools');
