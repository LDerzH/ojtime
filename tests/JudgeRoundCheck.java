import com.ojtime.web.judge.JudgeCompleted;
import com.ojtime.web.judge.JudgeResultWriter;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.mapper.*;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.datasource.*;
import org.mybatis.spring.*;
import java.util.UUID;
import java.util.ArrayList;
class JudgeRoundCheck {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args) throws Exception {
 var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:" + System.getenv("PGPORT") + "/oj_review_round",System.getProperty("user.name"),"");
 var db=new JdbcTemplate(ds);
 db.execute("CREATE TABLE record(id bigint primary key,status text,score int,time_ms int,memory_kb int,compiler_msg text,judged_at timestamptz,judging_at timestamptz,subtask_results text,data_version integer)");
 db.execute(java.nio.file.Files.readString(java.nio.file.Path.of(args[0])));
 db.execute("CREATE TABLE record_case(record_id bigint, score int)");
 db.update("INSERT INTO record(id,status) VALUES(1,'WAITING')");
 var bean=new SqlSessionFactoryBean();bean.setDataSource(ds); var factory=bean.getObject();
 factory.getConfiguration().addMapper(RecordMapper.class);factory.getConfiguration().addMapper(RecordCaseMapper.class);
 var sql=new SqlSessionTemplate(factory);var records=sql.getMapper(RecordMapper.class);
 var events=new ArrayList<JudgeCompleted>();
 var observer=new JdbcTemplate(new DriverManagerDataSource(ds.getUrl(), ds.getUsername(), ""));
 var writer=new JudgeResultWriter(records,sql.getMapper(RecordCaseMapper.class),new DataSourceTransactionManager(ds),event->{
     check(observer.queryForObject("SELECT status='AC' AND data_version=3 AND subtask_results='[100]' FROM record",Boolean.class));
     check(observer.queryForObject("SELECT score FROM record_case",Integer.class)==100);
     events.add((JudgeCompleted)event);
     throw new IllegalStateException("deliberate listener failure after commit");
 });
 var old=new Record();old.setId(1L);old.setJudgeAttempt(UUID.randomUUID().toString());
 var fresh=new Record();fresh.setId(1L);fresh.setJudgeAttempt(UUID.randomUUID().toString());
 old.setDataVersion(2);fresh.setDataVersion(3);fresh.setUserId(2L);fresh.setProblemId(3L);
 check(records.claim(1L,old.getJudgeAttempt())==1);
 db.update("UPDATE record SET judging_at=now()-interval '1 hour'");
 check(records.recycleTimedOutJudging(60)==1);
 check(records.claim(1L,fresh.getJudgeAttempt())==1);
 Runnable stale=()->{throw new AssertionError("old worker executed");};
 check(!writer.publish(old,"AC",stale));
 Runnable write=()->{records.finish(1L,"AC",100,10,20,null);db.update("INSERT INTO record_case VALUES(1,100)");records.updateSubtaskResults(1L,"[100]");};
 try{writer.publish(fresh,"AC",()->{write.run();throw new IllegalArgumentException("rollback");});throw new AssertionError();}
 catch(IllegalArgumentException e){check("rollback".equals(e.getMessage()));}
 check(events.isEmpty());
 check(db.queryForObject("SELECT status FROM record WHERE data_version IS NULL",String.class).equals("JUDGING"));
 check(db.queryForObject("SELECT count(*) FROM record_case",Integer.class)==0);
 check(writer.publish(fresh,"AC",write));
 check(!writer.publish(fresh,"AC",stale));
 check(!writer.publish(old,"AC",stale));
 check(db.queryForObject("SELECT score FROM record_case",Integer.class)==100);
 check(db.queryForObject("SELECT score=100 AND status='AC' AND data_version=3 AND subtask_results='[100]' FROM record",Boolean.class));
 check(events.equals(java.util.List.of(new JudgeCompleted(1L,3L,2L,null,"AC"))));
 System.out.println("Verified stale/duplicate rejections, rollback, retry and one post-commit notification despite listener failure");
 }
}
