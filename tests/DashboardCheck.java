import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.dashboard.DashboardService;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Set;

import static org.mockito.Mockito.*;

class DashboardCheck {
    private static void check(boolean ok, Object data) {
        if (!ok) throw new AssertionError(data);
    }

    private static CurrentUser viewer(long id, String... perms) {
        return new CurrentUser(id, "test", 0, 0, Set.of(perms));
    }

    public static void main(String[] args) {
        String url = "jdbc:postgresql://127.0.0.1:" + System.getenv("PGPORT") + "/oj_empty";
        var db = new JdbcTemplate(new DriverManagerDataSource(url, System.getProperty("user.name"), ""));
        var settings = mock(SystemSettingService.class);
        when(settings.isSpecialtyTrainingEnabled()).thenReturn(true);
        var dashboard = new DashboardService(db, settings);
        var student = viewer(3, "contest.view","contest.participate.student","problem.view","record.view.self","training.view");
        var s = dashboard.overview(student);
        check(s.deadlines().size()==2 && s.deadlines().getFirst().id()==1 && s.deadlines().getFirst().submitted()==1
                && s.deadlines().getLast().id()==2 && s.deadlines().getLast().submitted()==null, s);
        check(s.practice().pid().equals("QA03") && s.training().stage()==2 && s.reviews().isEmpty() && s.feedback()==null, s);
        var teacher = viewer(2, "identity.teacher","contest.view","contest.view.staff","contest.ranking.staff",
                "record.view.staff","problem.view","clazz.member","clazz.edit.own","clazz.view.staff");
        var t = dashboard.overview(teacher);
        check(t.feedback().equals(new DashboardService.Feedback(1,2,"QA01",1)), t);
        check(t.reviews().stream().map(DashboardService.LeaveQueue::clazzId).toList().equals(List.of(1L,3L))
                && t.reviews().getFirst().pending()==1 && t.practice()==null && t.training()==null, t);
        var limited = dashboard.overview(viewer(2,"identity.teacher","contest.view","contest.view.staff"));
        check(limited.reviews().isEmpty() && limited.feedback()==null, limited);
        var restricted = dashboard.overview(viewer(3));
        check(restricted.equals(new DashboardService.Overview(List.of(),null,null,List.of(),null)), restricted);
        db.update("DELETE FROM clazz_member WHERE user_id=3");
        var transferred = dashboard.overview(student);
        check(transferred.deadlines().stream().map(DashboardService.Deadline::id).toList().equals(List.of(2L)), transferred);
        when(settings.isSpecialtyTrainingEnabled()).thenReturn(false);
        db.update("UPDATE contest SET deleted=true WHERE id=1");
        db.update("UPDATE problem SET deleted=true WHERE id IN (1,2,3)");
        var changed = dashboard.overview(student);
        check(changed.training()==null && changed.practice()==null && changed.deadlines().size()==1, changed);
        var past = dashboard.overview(teacher).feedback();
        check(past.homeworkId()==4 && past.students()==0 && past.struggling()==0, past);
        System.out.println("Verified dashboard permissions, class scope, deadlines, blind practice, training and per-student homework counters");
    }
}
