package com.xiye.infinitefusion.generation;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import tools.jackson.databind.JsonNode;

@Component
public class PythonInferenceClient {
    private final InferenceProperties properties;
    private final RestClient restClient;
    private final HttpClient httpClient;

    public PythonInferenceClient(InferenceProperties properties) {
        this.properties = properties;
        this.restClient = RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getToken())
                .build();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public JsonNode submit(UUID taskId, byte[] image, MediaType contentType) {
        requireConfigured();
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("taskId", taskId.toString());
        HttpHeaders imageHeaders = new HttpHeaders();
        imageHeaders.setContentType(contentType);
        ByteArrayResource imageResource = new ByteArrayResource(image) {
            @Override
            public String getFilename() {
                return contentType.equals(MediaType.IMAGE_PNG) ? "generated.png" : "generated.jpg";
            }
        };
        form.add("image", new HttpEntity<>(imageResource, imageHeaders));
        form.add("parameters", "{}");
        try {
            JsonNode response = restClient.post()
                    .uri("/api/v1/tasks")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(form)
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || !taskId.toString().equals(response.path("taskId").asString())) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "推理服务返回了无效任务响应");
            }
            return response;
        } catch (RestClientException exception) {
            throw mapRemoteFailure(exception, "无法提交到 3D 推理服务");
        }
    }

    public JsonNode snapshot(UUID taskId) {
        requireConfigured();
        try {
            JsonNode response = restClient.get()
                    .uri("/api/v1/tasks/{taskId}", taskId)
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "推理服务未返回任务状态");
            }
            return response;
        } catch (RestClientException exception) {
            throw mapRemoteFailure(exception, "无法读取 3D 推理任务状态");
        }
    }

    public JsonNode preview(UUID taskId, int version) {
        requireConfigured();
        try {
            JsonNode response = restClient.get()
                    .uri("/api/v1/tasks/{taskId}/previews/{version}", taskId, version)
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "推理服务未返回点云预览");
            }
            return response;
        } catch (RestClientException exception) {
            throw mapRemoteFailure(exception, "无法读取点云预览");
        }
    }

    public byte[] result(UUID taskId) {
        requireConfigured();
        try {
            byte[] result = restClient.get()
                    .uri("/api/v1/tasks/{taskId}/result", taskId)
                    .retrieve()
                    .body(byte[].class);
            if (result == null || result.length == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "推理服务未返回 3D 模型");
            }
            if (result.length > properties.getMaxModelBytes()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "3D 模型超过服务允许的大小");
            }
            return result;
        } catch (RestClientException exception) {
            throw mapRemoteFailure(exception, "无法读取 3D 模型");
        }
    }

    public JsonNode generateImage(String prompt) {
        requireConfigured();
        try {
            JsonNode response = restClient.post()
                    .uri("/api/v1/images/generate")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("prompt", prompt))
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || !response.path("imageDataUrl").isString()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "文生图服务返回了无效图像");
            }
            return response;
        } catch (RestClientException exception) {
            throw mapRemoteFailure(exception, "无法生成概念图");
        }
    }

    /** 让融合 Agent 把多个物品描述融合成一条新的创作提示词。 */
    public JsonNode fusePrompt(List<String> items) {
        requireConfigured();
        try {
            JsonNode response = restClient.post()
                    .uri("/api/v1/fusions/prompt")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("items", items))
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || !response.path("prompt").isString()
                    || response.path("prompt").asString().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "融合服务返回了无效提示词");
            }
            return response;
        } catch (RestClientException exception) {
            throw mapRemoteFailure(exception, "无法生成融合提示词");
        }
    }

    /** 让动效 Agent 根据模型描述生成前端可执行的动效方案。 */
    public JsonNode planAnimation(String prompt) {
        requireConfigured();
        try {
            JsonNode response = restClient.post()
                    .uri("/api/v1/animations/plan")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("prompt", prompt))
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || !response.path("effects").isArray()
                    || response.path("effects").size() == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "动效服务返回了无效方案");
            }
            return response;
        } catch (RestClientException exception) {
            throw mapRemoteFailure(exception, "无法生成动效方案");
        }
    }

    public CompletableFuture<WebSocket> subscribe(UUID taskId, Consumer<String> onText, Consumer<Throwable> onFailure,
            IntConsumer onClosed) {
        requireConfigured();
        URI eventUri = URI.create(properties.getBaseUrl().replaceFirst("^http", "ws")
                + "/api/v1/tasks/" + taskId + "/events");
        StringBuilder message = new StringBuilder();
        return httpClient.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getToken())
                .buildAsync(eventUri, new WebSocket.Listener() {
                    @Override
                    public void onOpen(WebSocket webSocket) {
                        webSocket.request(1);
                    }

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        message.append(data);
                        if (last) {
                            onText.accept(message.toString());
                            message.setLength(0);
                        }
                        webSocket.request(1);
                        return CompletableFuture.completedFuture(null);
                    }

                    @Override
                    public CompletionStage<?> onPing(WebSocket webSocket, ByteBuffer message) {
                        return webSocket.sendPong(message.asReadOnlyBuffer()).thenApply(socket -> {
                            socket.request(1);
                            return socket;
                        });
                    }

                    @Override
                    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                        onClosed.accept(statusCode);
                        return CompletableFuture.completedFuture(null);
                    }

                    @Override
                    public void onError(WebSocket webSocket, Throwable error) {
                        onFailure.accept(error);
                    }
                });
    }

    private void requireConfigured() {
        if (properties.getToken() == null || properties.getToken().isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "未配置推理服务访问令牌");
        }
    }

    private ResponseStatusException mapRemoteFailure(RestClientException exception, String message) {
        if (exception instanceof RestClientResponseException responseException) {
            HttpStatusCode status = responseException.getStatusCode();
            if (status.value() == HttpStatus.PAYMENT_REQUIRED.value()) {
                return new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "图像生成服务余额不足或当前模型未授权");
            }
            if (status.value() == HttpStatus.SERVICE_UNAVAILABLE.value()) {
                return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "AI 推理服务尚未就绪或暂不可用，请稍后重试");
            }
            if (status.is4xxClientError() && status.value() != 401 && status.value() != 403) {
                return new ResponseStatusException(status, message);
            }
        }
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, message);
    }
}
