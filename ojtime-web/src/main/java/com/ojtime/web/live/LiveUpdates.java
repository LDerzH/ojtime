package com.ojtime.web.live;

import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Component
public class LiveUpdates {
    public static final String ATTENDANCE = "attendance";
    public static final String MESSAGES = "messages";
    public static final String NOTICES = "notices";
    public static final String SETTINGS = "settings";

    private static final long CONNECTION_MS = TimeUnit.MINUTES.toMillis(15);
    private final Set<Client> clients = ConcurrentHashMap.newKeySet();
    private final ExecutorService writes = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledExecutorService heartbeat =
            Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("live-heartbeat").factory());

    public LiveUpdates() {
        heartbeat.scheduleWithFixedDelay(() -> dispatch("ping", null), 10, 10, TimeUnit.SECONDS);
    }

    SseEmitter open(long userId) {
        var emitter = new SseEmitter(CONNECTION_MS);
        var client = new Client(userId, emitter);
        emitter.onCompletion(() -> clients.remove(client));
        emitter.onError(error -> clients.remove(client));
        emitter.onTimeout(() -> {
            clients.remove(client);
            emitter.complete();
        });
        send(client, "ready");
        clients.add(client);
        return emitter;
    }

    public void changed(String kind, Collection<Long> users) {
        if (users.isEmpty()) return;
        afterCommit(kind, Set.copyOf(users));
    }

    public void everyone(String kind) {
        afterCommit(kind, null);
    }

    private void afterCommit(String kind, Set<Long> users) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() {
                    dispatch(kind, users);
                }
            });
        } else {
            dispatch(kind, users);
        }
    }

    private void dispatch(String kind, Set<Long> users) {
        for (Client client : clients) {
            if (users == null || users.contains(client.userId)) {
                enqueue(client, kind);
            }
        }
    }

    private void enqueue(Client client, String kind) {
        synchronized (client) {
            // Only one writer per connection. Repeated invalidations can be merged while a write is blocked.
            if ("ping".equals(kind) && client.writing) return;
            client.pending.add(kind);
            if (client.writing) return;
            client.writing = true;
        }
        try {
            writes.execute(() -> drain(client));
        } catch (RejectedExecutionException shuttingDown) {
            clients.remove(client);
        }
    }

    private void drain(Client client) {
        while (clients.contains(client)) {
            String kind;
            synchronized (client) {
                if (client.pending.isEmpty()) {
                    client.writing = false;
                    return;
                }
                kind = client.pending.removeFirst();
            }
            send(client, kind);
        }
    }

    private void send(Client client, String kind) {
        try {
            client.emitter.send(SseEmitter.event().name(kind).data("{}"));
        } catch (IOException | IllegalStateException disconnected) {
            clients.remove(client);
            client.emitter.complete();
        }
    }

    @PreDestroy
    void stop() {
        heartbeat.shutdownNow();
        List.copyOf(clients).forEach(client -> client.emitter.complete());
        writes.shutdownNow();
    }

    private static final class Client {
        private final long userId;
        private final SseEmitter emitter;
        private final LinkedHashSet<String> pending = new LinkedHashSet<>();
        private boolean writing;

        private Client(long userId, SseEmitter emitter) {
            this.userId = userId;
            this.emitter = emitter;
        }
    }
}
