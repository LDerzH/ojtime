package com.ojtime.web.duel;

/** Scores and Elo settlement shared by preview and future ranked duels. */
public final class DuelRules {
    public static final int INITIAL_RATING = 1000;
    public static final int ROUND_SECONDS = 900;
    private static final int K = 32;

    private DuelRules() {}

    public record Player(boolean accepted, double partialScore, int seconds, int rating) {}
    public record Result(String winner, String reason, int deltaA, int deltaB) {}

    public static Result settle(Player a, Player b) {
        validate(a);
        validate(b);
        int comparison;
        String reason;
        if (a.accepted() != b.accepted()) {
            comparison = a.accepted() ? 1 : -1;
            reason = "唯一通过";
        } else if (a.accepted()) {
            comparison = Integer.compare(b.seconds(), a.seconds());
            reason = comparison == 0 ? "同时通过" : "率先通过";
        } else if (a.partialScore() == 0 && b.partialScore() == 0) {
            comparison = 0;
            reason = "双方均未得分";
        } else {
            comparison = Double.compare(a.partialScore(), b.partialScore());
            reason = "部分分胜出";
            if (comparison == 0) {
                comparison = Integer.compare(b.seconds(), a.seconds());
                reason = comparison == 0 ? "同分同用时" : "同分用时胜出";
            }
        }
        double actual = comparison > 0 ? 1 : comparison < 0 ? 0 : 0.5;
        double expected = 1 / (1 + Math.pow(10, (b.rating() - a.rating()) / 400.0));
        int delta = (int) Math.round(K * (actual - expected));
        return new Result(comparison > 0 ? "A" : comparison < 0 ? "B" : "draw", reason, delta, -delta);
    }

    private static void validate(Player player) {
        if (player == null || player.seconds() < 0 || player.seconds() > ROUND_SECONDS
                || !Double.isFinite(player.partialScore()) || player.partialScore() < 0
                || player.partialScore() > 100 || player.rating() < 0 || player.rating() > 10000) {
            throw new IllegalArgumentException("无效的对战结果");
        }
    }
}
