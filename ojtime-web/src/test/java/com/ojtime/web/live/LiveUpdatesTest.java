package com.ojtime.web.live;

import com.ojtime.web.auth.CurrentUser;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

class LiveUpdatesTest {
    @Test
    void dispatchesOnlyToAffectedUsersAfterCommit() throws Exception {
        var live = new LiveUpdates();
        try {
            var mvc = MockMvcBuilders.standaloneSetup(new LiveUpdatesController(live)).build();
            user(1);
            MvcResult first = mvc.perform(get("/api/live/updates"))
                    .andExpect(request().asyncStarted())
                    .andExpect(header().string("Cache-Control", "private, no-store, no-transform"))
                    .andReturn();
            user(2);
            MvcResult second = mvc.perform(get("/api/live/updates"))
                    .andExpect(request().asyncStarted()).andReturn();

            TransactionSynchronizationManager.initSynchronization();
            try {
                live.changed(LiveUpdates.ATTENDANCE, List.of(1L));
                assertFalse(first.getResponse().getContentAsString().contains("event:attendance"));
                TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }

            live.everyone(LiveUpdates.NOTICES);
            awaitEvent(first, "attendance");
            awaitEvent(first, "notices");
            awaitEvent(second, "notices");
            assertTrue(first.getResponse().getContentAsString().contains("event:ready"));
            assertFalse(second.getResponse().getContentAsString().contains("event:attendance"));
        } finally {
            SecurityContextHolder.clearContext();
            live.stop();
        }
    }

    private static void user(long id) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new CurrentUser(id, "student", 0, 0, Set.of()), null, List.of()));
    }

    private static void awaitEvent(MvcResult result, String event) throws Exception {
        String expected = "event:" + event;
        for (int check = 0; check < 100; check++) {
            if (result.getResponse().getContentAsString().contains(expected)) return;
            Thread.sleep(10);
        }
        assertTrue(result.getResponse().getContentAsString().contains(expected));
    }
}
