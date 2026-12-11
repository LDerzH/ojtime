package com.ojtime.web.cloud;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.sensitive.mapper.SensitiveHitLogMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuditLinkPolicyTest {
    @Test
    void removesTrustedLinksWithoutRemovingDiscussionText() {
        var input = "请看[题面](https://OJTime.com/problems/P1001)，以及[提交](/records/123)。";
        var sample = AuditLinkPolicy.prepare(input, "https://ojtime.com");
        assertFalse(sample.externalLink());
        assertEquals("请看[题面]( )，以及[提交]( )。", sample.text());
        assertTrue(AuditLinkPolicy.prepare("https://class.example.edu:8443/contests/1",
                "https://class.example.edu:8443").text().isBlank());
    }

    @Test
    void onlyRecognizesTheConfiguredSiteAndExactOjtimeHosts() {
        assertFalse(AuditLinkPolicy.prepare("//www.ojtime.com/problems/42", null).externalLink());
        assertFalse(AuditLinkPolicy.prepare("ojtime.com/contests/1", null).externalLink());
        assertTrue(AuditLinkPolicy.prepare("https://ojtime.com.example.edu/contests/1", null).externalLink());
        assertTrue(AuditLinkPolicy.prepare("https://ojtime.com@example.edu/contests/1", null).externalLink());
        assertTrue(AuditLinkPolicy.prepare("https://ojtime.com:8443/contests/1", null).externalLink());
    }

    @Test
    void externalLinksArePendingWithoutAViolationLogOrAiReview() {
        var settings = mock(CloudAuditSettings.class);
        var client = mock(AliyunTextAuditClient.class);
        var hits = mock(SensitiveHitLogMapper.class);
        when(settings.enabled()).thenReturn(true);
        when(settings.scopeEnabled("discussion")).thenReturn(true);
        new AuditDispatcher(null, settings, client, hits, new ObjectMapper());

        assertNull(AuditDispatcher.audit("discussion", 1, "https://ojtime.com/contests/1"));
        var verdict = AuditDispatcher.audit("discussion", 1, "参考 https://example.edu/notes");
        assertNotNull(verdict);
        assertTrue(verdict.requiresReview());
        assertTrue(verdict.manualOnly());
        verify(settings, never()).tryConsume();
        verifyNoInteractions(client, hits);
    }

    @Test
    void stillChecksTheTextAroundAnInternalLink() {
        var settings = mock(CloudAuditSettings.class);
        var client = mock(AliyunTextAuditClient.class);
        var hits = mock(SensitiveHitLogMapper.class);
        var cfg = new CloudAuditSettings.AliyunCfg("key", "secret", "comment_detection", 3000);
        when(settings.enabled()).thenReturn(true);
        when(settings.scopeEnabled("discussion")).thenReturn(true);
        when(settings.tryConsume()).thenReturn(true);
        when(settings.backup()).thenReturn(cfg);
        when(client.audit(eq(cfg), anyString())).thenReturn(AliyunTextAuditClient.Result.hit("abuse", 90));
        new AuditDispatcher(null, settings, client, hits, new ObjectMapper());

        var verdict = AuditDispatcher.audit("discussion", 1, "文字 https://ojtime.com/problems/1 和另一句话");
        assertNotNull(verdict);
        assertTrue(verdict.requiresReview());
        assertFalse(verdict.manualOnly());
        verify(client).audit(cfg, "文字   和另一句话");
        verify(hits).insert(any(com.ojtime.web.sensitive.entity.SensitiveHitLog.class));
    }
}
