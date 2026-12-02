package com.xiye.infinitefusion.generation;

import com.xiye.infinitefusion.auth.CurrentUser;
import com.xiye.infinitefusion.storage.AssetStorage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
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
    private final PythonInferenceClient inferenceClient;
    private final GenerationTaskRepository tasks;
    private final GenerationTaskService generationTaskService;
    private final AssetStorage storage;
    private final CurrentUser currentUser;

    public PointCloudGenerationController(PythonInferenceClient inferenceClient, GenerationTaskRepository tasks,
            GenerationTaskService generationTaskService, AssetStorage storage, CurrentUser currentUser) {
        this.inferenceClient = inferenceClient;
        this.tasks = tasks;
        this.generationTaskService = generationTaskService;
        this.storage = storage;
        this.currentUser = currentUser;
    }

    @PostMapping
    public CreateTaskResponse create(@RequestBody CreateTaskRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先生成图片");
        }
        GenerationTaskService.CreatedTask created = generationTaskService.createFromImageDataUrl(
                currentUser.id(), request.prompt(), request.generatedImageDataUrl());
        String taskId = created.taskId();
        return new CreateTaskResponse(taskId, created.status(),
                "/api/generation/tasks/" + taskId, "/ws/generation/tasks/" + taskId + "/events");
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

    /** 根据任务描述生成动效方案；方案由 Python Agent 选择，前端只负责播放。 */
    @GetMapping(value = "/{taskId}/animation", produces = MediaType.APPLICATION_JSON_VALUE)
    public JsonNode animation(@PathVariable UUID taskId) {
        GenerationTaskEntity task = requireTask(taskId);
        return inferenceClient.planAnimation(task.getPrompt());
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
