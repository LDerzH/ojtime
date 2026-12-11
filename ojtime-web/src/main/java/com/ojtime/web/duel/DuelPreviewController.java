package com.ojtime.web.duel;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.common.ApiResult;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.role.RolePermissionResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/duel-preview")
public class DuelPreviewController {
    private final RolePermissionResolver permissions;
    private final JdbcTemplate jdbc;

    public DuelPreviewController(RolePermissionResolver permissions, JdbcTemplate jdbc) {
        this.permissions = permissions;
        this.jdbc = jdbc;
    }

    public record Draw(String pid, String title, int difficulty, String content) {}
    public record Simulation(DuelRules.Player a, DuelRules.Player b) {}

    @GetMapping("/problem")
    public ApiResult<Draw> draw(@RequestParam(defaultValue = "2") int difficulty) {
        requireOwner();
        if (difficulty < 1 || difficulty > 10) throw new IllegalArgumentException("难度必须为 1 到 10");
        var problems = jdbc.query("""
                SELECT p.pid, p.title, p.difficulty, p.content
                FROM problem p
                WHERE p.is_public AND NOT p.deleted
                  AND p.difficulty = ? AND p.type = 'normal'
                  AND (SELECT pd.case_count FROM problem_data pd
                       WHERE pd.problem_id = p.id ORDER BY pd.version DESC LIMIT 1) > 0
                  AND NOT EXISTS (
                      SELECT 1 FROM contest_problem cp JOIN contest c ON c.id = cp.contest_id
                      WHERE cp.problem_id = p.id AND NOT c.deleted
                        AND (c.end_at IS NULL OR c.end_at > now())
                  )
                ORDER BY random() LIMIT 1
                """, (rs, row) -> new Draw(rs.getString("pid"), rs.getString("title"),
                rs.getInt("difficulty"), rs.getString("content")), difficulty);
        return ApiResult.ok(problems.stream().findFirst().orElseThrow(
                () -> new ResourceNotFoundException("这个难度暂无可抽取的题目")));
    }

    @PostMapping("/result")
    public ApiResult<DuelRules.Result> result(@RequestBody Simulation simulation) {
        requireOwner();
        if (simulation == null) throw new IllegalArgumentException("缺少对战结果");
        return ApiResult.ok(DuelRules.settle(simulation.a(), simulation.b()));
    }

    private void requireOwner() {
        if (!permissions.isOwner(AuthUtils.requireUser().id())) {
            throw new AccessDeniedException("仅站点所有者可使用对战预览");
        }
    }
}
