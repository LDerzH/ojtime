package com.ojtime.web.ratelimit.dto;

/**
 * 限流运行态统计（GET /api/admin/rate/stats）。
 */
public class RateLimitStatsVO {

    /** 当前处于敏感词冷却中的用户数。 */
    private int sensitiveLimitedUsers;

    /** 当前内存中频率窗口键数量（≈ 活跃用户×作用域）。 */
    private int windowKeys;

    /** 限流器是否在运行。 */
    private boolean running;

    public int getSensitiveLimitedUsers() {
        return sensitiveLimitedUsers;
    }

    public void setSensitiveLimitedUsers(int sensitiveLimitedUsers) {
        this.sensitiveLimitedUsers = sensitiveLimitedUsers;
    }

    public int getWindowKeys() {
        return windowKeys;
    }

    public void setWindowKeys(int windowKeys) {
        this.windowKeys = windowKeys;
    }

    public boolean isRunning() {
        return running;
    }

    public void setRunning(boolean running) {
        this.running = running;
    }
}
