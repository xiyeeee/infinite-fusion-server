package com.xiye.infinitefusion.generation;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

/** 将浏览器的文字描述交给后端专用文生图 Agent，避免在浏览器暴露 AI 凭据。 */
@RestController
@RequestMapping("/api/generation/images")
public class TextToImageController {
    private static final int MAX_PROMPT_LENGTH = 800;
    private final PythonInferenceClient inferenceClient;

    public TextToImageController(PythonInferenceClient inferenceClient) {
        this.inferenceClient = inferenceClient;
    }

    @PostMapping
    public JsonNode generate(@RequestBody GenerateImageRequest request) {
        if (request == null || request.prompt() == null || request.prompt().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先描述想创造的物品");
        }
        String prompt = request.prompt().strip();
        if (prompt.length() > MAX_PROMPT_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "描述请控制在 800 字以内");
        }
        return inferenceClient.generateImage(prompt);
    }

    public record GenerateImageRequest(String prompt) {}
}
