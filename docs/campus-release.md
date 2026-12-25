# 多校区改造 · 上线操作单（v2.0.0）

> 分支 `feature/campus`（基线 main `51c122c`）。全部验证：`scripts/ci.sh -q -DskipTests` 全绿 + `mvn test` 663 绿。
> **未做**：`campus.isolation.enabled` 开关（决定不做）；回滚靠「换回旧 jar + 恢复 wwwroot」或 DB 备份。

## 0. 前置

- 时间窗：**避开上课**（站长定）。改表结构 + 重启服务。
- 分支已合入 main：`git merge feature/campus`（无冲突；仅 `docs/` 与代码）。
- 全量备份：
  ```bash
  TS=$(date +%Y%m%d-%H%M%S)
  sudo docker exec ojtime-pg pg_dump -U ojtime -d ojtime \
    | sudo tee /vol1/@appdata/ojtime/backups/pre-v2.0.0-$TS.sql > /dev/null
  ```
- 生产基线确认：`sudo docker exec ojtime-pg psql -U ojtime -d ojtime -c "select value from system_setting where key='site.version'"`（应为 `1.3.0`）。

## 1. 出包

```bash
cd /home/LDerzH/ojtime
scripts/ci.sh -q -DskipTests      # 产出 release/<sha>/（含 backend.jar + frontend/ + SHA256SUMS）
```
（要求 git 干净；必须以 **非 root 用户**跑，`initdb` 拒 root。）

## 2. release-notes.json（放到 release/<sha>/release-notes.json）

```json
{
  "revision": "<sha>",
  "breaking": [
    "数据库升级：新增「校区」维度（campus 表；grade / clazz / users / problem / contest / training / announcement / banner / audit_log 增加 campus_id；年级与教学班唯一键改为校区内唯一；比赛可见范围新增四档 audience）。回滚必须靠上线前的 pg_dump 备份。",
    "权限点两级化：新增 20 个校区级/校级权限点，教师默认只能看本校区数据，跨校区需校级权限（*.school）。",
    "账号与校区：现有年级 / 教学班 / 学生全部归入「河间校区」；新校区建校时自动生成默认年级模板。"
  ],
  "features": [
    "多校区：新增「校区管理」（仅管理员/站长），层级为 校区 → 年级 → 教学班。",
    "教师与教学班：年级、教学班、比赛、训练题单、公告、横幅都能按校区归属；教学班列表与筛选按本校区分。",
    "比赛：可见范围四档（公开 / 全校 / 本校区 / 指定班级），榜单新增「校区榜」。",
    "实名认证：表单新增校区下拉（校区 → 年级 → 班级三级联动）；提交后自动通知所填班级的班主任，待审列表按校区/所带班级收窄。",
    "升年级（新的学年）可按校区分别执行；批量导入用户支持 campus 列。"
  ],
  "fixes": [],
  "maintenance": [
    "权限点由全站统一收敛为「校区级 / 校级」两档，校级管理员角色已具备跨校区能力。"
  ]
}
```
（`breaking` 非空 → 发布脚本自动从 `1.3.0` 升到 **2.0.0**，并写入 changelog + System 公告。）

## 3. 部署（含 V11 迁移）

```bash
cd /home/LDerzH/ojtime
python3 scripts/release.py release/<sha> --notes release/<sha>/release-notes.json
```
脚本会校验 SHA256SUMS、备份旧 jar 与 index、拷入前端资源、重启服务并做健康检查；
`--notes` 会在公网验证通过后写 System 公告 + 更新日志 + `site.version=2.0.0`。

> **这一步会自动执行 flyway V11**（`V11__campus.sql`：建 campus 表、各表加 campus_id、回填、建索引与约束）。
> 已在生产库副本上预演通过（见 docs/campus-design.md 记录）。

## 4. 角色权限重算（**部署后跑**，新 jar 才有新权限点语义）

```bash
sudo docker exec -i ojtime-pg psql -U ojtime -d ojtime < scripts/campus-roles-recompute.sql
```
- 教师(2)：+ `problem.edit.campus`、+ `realname.review`（实名审核下放）
- 教师plus(18)：+ `problem.edit.campus`
- 校级管理员(35)：+ 19 个 `.school` 点 + `problem.edit.campus`
- 管理员(3) / owner / 系统号：不动

## 5. 验证清单

```bash
# 5.1 站点活着
curl -s --noproxy '*' http://127.0.0.1:8088/api/problems | head -c 120        # code=0

# 5.2 迁移结果
sudo docker exec -i ojtime-pg psql -U ojtime -d ojtime -c \
 "select id,name from campus; select count(*) from grade where campus_id is null; select count(*) from clazz where campus_id is null; select count(*) from users where campus_id is null;"
# 期望：1 行（河间校区）；三个 0

sudo docker exec -i ojtime-pg psql -U ojtime -d ojtime -c \
 "select audience, count(*) from contest group by 1; select count(*) from clazz c join grade g on g.id=c.grade_id where c.campus_id<>g.campus_id;"
# 期望：audience 三档计数；不一致 0

# 5.3 版本号
sudo docker exec -i ojtime-pg psql -U ojtime -d ojtime -c \
 "select value from system_setting where key='site.version';"   # 2.0.0

# 5.4 页面冒烟
#   首页 / 题库列表 / 比赛榜（应出现「校区」筛选但只有 1 个校区时不显示）/ 
#   后台：教学 → 校区管理（能看到河间校区）、年级与教学班（校区列）、通知发布 → 强制通知（有「指定校区」）、
#   实名认证表单（校区下拉，自动选中河间校区）
```

## 6. 回滚

```bash
# 6.1 应用回滚（新 jar 不认识新列，可安全换回旧版，无需还原数据库）
cd /home/LDerzH/ojtime
python3 scripts/release.py <上一个版本的 release 目录>      # 或 release.py 输出的备份目录

# 6.2 角色权限回滚（可选）
sudo docker exec -i ojtime-pg psql -U ojtime -d ojtime -c \
 "UPDATE role SET permissions = (SELECT jsonb_agg(v)::text FROM jsonb_array_elements_text(permissions::jsonb) v WHERE v NOT LIKE '%.school') WHERE id IN (2,18,35);"

# 6.3 数据库回滚（仅当必须撤销 V11 时）
sudo docker exec -i ojtime-pg psql -U ojtime -d postgres -c "DROP DATABASE ojtime;" \
  && sudo docker exec -i ojtime-pg psql -U ojtime -d postgres -c "CREATE DATABASE ojtime;" \
  && cat /vol1/@appdata/ojtime/backups/pre-v2.0.0-<ts>.sql | sudo docker exec -i ojtime-pg psql -q -U ojtime -d ojtime
```

## 7. 已知事项（与本次无关，但上线后会遇到）

- `grade` 表 6 个年级 **sort 有重复**（高二与高一都是 10）→「新的学年」升年级的重复 sort 守卫会直接阻断。要修：把 sort 重排成递增（初一 20 … 高三 70）。
- `is_owner`（LDerzH）与系统号 `admin` 恒可跨校区，不需要 `.school` 点。
- 现在只有 1 个校区（河间校区），所以**上线后用户端行为与改动前一致**；真正变化发生在建第二个校区之后。
