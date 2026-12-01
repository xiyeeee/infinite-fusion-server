package com.xiye.infinitefusion.generation;

import java.util.Base64;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

/** 将文生图结果交给 Python 图生 3D 服务；浏览器不需要上传本地文件。 */
@RestController
@RequestMapping("/api/generation/tasks")
public class PointCloudGenerationController {
    private static final Pattern DATA_URL = Pattern.compile("^data:image/(png|jpeg);base64,([A-Za-z0-9+/=]+)$");
    private final InferenceProperties properties;
    private final PythonInferenceClient inferenceClient;

    public PointCloudGenerationController(InferenceProperties properties, PythonInferenceClient inferenceClient) {
        this.properties = properties;
        this.inferenceClient = inferenceClient;
    }

    @PostMapping
    public CreateTaskResponse create(@RequestBody CreateTaskRequest request) {
        if (request == null || request.generatedImageDataUrl() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先生成图片");
        }
        Matcher matcher = DATA_URL.matcher(request.generatedImageDataUrl());
        if (!matcher.matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先生成 PNG 或 JPEG 图片");
        }
        MediaType contentType = matcher.group(1).equals("png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
        byte[] image;
        try {
            image = Base64.getDecoder().decode(matcher.group(2));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "生成图片数据无效");
        }
        if (image.length == 0 || image.length > properties.getMaxImageBytes()) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "生成图片超过服务限制");
        }

        UUID taskId = UUID.randomUUID();
        JsonNode accepted = inferenceClient.submit(taskId, image, contentType);
        return new CreateTaskResponse(taskId.toString(), accepted.path("status").asString(),
                "/api/generation/tasks/" + taskId, "/ws/generation/tasks/" + taskId + "/events");
    }

    @GetMapping("/{taskId}")
    public JsonNode snapshot(@PathVariable UUID taskId) {
        return inferenceClient.snapshot(taskId);
    }

    @GetMapping("/{taskId}/result")
    public ResponseEntity<byte[]> result(@PathVariable UUID taskId) {
        byte[] model = inferenceClient.result(taskId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("model/gltf-binary"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"model.glb\"")
                .body(model);
    }

    @GetMapping(value = "/{taskId}/previews/{version}", produces = MediaType.APPLICATION_JSON_VALUE)
    public JsonNode preview(@PathVariable UUID taskId, @PathVariable int version) {
        if (version < 1 || version > 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "点云预览版本无效");
        }
        return inferenceClient.preview(taskId, version);
    }

    public record CreateTaskRequest(String generatedImageDataUrl) {}

    public record CreateTaskResponse(String taskId, String status, String snapshotPath, String eventsPath) {}
}
