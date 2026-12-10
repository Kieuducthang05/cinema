package cinema.f2;

import java.lang.instrument.Instrumentation;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import jdk.jfr.*;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import static net.bytebuddy.matcher.ElementMatchers.*;

/** Diagnostic agent only. No SQL parameters, account data, tokens or raw URLs are recorded. */
public class F2Agent {
  public static final AtomicLong IDS=new AtomicLong();
  public static final AtomicLong ERRORS=new AtomicLong();
  public static final ThreadLocal<Context> CURRENT=new ThreadLocal<>();
  public static final Map<Object,Span> LOANS=Collections.synchronizedMap(new IdentityHashMap<>());
  public static final Map<String,String> SQL_KINDS=new ConcurrentHashMap<>();
  @Name("cinema.f2.Request") @Label("F2 HTTP request") @StackTrace(false)
  public static class Request extends Event {
    public long requestId; public String endpoint; public int status;
    public long elapsedNanos,acquireNanos,sqlNanos,commitNanos,rollbackNanos;
    public int sqlCount,sqlErrors,acquireCount; public String thrown;
  }
  @Name("cinema.f2.Span") @Label("F2 JDBC span") @StackTrace(false)
  public static class Span extends Event {
    public long requestId; public String endpoint,kind,operation,sqlState;
    public long elapsedNanos,startedNanos; public int backendPid;
  }
  public static class Context {
    public Request event=new Request(); public long started=System.nanoTime();
    public Context(String endpoint){event.requestId=IDS.incrementAndGet();event.endpoint=endpoint;event.begin();}
  }
  public static Object call(Object o,String method) throws Exception {
    return o.getClass().getMethod(method).invoke(o);
  }
  public static int pid(Object connection) {
    try {
      Class<?> api=Class.forName("org.postgresql.PGConnection",false,connection.getClass().getClassLoader());
      return (int)api.getMethod("getBackendPID").invoke(connection);
    }catch(Exception ignored){return 0;}
  }
  public static String endpoint(Object request) throws Exception {
    Object phase=request.getClass().getMethod("getHeader",String.class).invoke(request,"X-F2-Phase");
    if(!"load".equals(phase))return null;
    String uri=(String)call(request,"getRequestURI"),method=(String)call(request,"getMethod");
    if(uri.equals("/api/bookings") && method.equals("POST"))return "hold";
    if(uri.startsWith("/api/bookings/") && uri.endsWith("/payment"))return "payment";
    if(uri.startsWith("/api/bookings/") && method.equals("DELETE"))return "abandon";
    if(uri.equals("/api/showtimes"))return "showtimes";
    if(uri.startsWith("/api/showtimes/") && uri.endsWith("/seats"))return "seatmap";
    return null;
  }
  public static Context requestStart(Object request) {
    if(CURRENT.get()!=null)return null;
    try {String name=endpoint(request);if(name==null)return null;Context c=new Context(name);CURRENT.set(c);return c;}
    catch(Exception e){ERRORS.incrementAndGet();return null;}
  }
  public static void requestEnd(Context c,Object response,Throwable thrown) {
    if(c==null)return;
    try {c.event.status=(int)call(response,"getStatus");c.event.thrown=thrown==null?"":thrown.getClass().getName();
      c.event.elapsedNanos=System.nanoTime()-c.started;c.event.end();c.event.commit();}
    catch(Exception e){ERRORS.incrementAndGet();}finally{CURRENT.remove();}
  }
  public static Span span(String kind,String operation,int backend) {
    Context c=CURRENT.get();if(c==null)return null;
    Span s=new Span();s.requestId=c.event.requestId;s.endpoint=c.event.endpoint;s.kind=kind;
    s.operation=operation;s.backendPid=backend;s.startedNanos=System.nanoTime();s.begin();return s;
  }
  public static void end(Span s,Throwable failure) {
    if(s==null)return;
    s.elapsedNanos=System.nanoTime()-s.startedNanos;s.sqlState="";
    for(Throwable t=failure;t!=null;t=t.getCause())if(t instanceof SQLException q){s.sqlState=q.getSQLState();break;}
    Context c=CURRENT.get();
    if(c!=null && c.event.requestId==s.requestId){
      switch(s.kind){
        case "Acquire" -> {c.event.acquireNanos+=s.elapsedNanos;c.event.acquireCount++;}
        case "SQL" -> {c.event.sqlNanos+=s.elapsedNanos;c.event.sqlCount++;if(failure!=null)c.event.sqlErrors++;}
        case "Commit" -> c.event.commitNanos+=s.elapsedNanos;
        case "Rollback" -> c.event.rollbackNanos+=s.elapsedNanos;
      }
    }
    s.end();s.commit();
  }
  public static String operation(Object cached) {
    try {
      Object query=cached.getClass().getField("query").get(cached);
      Class<?> api=Class.forName("org.postgresql.core.Query",false,query.getClass().getClassLoader());
      String sql=(String)api.getMethod("getNativeSql").invoke(query);
      return SQL_KINDS.computeIfAbsent(sql,F2Agent::classify);
    }catch(Exception e){ERRORS.incrementAndGet();return "UNKNOWN";}
  }
  public static String classify(String sql) {
    String q=sql.toLowerCase(Locale.ROOT).replaceAll("\\s+"," ").trim();
    if(q.startsWith("insert into booked_seat"))return "INSERT_SEAT";
    if(q.startsWith("insert into booking"))return "INSERT_BOOKING";
    if(q.startsWith("delete from booking")&&q.contains("expires_at"))return "DELETE_LAPSED";
    if(q.startsWith("delete from booking"))return "DELETE_BOOKING";
    if(q.startsWith("update booking"))return "UPDATE_BOOKING";
    if(q.startsWith("select s.seat_id from booked_seat"))return "CONFLICT_READ";
    if(q.contains("for share")||q.contains("for key share")||q.contains("for update"))return "LOCK_SHOWTIME";
    if(q.contains(" from booking "))return "SELECT_BOOKING";
    if(q.contains(" from showtime "))return "SELECT_SHOWTIME";
    if(q.contains(" from seat "))return "SELECT_LAYOUT";
    if(q.contains(" from booked_seat "))return "SELECT_BOOKED_SEAT";
    return q.startsWith("select")?"SELECT_OTHER":"OTHER";
  }
  public static class HttpAdvice {
    @Advice.OnMethodEnter(suppress=Throwable.class)
    public static Context enter(@Advice.Argument(0) Object request){return requestStart(request);}
    @Advice.OnMethodExit(onThrowable=Throwable.class,suppress=Throwable.class)
    public static void exit(@Advice.Enter Context c,@Advice.Argument(1) Object response,@Advice.Thrown Throwable t){requestEnd(c,response,t);}
  }
  public static class AcquireAdvice {
    @Advice.OnMethodEnter(suppress=Throwable.class) public static Span enter(){return span("Acquire","getConnection",0);}
    @Advice.OnMethodExit(onThrowable=Throwable.class,suppress=Throwable.class)
    public static void exit(@Advice.Enter Span s,@Advice.Return Object connection,@Advice.Thrown Throwable t){
      end(s,t);if(s!=null&&t==null&&connection!=null){Span loan=span("Usage","checkout-to-close",0);LOANS.put(connection,loan);}
    }
  }
  public static class CloseAdvice {
    @Advice.OnMethodExit(onThrowable=Throwable.class,suppress=Throwable.class)
    public static void exit(@Advice.This Object connection,@Advice.Thrown Throwable t){end(LOANS.remove(connection),t);}
  }
  public static class SqlAdvice {
    @Advice.OnMethodEnter(suppress=Throwable.class)
    public static Span enter(@Advice.Argument(0) Object query,@Advice.FieldValue("connection") Object connection){
      return CURRENT.get()==null?null:span("SQL",operation(query),pid(connection));
    }
    @Advice.OnMethodExit(onThrowable=Throwable.class,suppress=Throwable.class)
    public static void exit(@Advice.Enter Span s,@Advice.Thrown Throwable t){end(s,t);}
  }
  public static class TxAdvice {
    @Advice.OnMethodEnter(suppress=Throwable.class)
    public static Span enter(@Advice.Origin("#m") String method,@Advice.This Object connection){return span(method.equals("commit")?"Commit":"Rollback",method,pid(connection));}
    @Advice.OnMethodExit(onThrowable=Throwable.class,suppress=Throwable.class)
    public static void exit(@Advice.Enter Span s,@Advice.Thrown Throwable t){end(s,t);}
  }
  public static void premain(String options,Instrumentation instrumentation){
    FlightRecorder.register(Request.class);FlightRecorder.register(Span.class);
    new AgentBuilder.Default().disableClassFormatChanges()
      .with(AgentBuilder.Listener.StreamWriting.toSystemError().withTransformationsOnly())
      .type(named("org.apache.catalina.core.ApplicationFilterChain"))
      .transform((b,t,c,m,d)->b.visit(Advice.to(HttpAdvice.class).on(named("doFilter").and(takesArguments(2)))))
      .type(named("com.zaxxer.hikari.pool.HikariPool"))
      .transform((b,t,c,m,d)->b.visit(Advice.to(AcquireAdvice.class).on(named("getConnection").and(takesArguments(long.class)))))
      .type(named("com.zaxxer.hikari.pool.ProxyConnection"))
      .transform((b,t,c,m,d)->b.visit(Advice.to(CloseAdvice.class).on(named("close").and(takesArguments(0)))))
      .type(named("org.postgresql.jdbc.PgStatement"))
      .transform((b,t,c,m,d)->b.visit(Advice.to(SqlAdvice.class).on(named("execute").and(takesArguments(3)).and(takesArgument(0,named("org.postgresql.core.CachedQuery"))))))
      .type(named("org.postgresql.jdbc.PgConnection"))
      .transform((b,t,c,m,d)->b.visit(Advice.to(TxAdvice.class).on(namedOneOf("commit","rollback").and(takesArguments(0)))))
      .installOn(instrumentation);
    Runtime.getRuntime().addShutdownHook(new Thread(()->System.err.println("F2_AGENT_ERRORS="+ERRORS.get()+" OPEN_LOANS="+LOANS.size())));
    System.err.println("F2_AGENT_READY");
  }
}
