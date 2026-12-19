import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.file.Files;
import java.nio.file.Path;

class DatabaseMigrationCheck {
    private static JdbcTemplate database(String name) {
        String url = "jdbc:postgresql://127.0.0.1:" + System.getenv("PGPORT") + "/" + name;
        return new JdbcTemplate(new DriverManagerDataSource(url, System.getProperty("user.name"), ""));
    }

    private static Flyway migrations(JdbcTemplate db) {
        return Flyway.configure().dataSource(db.getDataSource()).defaultSchema("public")
                .validateMigrationNaming(true).baselineOnMigrate(true).baselineVersion("1").load();
    }

    public static void main(String[] args) throws Exception {
        JdbcTemplate fresh = database("oj_empty");
        Flyway flyway = migrations(fresh);
        flyway.migrate();
        if (fresh.queryForObject("SELECT count(*) FROM role WHERE builtin", Integer.class) < 6
                || fresh.queryForObject("SELECT count(*) FROM badge WHERE display IS NOT NULL AND key IN ('first_ac','ac_10','ac_50','ac_100','checkin_7','checkin_30','first_contest')", Integer.class) != 7
                || fresh.queryForObject("SELECT count(*) FROM system_setting s JOIN role r ON r.id::text=s.value WHERE s.key LIKE 'realname.role.%'", Integer.class) != 3
                || flyway.migrate().migrationsExecuted != 0) {
            throw new AssertionError("Initialization was incomplete or repeated");
        }

        JdbcTemplate legacy = database("oj_legacy");
        legacy.execute(Files.readString(Path.of(args[0])));
        legacy.update("UPDATE system_setting SET value='test' WHERE key='auth.allowRegister'");
        legacy.update("UPDATE badge SET display='custom' WHERE key='first_ac'");
        Long userId = legacy.queryForObject("INSERT INTO users (username,password_hash) VALUES('legacy','disabled') RETURNING id", Long.class);
        Long problemId = legacy.queryForObject("INSERT INTO problem (pid,title) VALUES('T1','Legacy') RETURNING id", Long.class);
        legacy.update("INSERT INTO record (problem_id,user_id,code_path,status) VALUES(?,?,'legacy','AC')", problemId, userId);
        Flyway upgrade = migrations(legacy);
        upgrade.migrate();
        if (!"test".equals(legacy.queryForObject(
                "SELECT value FROM system_setting WHERE key='auth.allowRegister'", String.class))
                || !"custom".equals(legacy.queryForObject("SELECT display FROM badge WHERE key='first_ac'", String.class))
                || !flyway.info().current().getVersion().equals(upgrade.info().current().getVersion())) {
            throw new AssertionError("Upgrade missed a migration or modified existing settings");
        }

        if (legacy.queryForObject("SELECT count(*) FROM record WHERE status='AC' AND data_version IS NULL", Integer.class) != 1
                || upgrade.migrate().migrationsExecuted != 0) throw new AssertionError("Historical grade changed");
        legacy.execute("SELECT data_version FROM record_judge_history LIMIT 0");

        JdbcTemplate unrelated = database("oj_unrelated");
        unrelated.execute("CREATE TABLE other (id integer)");
        try {
            migrations(unrelated).migrate();
            throw new AssertionError("Unrelated schema accepted");
        } catch (FlywayException expected) {
            if (unrelated.queryForObject("SELECT to_regclass('public.flyway_schema_history') IS NOT NULL", Boolean.class)) {
                throw new AssertionError("Unrelated schema baselined");
            }
        }
        System.out.println("Verified fresh schema, repeat migration, legacy settings and incompatible schema rejection");
    }
}
