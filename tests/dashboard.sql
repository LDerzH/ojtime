-- Synthetic fixtures for the disposable oj_empty database after DatabaseMigrationCheck.
INSERT INTO users (id,username,password_hash,realname_status) OVERRIDING SYSTEM VALUE VALUES
(1,'qa_admin','disabled',2),(2,'qa_teacher','disabled',2),(3,'qa_student','disabled',2),(4,'qa_other','disabled',2);
INSERT INTO user_role (user_id,role_id) VALUES (1,3),(2,2),(3,1),(4,1);
INSERT INTO clazz (id,name,owner_id) OVERRIDING SYSTEM VALUE VALUES (1,'初三一班',2),(2,'初三二班',1),(3,'联合教学班',1);
INSERT INTO clazz_member (clazz_id,user_id) VALUES (1,3),(2,4),(3,2);
INSERT INTO clazz_attendance_leave (clazz_id,user_id,begins_at,ends_at,reason,status)
VALUES (1,3,now(),now()+interval '1 hour','private','PENDING'),
       (1,3,now(),now()+interval '1 hour','private','APPROVED'),
       (2,4,now(),now()+interval '1 hour','private','PENDING'),
       (3,4,now(),now()+interval '1 hour','private','PENDING');
INSERT INTO problem (id,pid,title,is_public) OVERRIDING SYSTEM VALUE VALUES
(1,'QA01','两数之和',true),(2,'QA02','字符串拼接',true),(3,'QA03','数组排序',true),
(4,'QA04','曾经通过的题',true),(5,'QA05','头尾指针',true),(6,'QA06','私有题',false);
INSERT INTO contest (id,title,kind,owner_id,begin_at,end_at,rule,clazz_id,is_public,hide_problems)
OVERRIDING SYSTEM VALUE VALUES
(1,'线性递推','homework',2,now()-interval '1 hour',now()+interval '8 hours','ACM',null,false,true),
(2,'周末挑战','contest',2,now()+interval '1 day',now()+interval '2 days','ACM',null,false,false),
(3,'保密场次','contest',1,now()-interval '1 hour',now()+interval '4 hours','OI',2,false,false),
(4,'上次作业','homework',2,now()-interval '2 days',now()-interval '1 day','ACM',1,false,false),
(5,'已移出场次','contest',1,now()-interval '1 hour',now()+interval '1 hour','ACM',1,false,false);
INSERT INTO contest_clazz VALUES(1,1);
INSERT INTO contest_participant (contest_id,user_id) VALUES(2,3),(1,4);
INSERT INTO contest_excluded_user (contest_id,user_id) VALUES(5,3);
INSERT INTO contest_problem (contest_id,problem_id) VALUES(1,1),(1,2),(3,5);
INSERT INTO record(problem_id,user_id,code_path,status,contest_id,canceled) VALUES
(1,3,'test','WA',1,false),(1,3,'test','WA',1,false),(2,3,'test','AC',1,true),
(1,4,'test','WA',1,false),(1,4,'test','AC',1,false),(2,2,'test','WA',1,false),
(3,3,'test','WA',null,false),(4,3,'test','AC',null,false),(4,3,'test','WA',null,false),
(1,3,'test','WA',null,false),(5,3,'test','WA',null,false),(6,3,'test','WA',null,false);
INSERT INTO specialty_training(id,title,owner_id) OVERRIDING SYSTEM VALUE VALUES(1,'动态规划',2);
INSERT INTO specialty_stage(id,training_id,position,title,required_ac) OVERRIDING SYSTEM VALUE
VALUES(1,1,0,'递推入门',1),(2,1,1,'背包问题',1);
INSERT INTO specialty_assignment(training_id,clazz_id) VALUES(1,1);
INSERT INTO specialty_participant(training_id,user_id,clazz_id) VALUES(1,3,1);
INSERT INTO specialty_progress(training_id,user_id,stage_id,passed_at) VALUES(1,3,1,now()),(1,3,2,null);
