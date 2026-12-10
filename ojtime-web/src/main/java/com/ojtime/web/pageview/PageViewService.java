package com.ojtime.web.pageview;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;

/**
 * 浏览去重服务（按自然日：同一人同一对象每天最多计 1 次）。
 *
 * <p>登录用户以 {@code u:<userId>} 去重；游客以 {@code g:<IP+UA 哈希>} 去重。
 * 「首次浏览」返回 true（调用方据此把 views +1），当天重复访问返回 false。</p>
 */
@Service
public class PageViewService {

    private final JdbcTemplate jdbc;

    public PageViewService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 记录一次浏览；返回是否为「该访问者今天首次浏览该对象」。
     */
    public boolean touch(String targetType, Long targetId) {
        if (targetId == null) return false;
        String key = viewerKey();
        if (key == null) return false;
        try {
            int n = jdbc.update(
                    "INSERT INTO page_view(target_type, target_id, viewer_key, view_date) "
                            + "VALUES (?, ?, ?, ?) ON CONFLICT (target_type, target_id, viewer_key, view_date) DO NOTHING",
                    targetType, targetId, key, LocalDate.now());
            return n > 0;
        } catch (Exception e) {
            // 任何异常都不影响主流程：保守按未去重处理（返回 false，不计数）
            return false;
        }
    }

    /** 访问者去重键：登录 → u:<id>；游客 → g:<ip+ua sha1>。 */
    private String viewerKey() {
        CurrentUser cu = AuthUtils.currentUser();
        if (cu != null) {
            return "u:" + cu.id();
        }
        try {
            RequestAttributes ra = RequestContextHolder.getRequestAttributes();
            if (ra instanceof ServletRequestAttributes sra) {
                var req = sra.getRequest();
                String ip = req.getHeader("X-Forwarded-For");
                if (ip == null || ip.isBlank()) ip = req.getRemoteAddr();
                else ip = ip.split(",")[0].trim();
                String ua = req.getHeader("User-Agent");
                return "g:" + sha1(ip + "|" + (ua == null ? "" : ua));
            }
        } catch (Exception ignore) {
        }
        return null;
    }

    private static String sha1(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
