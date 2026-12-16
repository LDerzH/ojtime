package com.ojtime.web.duel;

/** Scoring and Elo settlement for ranked duels. */
public final class DuelRules {
    public static final int PLACEMENT_MATCHES = 5;
    public static final int INITIAL_RATING = 1000;
    public static final java.util.List<Integer> ROUND_MINUTES = java.util.List.of(15, 25, 35, 45, 60);
    private static final int K = 32;

    private DuelRules() {}

    public record Player(boolean accepted, double partialScore, double seconds, int rating) {}
    public record Result(String winner, String reason, Integer deltaA, Integer deltaB) {}

    public static int roundSeconds(int difficulty) {
        if (difficulty < 1 || difficulty > 10) throw new IllegalArgumentException("无效的对战难度");
        return ROUND_MINUTES.get((difficulty - 1) / 2) * 60;
    }

    public static int preferredDifficultyFloor(long averageRating) {
        if (averageRating < 1100) return 1;
        if (averageRating < 1250) return 3;
        if (averageRating < 1450) return 5;
        if (averageRating < 1650) return 7;
        return 9;
    }

    public static Result settle(Player a, Player b, double roundSeconds) {
        validate(a, roundSeconds);
        validate(b, roundSeconds);
        int comparison;
        String reason;
        if (a.accepted() != b.accepted()) {
            comparison = a.accepted() ? 1 : -1;
            reason = "唯一通过";
        } else if (a.accepted()) {
            comparison = Double.compare(b.seconds(), a.seconds());
            reason = comparison == 0 ? "同时通过" : "率先通过";
        } else if (a.partialScore() == 0 && b.partialScore() == 0) {
            comparison = 0;
            reason = "双方均未得分";
        } else {
            comparison = Double.compare(a.partialScore(), b.partialScore());
            reason = "部分分胜出";
            if (comparison == 0) {
                comparison = Double.compare(b.seconds(), a.seconds());
                reason = comparison == 0 ? "同分同用时" : "同分用时胜出";
            }
        }
        double actual = comparison > 0 ? 1 : comparison < 0 ? 0 : 0.5;
        double expected = 1 / (1 + Math.pow(10, (b.rating() - a.rating()) / 400.0));
        int delta = (int) Math.round(K * (actual - expected));
        delta = Math.max(-a.rating(), Math.min(b.rating(), delta));
        return new Result(comparison > 0 ? "A" : comparison < 0 ? "B" : "draw", reason, delta, -delta);
    }

    private static void validate(Player player, double roundSeconds) {
        if (player == null || !Double.isFinite(player.seconds()) || player.seconds() < 0 || player.seconds() > roundSeconds
                || !Double.isFinite(player.partialScore()) || player.partialScore() < 0
                || player.rating() < 0) {
            throw new IllegalArgumentException("无效的对战结果");
        }
    }
}
