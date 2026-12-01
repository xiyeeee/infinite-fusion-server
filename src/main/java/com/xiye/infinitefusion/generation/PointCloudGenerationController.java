package com.xiye.infinitefusion.generation;

import com.xiye.infinitefusion.auth.CurrentUser;
import com.xiye.infinitefusion.storage.AssetStorage;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

/** 将文生图结果交给 Python 图生 3D 服务，并把概念图和最终模型保存到用户资产。 */
@RestController
@RequestMapping("/api/generation/tasks")
public class PointCloudGenerationController {
    private static final Pattern DATA_URL = Pattern.compile("^data:image/(png|jpeg);base64,([A-Za-z0-9+/=]+)$");
    private final InferenceProperties properties;
    private final PythonInferenceClient inferenceClient;
    private final GenerationTaskRepository tasks;
    private final AssetStorage storage;
    private final CurrentUser currentUser;

    public PointCloudGenerationController(InferenceProperties properties, PythonInferenceClient inferenceClient,
            GenerationTaskRepository tasks, AssetStorage storage, CurrentUser currentUser) {
        this.properties = properties;
        this.inferenceClient = inferenceClient;
        this.tasks = tasks;
        this.storage = storage;
        this.currentUser = currentUser;
    }

    @PostMapping
    public CreateTaskResponse create(@RequestBody CreateTaskRequest request) {
        long userId = currentUser.id();
        if (request == null || request.generatedImageDataUrl() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先生成图片");
        }
        String prompt = request.prompt() == null ? "" : request.prompt().strip();
        if (prompt.isEmpty() || prompt.length() > 800) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供 1~800 字的模型描述");
        }
        Matcher matcher = DATA_URL.matcher(request.generatedImageDataUrl());
        if (!matcher.matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先生成 PNG 或 JPEG 图片");
        }
        boolean png = matcher.group(1).equals("png");
        MediaType contentType = png ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
        byte[] image;
        try {
            image = Base64.getDecoder().decode(matcher.group(2));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "生成图片数据无效");
        }
        if (image.length == 0 || image.length > properties.getMaxImageBytes()) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "生成图片超过服务限制");
        }

        String conceptKey = storage.save(image, png ? "png" : "jpg");
        UUID taskId = UUID.randomUUID();
        GenerationTaskEntity task = new GenerationTaskEntity();
        task.setPublicId(taskId.toString());
        task.setUserId(userId);
        task.setPrompt(prompt);
        task.setConceptKey(conceptKey);
        task.setConceptContentType(contentType.toString());
        task.setStatus("PROCESSING");
        tasks.save(task);

        try {
            JsonNode accepted = inferenceClient.submit(taskId, image, contentType);
            return new CreateTaskResponse(taskId.toString(), accepted.path("status").asString(),
                    "/api/generation/tasks/" + taskId, "/ws/generation/tasks/" + taskId + "/events");
        } catch (RuntimeException exception) {
            task.setStatus("FAILED");
            task.setErrorMessage("无法启动 3D 推理服务");
            tasks.save(task);
            throw exception;
        }
    }

    @GetMapping
    public List<TaskSummary> list() {
        long userId = currentUser.id();
        return tasks.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(task -> new TaskSummary(task.getPublicId(), task.getPrompt(), task.getStatus(),
                        task.getCreatedAt(), task.getModelKey() != null,
                        task.getModelKey() == null ? null : "/api/generation/tasks/" + task.getPublicId() + "/result"))
                .toList();
    }

    @GetMapping("/{taskId}")
    public JsonNode snapshot(@PathVariable UUID taskId) {
        GenerationTaskEntity task = requireTask(taskId);
        JsonNode snapshot = inferenceClient.snapshot(taskId);
        if ("failed".equals(snapshot.path("status").asString()) && !"FAILED".equals(task.getStatus())) {
            task.setStatus("FAILED");
            task.setErrorMessage("3D 模型推理失败");
            tasks.save(task);
        }
        return snapshot;
    }

    @GetMapping("/{taskId}/concept")
    public ResponseEntity<byte[]> concept(@PathVariable UUID taskId) {
        GenerationTaskEntity task = requireTask(taskId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(task.getConceptContentType()))
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(storage.read(task.getConceptKey()));
    }

    @GetMapping("/{taskId}/result")
    public ResponseEntity<byte[]> result(@PathVariable UUID taskId) {
        GenerationTaskEntity task = requireTask(taskId);
        byte[] model;
        if (task.getModelKey() != null) {
            model = storage.read(task.getModelKey());
        } else {
            model = inferenceClient.result(taskId);
            String modelKey = storage.save(model, "glb");
            task.setModelKey(modelKey);
            task.setModelSizeBytes((long) model.length);
            task.setStatus("SUCCEEDED");
            task.setErrorMessage(null);
            tasks.save(task);
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("model/gltf-binary"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"model.glb\"")
                .body(model);
    }

    @GetMapping(value = "/{taskId}/previews/{version}", produces = MediaType.APPLICATION_JSON_VALUE)
    public JsonNode preview(@PathVariable UUID taskId, @PathVariable int version) {
        requireTask(taskId);
        if (version < 1 || version > 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "点云预览版本无效");
        }
        return inferenceClient.preview(taskId, version);
    }

    private GenerationTaskEntity requireTask(UUID taskId) {
        long userId = currentUser.id();
        return tasks.findByPublicIdAndUserId(taskId.toString(), userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "任务不存在"));
    }

    public record CreateTaskRequest(String prompt, String generatedImageDataUrl) {
    }

    public record CreateTaskResponse(String taskId, String status, String snapshotPath, String eventsPath) {
    }

    public record TaskSummary(String taskId, String prompt, String status, Instant createdAt,
            boolean hasModel, String resultPath) {
    }
}
