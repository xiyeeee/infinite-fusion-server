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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class InfiniteFusionServerApplicationTests {
    private static final Pattern TOKEN = Pattern.compile("\"token\":\"([^\"]+)\"");
    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Test
    void contextLoads() {
    }

    @Test
    void emailLoginAutoRegistersThenReusesAccount() throws Exception {
        String email = "alice-" + UUID.randomUUID() + "@example.com";
        String body = "{\"email\":\"" + email + "\",\"password\":\"secret123\"}";

        HttpResponse<String> first = post("/api/auth/email", body, null);
        assertEquals(200, first.statusCode());
        assertTrue(first.body().contains("\"created\":true"));
        assertTrue(first.body().contains("\"username\":\"alice_"));
        String token = token(first.body());

        HttpResponse<String> second = post("/api/auth/email", body, null);
        assertEquals(200, second.statusCode());
        assertTrue(second.body().contains("\"created\":false"));

        HttpResponse<String> wrongPassword = post("/api/auth/email",
                "{\"email\":\"" + email + "\",\"password\":\"wrong-password\"}", null);
        assertEquals(401, wrongPassword.statusCode());

        HttpResponse<String> me = get("/api/auth/me", token);
        assertEquals(200, me.statusCode());
        assertTrue(me.body().contains(email));
    }

    @Test
    void generationRequiresAuthenticationAndRejectsInvalidBody() throws Exception {
        HttpResponse<String> anonymous = get("/api/generation/tasks", null);
        assertEquals(401, anonymous.statusCode());

        String token = login();
        HttpResponse<String> authorized = get("/api/generation/tasks", token);
        assertEquals(200, authorized.statusCode());
        assertEquals("[]", authorized.body());

        HttpResponse<String> invalid = post("/api/generation/tasks", "{\"generatedImageDataUrl\":\"invalid\"}", token);
        assertEquals(400, invalid.statusCode());
    }

    @Test
    void animationPlanRequiresAuthenticationAndOwnedTask() throws Exception {
        UUID taskId = UUID.randomUUID();
        HttpResponse<String> anonymous = get("/api/generation/tasks/" + taskId + "/animation", null);
        assertEquals(401, anonymous.statusCode());

        String token = login();
        HttpResponse<String> missing = get("/api/generation/tasks/" + taskId + "/animation", token);
        assertEquals(404, missing.statusCode());
    }

    @Test
    void rejectsBlankTextToImagePrompt() throws Exception {
        String token = login();
        HttpResponse<String> response = post("/api/generation/images", "{\"prompt\":\"   \"}", token);
        assertEquals(400, response.statusCode());
    }

    @Test
    void fusionRequiresAuthenticationAndValidSelection() throws Exception {
        HttpResponse<String> anonymous = post("/api/generation/fusions",
                "{\"taskIds\":[\"" + UUID.randomUUID() + "\",\"" + UUID.randomUUID() + "\"]}", null);
        assertEquals(401, anonymous.statusCode());

        String token = login();
        HttpResponse<String> tooFew = post("/api/generation/fusions",
                "{\"taskIds\":[\"" + UUID.randomUUID() + "\"]}", token);
        assertEquals(400, tooFew.statusCode());

        String repeated = UUID.randomUUID().toString();
        HttpResponse<String> duplicate = post("/api/generation/fusions",
                "{\"taskIds\":[\"" + repeated + "\",\"" + repeated + "\"]}", token);
        assertEquals(400, duplicate.statusCode());

        HttpResponse<String> missingModel = post("/api/generation/fusions",
                "{\"taskIds\":[\"" + UUID.randomUUID() + "\",\"" + UUID.randomUUID() + "\"]}", token);
        assertEquals(404, missingModel.statusCode());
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
            PythonInferenceClient inferenceClient = client(pythonStub);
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
            PythonInferenceClient inferenceClient = client(pythonStub);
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

    private PythonInferenceClient client(HttpServer stub) {
        InferenceProperties properties = new InferenceProperties();
        properties.setBaseUrl("http://127.0.0.1:" + stub.getAddress().getPort());
        properties.setToken("test-inference-token");
        return new PythonInferenceClient(properties);
    }

    private String login() throws Exception {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        HttpResponse<String> response = post("/api/auth/email",
                "{\"email\":\"" + email + "\",\"password\":\"secret123\"}", null);
        assertEquals(200, response.statusCode());
        return token(response.body());
    }

    private String token(String body) {
        Matcher matcher = TOKEN.matcher(body);
        assertTrue(matcher.find(), "登录响应缺少 token");
        return matcher.group(1);
    }

    private HttpResponse<String> post(String path, String body, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
