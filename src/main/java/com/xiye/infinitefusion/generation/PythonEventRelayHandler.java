package com.xiye.infinitefusion.generation;

import java.io.IOException;
import java.net.URI;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

/** 将受令牌保护的 Python 推理事件转发给浏览器，避免在浏览器暴露 Python 服务令牌。 */
@Component
public class PythonEventRelayHandler extends TextWebSocketHandler {
    private final PythonInferenceClient inferenceClient;
    private final ObjectMapper json;
    private final GenerationTaskRepository tasks;
    private final ConcurrentMap<String, Relay> relays = new ConcurrentHashMap<>();

    public PythonEventRelayHandler(PythonInferenceClient inferenceClient, ObjectMapper json,
            GenerationTaskRepository tasks) {
        this.inferenceClient = inferenceClient;
        this.json = json;
        this.tasks = tasks;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession browser) {
        UUID taskId = taskId(browser.getUri());
        Object userId = browser.getAttributes().get("userId");
        if (taskId == null || !(userId instanceof Long ownerId)
                || tasks.findByPublicIdAndUserId(taskId.toString(), ownerId).isEmpty()) {
            close(browser, new CloseStatus(4403, "task not found"));
            return;
        }
        Relay relay = new Relay(browser, taskId.toString());
        relays.put(browser.getId(), relay);
        inferenceClient.subscribe(taskId,
                message -> forward(relay, message),
                error -> {
                    sendError(relay, "INFERENCE_CONNECTION_LOST", "实时推理连接中断");
                    close(browser, CloseStatus.SERVER_ERROR);
                },
                statusCode -> close(browser, statusCode == 1000 ? CloseStatus.NORMAL : CloseStatus.SERVER_ERROR))
                .whenComplete((python, error) -> {
                    if (error != null) {
                        sendError(relay, "INFERENCE_UNAVAILABLE", "实时推理服务暂不可用");
                        close(browser, CloseStatus.SERVER_ERROR);
                    } else {
                        relay.python = python;
                        if (relay.closed.get()) {
                            python.sendClose(1000, "browser disconnected");
                        }
                    }
                });
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        // 客户端仅接收推理事件，不接受能够操作 Python 服务的控制消息。
        close(session, CloseStatus.NOT_ACCEPTABLE.withReason("read-only event stream"));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Relay relay = relays.remove(session.getId());
        if (relay != null) {
            relay.closed.set(true);
            if (relay.python != null) {
                relay.python.sendClose(1000, "browser disconnected");
            }
        }
    }

    private void forward(Relay relay, String message) {
        if (relay.closed.get() || !relay.browser.isOpen()) {
            return;
        }
        try {
            synchronized (relay.browser) {
                relay.browser.sendMessage(new TextMessage(message));
            }
        } catch (IOException exception) {
            close(relay.browser, CloseStatus.SERVER_ERROR);
        }
    }

    private void sendError(Relay relay, String code, String message) {
        String payload = json.writeValueAsString(new RelayError(1, "error", code, message, relay.taskId));
        forward(relay, payload);
    }

    private UUID taskId(URI uri) {
        if (uri == null) {
            return null;
        }
        String[] segments = uri.getPath().split("/");
        if (segments.length < 5) {
            return null;
        }
        try {
            return UUID.fromString(segments[4]);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private void close(WebSocketSession session, CloseStatus status) {
        try {
            if (session.isOpen()) {
                session.close(status);
            }
        } catch (IOException ignored) {
            // 断线清理失败不应影响其他任务的实时订阅。
        }
    }

    private static class Relay {
        private final WebSocketSession browser;
        private final String taskId;
        private final AtomicBoolean closed = new AtomicBoolean();
        private volatile java.net.http.WebSocket python;

        private Relay(WebSocketSession browser, String taskId) {
            this.browser = browser;
            this.taskId = taskId;
        }
    }

    private record RelayError(int protocolVersion, String type, String code, String message, String taskId) {}
}
