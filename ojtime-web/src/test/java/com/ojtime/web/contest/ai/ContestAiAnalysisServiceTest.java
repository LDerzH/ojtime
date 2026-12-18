package com.ojtime.web.contest.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.ai.dto.AiProvider;
import com.ojtime.web.ai.teacher.TeacherAiConfigService;
import com.ojtime.web.ai.teacher.TrainAiClient;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.clazz.mapper.ClazzMapper;
import com.ojtime.web.clazz.mapper.ClazzMemberMapper;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.contest.RankingService;
import com.ojtime.web.contest.ai.dto.ContestAiAnalysisGenerateRequest;
import com.ojtime.web.contest.ai.entity.ContestAiAnalysis;
import com.ojtime.web.contest.ai.mapper.ContestAiAnalysisMapper;
import com.ojtime.web.contest.dto.RankingRowVO;
import com.ojtime.web.contest.dto.RankingVO;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.entity.ContestProblem;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.contest.mapper.ContestProblemMapper;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.setting.AiProviderSettings;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ContestAiAnalysisServiceTest {

    @Test
    void savesCompletionFromJudgeRecordsEvenWhenTheModelReportsAFullScore() throws Exception {
        Contest contest = new Contest();
        contest.setId(7L);
        contest.setOwnerId(9L);
        ContestProblem problem = new ContestProblem();
        problem.setProblemId(12L);
        problem.setScore(100);
        Record submission = new Record();
        submission.setProblemId(12L);
        submission.setStatus("WA");
        submission.setScore(0);

        RankingRowVO student = new RankingRowVO();
        student.setUserId(11L);
        RankingVO ranking = new RankingVO();
        ranking.setRows(List.of(student));

        ContestAiAnalysisMapper reports = mock(ContestAiAnalysisMapper.class);
        ContestMapper contests = mock(ContestMapper.class);
        ContestProblemMapper problems = mock(ContestProblemMapper.class);
        RecordMapper submissions = mock(RecordMapper.class);
        RankingService rankings = mock(RankingService.class);
        TeacherAiConfigService teacherAi = mock(TeacherAiConfigService.class);
        AiProviderSettings settings = mock(AiProviderSettings.class);
        TrainAiClient model = mock(TrainAiClient.class);
        AiProvider provider = new AiProvider();

        when(contests.selectById(7L)).thenReturn(contest);
        when(problems.selectList(any())).thenReturn(List.of(problem));
        when(submissions.selectList(any())).thenReturn(List.of(submission));
        when(rankings.rankingForAnalysis(contest)).thenReturn(ranking);
        when(settings.isContestAnalysisEnabled()).thenReturn(true);
        when(teacherAi.resolveProviders(9L)).thenReturn(List.of(provider));
        when(model.chat(eq(provider), anyString(), anyString())).thenReturn("""
                {"overallComment":"建议检查边界条件","problemDetails":[{"score":100,"completed":true}]}
                """);

        ObjectMapper json = new ObjectMapper();
        ContestAiAnalysisService service = new ContestAiAnalysisService(reports, contests, problems, submissions,
                mock(UserMapper.class), mock(ProblemMapper.class), mock(ClazzMemberMapper.class),
                mock(ClazzMapper.class), rankings, teacherAi, model, settings, mock(StorageProperties.class),
                json, Runnable::run);
        CurrentUser teacher = new CurrentUser(9L, "teacher", 10, 0, Set.of());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(teacher, null));
        try {
            assertThat(service.startAnalysis(7L, 9L, new ContestAiAnalysisGenerateRequest()).getSucceeded()).isEqualTo(1);
            ArgumentCaptor<ContestAiAnalysis> saved = ArgumentCaptor.forClass(ContestAiAnalysis.class);
            verify(reports).insert(saved.capture());
            assertThat(saved.getValue().getOverallComment()).isEqualTo("建议检查边界条件");
            JsonNode detail = json.readTree(saved.getValue().getProblemDetails()).get(0);
            assertThat(detail.path("submissionCount").asInt()).isEqualTo(1);
            assertThat(detail.path("completed").asBoolean()).isFalse();
            assertThat(detail.path("score").asInt()).isZero();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
