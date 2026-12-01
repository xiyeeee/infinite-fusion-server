package com.xiye.infinitefusion.generation;

import com.xiye.infinitefusion.storage.AssetStorage;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

/** 把已生成的概念图保存为任务并提交给 Python 图生 3D 服务，供普通创作和融合复用。 */
@Service
public class GenerationTaskService {
    private static final Pattern DATA_URL = Pattern.compile("^data:image/(png|jpeg);base64,([A-Za-z0-9+/=]+)$");
    private static final int MAX_PROMPT_LENGTH = 800;

    private final InferenceProperties properties;
    private final PythonInferenceClient inferenceClient;
    private final GenerationTaskRepository tasks;
    private final AssetStorage storage;

    public GenerationTaskService(InferenceProperties properties, PythonInferenceClient inferenceClient,
            GenerationTaskRepository tasks, AssetStorage storage) {
        this.properties = properties;
        this.inferenceClient = inferenceClient;
        this.tasks = tasks;
        this.storage = storage;
    }

    /**
     * 校验概念图 Data URL、落库任务并提交图生 3D。返回的任务状态来自 Python 服务。
     */
    public CreatedTask createFromImageDataUrl(long userId, String prompt, String generatedImageDataUrl) {
        if (generatedImageDataUrl == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先生成图片");
        }
        String normalizedPrompt = prompt == null ? "" : prompt.strip();
        if (normalizedPrompt.isEmpty() || normalizedPrompt.length() > MAX_PROMPT_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供 1~800 字的模型描述");
        }
        Matcher matcher = DATA_URL.matcher(generatedImageDataUrl);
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
        task.setPrompt(normalizedPrompt);
        task.setConceptKey(conceptKey);
        task.setConceptContentType(contentType.toString());
        task.setStatus("PROCESSING");
        tasks.save(task);

        try {
            JsonNode accepted = inferenceClient.submit(taskId, image, contentType);
            return new CreatedTask(taskId.toString(), accepted.path("status").asString());
        } catch (RuntimeException exception) {
            task.setStatus("FAILED");
            task.setErrorMessage("无法启动 3D 推理服务");
            tasks.save(task);
            throw exception;
        }
    }

    public record CreatedTask(String taskId, String status) {
    }
}
