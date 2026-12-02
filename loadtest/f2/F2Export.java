package cinema.f2;
import java.nio.file.*;
import java.io.*;
import jdk.jfr.consumer.*;
import java.time.*;
import java.util.*;
public class F2Export {
  static String quote(Object v){return "\""+String.valueOf(v==null?"":v).replace("\"","\"\"")+"\"";}
  static void row(PrintWriter out,Object... values){out.println(String.join(",",Arrays.stream(values).map(F2Export::quote).toList()));}
  public static void main(String[] args)throws Exception{
    Path dest=Path.of(args[1]);Files.createDirectories(dest);
    try(var requests=new PrintWriter(Files.newBufferedWriter(dest.resolve("requests.csv")));
        var spans=new PrintWriter(Files.newBufferedWriter(dest.resolve("spans.csv")));
        var nativeEvents=new PrintWriter(Files.newBufferedWriter(dest.resolve("jfr-events.csv")));
        var stacks=new PrintWriter(Files.newBufferedWriter(dest.resolve("stacks.csv")))){
      row(requests,"start","end","thread","id","endpoint","status","ms","acquireMs","sqlMs","commitMs","rollbackMs","sqlCount","sqlErrors","acquireCount");
      row(spans,"start","end","thread","id","endpoint","kind","operation","sqlState","backendPid","ms");
      row(nativeEvents,"start","end","thread","type","ms","stack");
      row(stacks,"id","stack");Map<String,String> dictionary=new LinkedHashMap<>();
      long count=0;
      try(var input=new RecordingFile(Path.of(args[0]))){
        while(input.hasMoreEvents()){
          var e=input.readEvent();String type=e.getEventType().getName();
          long thread=e.getThread()==null?0:e.getThread().getJavaThreadId();
          if(type.equals("cinema.f2.Request"))
            row(requests,e.getStartTime(),e.getEndTime(),thread,e.getLong("requestId"),e.getString("endpoint"),e.getInt("status"),e.getLong("elapsedNanos")/1e6,
                e.getLong("acquireNanos")/1e6,e.getLong("sqlNanos")/1e6,e.getLong("commitNanos")/1e6,e.getLong("rollbackNanos")/1e6,
                e.getInt("sqlCount"),e.getInt("sqlErrors"),e.getInt("acquireCount"));
          else if(type.equals("cinema.f2.Span"))
            row(spans,e.getStartTime(),e.getEndTime(),thread,e.getLong("requestId"),e.getString("endpoint"),e.getString("kind"),e.getString("operation"),e.getString("sqlState"),e.getInt("backendPid"),e.getLong("elapsedNanos")/1e6);
          else if(Set.of("jdk.SocketRead","jdk.ThreadPark","jdk.JavaMonitorEnter","jdk.FileWrite","jdk.ExecutionSample","jdk.GCPhasePause").contains(type)){
            var stack=e.getStackTrace();String frames=stack==null?"":String.join(";",stack.getFrames().stream().limit(48)
              .map(f->f.getMethod().getType().getName()+"."+f.getMethod().getName()).toList());
            if(type.equals("jdk.ExecutionSample")&&e.hasField("sampledThread"))thread=e.getThread("sampledThread").getJavaThreadId();
            String key=dictionary.get(frames);
            if(key==null){key="@"+dictionary.size();dictionary.put(frames,key);row(stacks,key,frames);}
            row(nativeEvents,e.getStartTime(),e.getEndTime(),thread,type,e.getDuration().toNanos()/1e6,key);
          }
          count++;
        }
      }
      System.out.println("EXPORTED "+count+" events from "+args[0]);
    }
  }
}
