package com.xiye.infinitefusion.generation;

import com.xiye.infinitefusion.auth.CurrentUser;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 接收用户选中的模型，交给融合 Agent 生成新物品并返回可订阅的 3D 任务。 */
@RestController
@RequestMapping("/api/generation/fusions")
public class FusionController {
    private final FusionService fusionService;
    private final CurrentUser currentUser;

    public FusionController(FusionService fusionService, CurrentUser currentUser) {
        this.fusionService = fusionService;
        this.currentUser = currentUser;
    }

    @PostMapping
    public FuseResponse fuse(@RequestBody FuseRequest request) {
        FusionService.FusedTask fused = fusionService.fuse(currentUser.id(),
                request == null ? null : request.taskIds());
        String taskId = fused.taskId();
        return new FuseResponse(taskId, fused.status(), fused.prompt(),
                "/api/generation/tasks/" + taskId, "/ws/generation/tasks/" + taskId + "/events");
    }

    public record FuseRequest(List<String> taskIds) {
    }

    public record FuseResponse(String taskId, String status, String prompt, String snapshotPath, String eventsPath) {
    }
}
