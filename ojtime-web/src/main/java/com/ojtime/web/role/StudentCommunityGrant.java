package com.ojtime.web.role;

/** Campus-bound student contributor permissions. */
public record StudentCommunityGrant(
        boolean solutionReview,
        boolean problemEdit,
        boolean problemData,
        boolean recordRejudge,
        boolean discussReview,
        boolean contentReview) {

    public boolean anyEnabled() {
        return solutionReview || problemEdit || problemData
                || recordRejudge || discussReview || contentReview;
    }

    public static StudentCommunityGrant none() {
        return new StudentCommunityGrant(false, false, false, false, false, false);
    }
}
