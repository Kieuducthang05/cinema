package cinema.f2;
import java.sql.*;
import java.util.concurrent.*;
import com.zaxxer.hikari.*;
public class F2Calibration {
  static void begin(String endpoint){F2Agent.CURRENT.set(new F2Agent.Context(endpoint));}
  static void finish(){var c=F2Agent.CURRENT.get();c.event.status=200;c.event.elapsedNanos=System.nanoTime()-c.started;c.event.end();c.event.commit();F2Agent.CURRENT.remove();}
  public static void main(String[] args)throws Exception{
    String url="jdbc:postgresql://127.0.0.1:15473/cinema";
    String password=System.getenv("F2_CALIBRATION_PASSWORD");
    try(var admin=DriverManager.getConnection(url,"cinema",password)){
      admin.createStatement().execute("create table f2_calibration(id integer primary key)");
      admin.createStatement().execute("insert into f2_calibration values(1)");
      var config=new HikariConfig();config.setJdbcUrl(url);config.setUsername("cinema");config.setPassword(password);config.setMaximumPoolSize(1);config.setMinimumIdle(1);
      try(var pool=new HikariDataSource(config);var executor=Executors.newSingleThreadExecutor()){
        begin("calibration-success");try(var c=pool.getConnection()){
          c.setAutoCommit(false);c.prepareStatement("insert into f2_calibration values(2)").executeUpdate();c.commit();
          c.prepareStatement("select pg_sleep(0.12)").execute();
          c.rollback();
        }finish();
        var held=pool.getConnection();var ready=new CountDownLatch(1);
        var acquire=executor.submit(()->{begin("calibration-acquire");ready.countDown();try(var c=pool.getConnection()){}finally{finish();}return true;});
        ready.await();Thread.sleep(180);held.close();acquire.get();
        admin.setAutoCommit(false);admin.prepareStatement("insert into f2_calibration values(3)").executeUpdate();
        var blocked=executor.submit(()->{begin("calibration-failed-insert");try(var c=pool.getConnection()){
          c.setAutoCommit(false);
          try{c.prepareStatement("insert into f2_calibration values(3)").executeUpdate();throw new AssertionError("Expected duplicate");}
          catch(SQLException e){if(!"23505".equals(e.getSQLState()))throw e;c.rollback();}
        }finally{finish();}return true;});
        Thread.sleep(220);admin.commit();blocked.get();
      }
    }
    if(F2Agent.ERRORS.get()!=0||!F2Agent.LOANS.isEmpty())throw new AssertionError("Instrumentation error/loan leak");
    System.out.println("F2_CALIBRATION_PASS");
  }
}
