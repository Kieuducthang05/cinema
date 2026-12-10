package cinema.f2;
import java.sql.*;
import java.nio.file.*;
import java.io.*;
import java.time.*;
import java.util.*;
/** One independent JDBC connection, 20Hz; no application SQL or values are logged. */
public class F2Monitor {
  static String q(Object v){return "\""+String.valueOf(v==null?"":v).replace("\"","\"\"")+"\"";}
  static final String SQL="""
    SELECT to_char(clock_timestamp() AT TIME ZONE 'UTC','YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"'),
      pid,state,coalesce(wait_event_type,''),coalesce(wait_event,''),coalesce(query_id,0),
      CASE WHEN query ILIKE 'insert into booked_seat%' THEN 'INSERT_SEAT'
           WHEN query ILIKE 'insert into booking%' THEN 'INSERT_BOOKING'
           WHEN query ILIKE 'select s.seat_id from booked_seat%' THEN 'CONFLICT_READ'
           WHEN query ILIKE 'commit%' THEN 'COMMIT' WHEN query ILIKE 'rollback%' THEN 'ROLLBACK'
           WHEN query ILIKE '%for share%' OR query ILIKE '%for key share%' OR query ILIKE '%for update%' THEN 'LOCK_SHOWTIME'
           WHEN query ILIKE 'delete from booking%' THEN 'DELETE_BOOKING'
           WHEN query ILIKE 'update booking%' THEN 'UPDATE_BOOKING' ELSE 'OTHER' END,
      query_start,xact_start,
      CASE WHEN wait_event_type='Lock' THEN pg_blocking_pids(pid) ELSE '{}'::integer[] END
    FROM pg_stat_activity WHERE datname='cinema' AND backend_type='client backend'
      AND application_name='PostgreSQL JDBC Driver' AND pid<>pg_backend_pid()
    """;
  public static void main(String[] args)throws Exception{
    Path stop=Path.of(args[1]);long until=System.nanoTime()+Long.parseLong(args[2])*1_000_000_000L;
    var properties=new Properties();properties.setProperty("user","cinema");properties.setProperty("password",System.getenv("DB_PASSWORD"));properties.setProperty("ApplicationName","f2-monitor");
    try(var connection=DriverManager.getConnection(System.getenv("DB_URL"),properties);
        var out=new PrintWriter(Files.newBufferedWriter(Path.of(args[0])))){
      out.println("clientBefore,clientAfter,stamp,pid,state,wait_type,wait_event,query_id,operation,query_start,xact_start,blockers");
      while(System.nanoTime()<until&&!Files.exists(stop)){
        long begin=System.nanoTime();String before=Instant.now().toString();List<List<String>> rows=new ArrayList<>();
        try(var s=connection.createStatement();var rs=s.executeQuery(SQL)){
          while(rs.next()){List<String> row=new ArrayList<>();for(int i=1;i<=10;i++)row.add(rs.getString(i));rows.add(row);}
        }
        String after=Instant.now().toString();
        for(var row:rows){row.addFirst(after);row.addFirst(before);out.println(String.join(",",row.stream().map(F2Monitor::q).toList()));}
        out.flush();long remaining=50_000_000L-(System.nanoTime()-begin);
        if(remaining>0)Thread.sleep(Duration.ofNanos(remaining));
      }
    }
  }
}
