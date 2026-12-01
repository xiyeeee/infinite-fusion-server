package com.xiye.infinitefusion.generation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

/** 编排融合流程：校验用户所选模型 → 融合提示词 → 文生图 → 提交图生 3D。 */
@Service
public class FusionService {
    public static final int MIN_ITEMS = 2;
    public static final int MAX_ITEMS = 3;

    private final GenerationTaskRepository tasks;
    private final PythonInferenceClient inferenceClient;
    private final GenerationTaskService generationTaskService;

    public FusionService(GenerationTaskRepository tasks, PythonInferenceClient inferenceClient,
            GenerationTaskService generationTaskService) {
        this.tasks = tasks;
        this.inferenceClient = inferenceClient;
        this.generationTaskService = generationTaskService;
    }

    public FusedTask fuse(long userId, List<String> taskIds) {
        validateSelection(taskIds);
        List<String> prompts = new ArrayList<>();
        for (String taskId : taskIds) {
            GenerationTaskEntity task = tasks.findByPublicIdAndUserId(taskId, userId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "待融合模型不存在"));
            if ("FAILED".equals(task.getStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "存在生成失败的模型，无法融合");
            }
            String prompt = task.getPrompt() == null ? "" : task.getPrompt().strip();
            if (prompt.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "待融合模型缺少描述");
            }
            prompts.add(prompt);
        }

        JsonNode fused = inferenceClient.fusePrompt(prompts);
        String fusedPrompt = fused.path("prompt").asString().strip();
        if (fusedPrompt.isEmpty() || fusedPrompt.length() > 800) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "融合提示词无效");
        }

        JsonNode image = inferenceClient.generateImage(fusedPrompt);
        String imageDataUrl = image.path("imageDataUrl").asString();
        GenerationTaskService.CreatedTask created = generationTaskService.createFromImageDataUrl(
                userId, fusedPrompt, imageDataUrl);
        return new FusedTask(created.taskId(), created.status(), fusedPrompt);
    }

    private void validateSelection(List<String> taskIds) {
        if (taskIds == null || taskIds.size() < MIN_ITEMS || taskIds.size() > MAX_ITEMS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择 2~3 个已完成模型进行融合");
        }
        if (new HashSet<>(taskIds).size() != taskIds.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请勿重复选择同一个模型");
        }
        for (String taskId : taskIds) {
            if (taskId == null || taskId.isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "待融合模型标识无效");
            }
        }
    }

    public record FusedTask(String taskId, String status, String prompt) {
    }
}
