package com.xiye.infinitefusion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import com.xiye.infinitefusion.generation.InferenceProperties;
import com.xiye.infinitefusion.generation.PythonInferenceClient;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.autoconfigure.exclude="
                + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration")
class InfiniteFusionServerApplicationTests {
    @LocalServerPort
    private int port;

    @Test
    void contextLoads() {
    }

    @Test
    void rejectsRequestWithoutGeneratedImage() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/generation/tasks"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"generatedImageDataUrl\":\"invalid\"}"))
                .build();

        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(400, response.statusCode());
    }

    @Test
    void rejectsBlankTextToImagePrompt() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/generation/images"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"prompt\":\"   \"}"))
                .build();

        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(400, response.statusCode());
    }

    @Test
    void downloadsFinalGlbFromPythonInference() throws Exception {
        UUID taskId = UUID.randomUUID();
        byte[] glb = new byte[]{0x67, 0x6c, 0x54, 0x46, 1, 2, 3};
        AtomicReference<String> authorization = new AtomicReference<>();
        HttpServer pythonStub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        pythonStub.createContext("/api/v1/tasks/" + taskId + "/result", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getResponseHeaders().set("Content-Type", "model/gltf-binary");
            exchange.sendResponseHeaders(200, glb.length);
            exchange.getResponseBody().write(glb);
            exchange.close();
        });
        pythonStub.start();

        try {
            InferenceProperties properties = new InferenceProperties();
            properties.setBaseUrl("http://127.0.0.1:" + pythonStub.getAddress().getPort());
            properties.setToken("test-inference-token");
            PythonInferenceClient inferenceClient = new PythonInferenceClient(properties);

            byte[] result = inferenceClient.result(taskId);

            assertEquals("Bearer test-inference-token", authorization.get());
            assertTrue(java.util.Arrays.equals(glb, result));
        } finally {
            pythonStub.stop(0);
        }
    }

    @Test
    void submitsMultipartImageToPythonInference() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        UUID taskId = UUID.randomUUID();
        HttpServer pythonStub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        pythonStub.createContext("/api/v1/tasks", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1));
            byte[] responseBody = ("{\"taskId\":\"" + taskId + "\",\"status\":\"queued\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(202, responseBody.length);
            exchange.getResponseBody().write(responseBody);
            exchange.close();
        });
        pythonStub.start();

        try {
            InferenceProperties properties = new InferenceProperties();
            properties.setBaseUrl("http://127.0.0.1:" + pythonStub.getAddress().getPort());
            properties.setToken("test-inference-token");
            PythonInferenceClient inferenceClient = new PythonInferenceClient(properties);

            inferenceClient.submit(taskId, new byte[]{1, 2, 3}, MediaType.IMAGE_PNG);

            assertEquals("Bearer test-inference-token", authorization.get());
            assertTrue(contentType.get().startsWith("multipart/form-data"));
            assertTrue(contentType.get().contains("boundary="));
            assertTrue(requestBody.get().contains(taskId.toString()));
            assertTrue(requestBody.get().contains("name=\"image\"; filename=\"generated.png\""));
            assertTrue(requestBody.get().contains("name=\"parameters\""));
        } finally {
            pythonStub.stop(0);
        }
    }

}
