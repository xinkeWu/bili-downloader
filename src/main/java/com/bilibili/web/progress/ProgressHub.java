package com.bilibili.web.progress;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class ProgressHub {

    private final Map<String, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final Map<String, Map<Long, ProgressEvent>> lastEvents = new ConcurrentHashMap<>();

    public SseEmitter subscribe(String taskId) {
        SseEmitter emitter = new SseEmitter(0L);
        emitters.computeIfAbsent(taskId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        emitter.onCompletion(() -> remove(taskId, emitter));
        emitter.onTimeout(() -> remove(taskId, emitter));
        emitter.onError((e) -> remove(taskId, emitter));

        // 连接后先把最新快照补发一次
        Map<Long, ProgressEvent> snapshot = lastEvents.get(taskId);
        if (snapshot != null) {
            for (ProgressEvent ev : snapshot.values()) {
                safeSend(taskId, emitter, ev);
            }
        }
        return emitter;
    }

    public void publish(ProgressEvent ev) {
        if (ev == null || ev.getTaskId() == null) return;

        lastEvents
                .computeIfAbsent(ev.getTaskId(), k -> new ConcurrentHashMap<>())
                .put(ev.getCid(), ev);

        CopyOnWriteArrayList<SseEmitter> list = emitters.get(ev.getTaskId());
        if (list == null) return;
        for (SseEmitter emitter : list) {
            safeSend(ev.getTaskId(), emitter, ev);
        }
    }

    public void clearTask(String taskId) {
        lastEvents.remove(taskId);
        emitters.remove(taskId);
    }

    private void safeSend(String taskId, SseEmitter emitter, ProgressEvent ev) {
        try {
            emitter.send(SseEmitter.event().name("progress").data(ev));
        } catch (IOException ex) {
            remove(taskId, emitter);
        }
    }

    private void remove(String taskId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> list = emitters.get(taskId);
        if (list != null) {
            list.remove(emitter);
        }
        try {
            emitter.complete();
        } catch (Exception ignored) {}
    }
}

