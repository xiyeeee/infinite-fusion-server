package com.xiye.infinitefusion.generation;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "infinite-fusion.inference")
public class InferenceProperties {
    private String baseUrl = "http://127.0.0.1:8001";
    private String token = "";
    private long maxImageBytes = 10 * 1024 * 1024;
    private long maxModelBytes = 100 * 1024 * 1024;
    private List<String> allowedOrigins = new ArrayList<>(List.of("http://localhost:5173", "http://127.0.0.1:5173"));

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public long getMaxImageBytes() {
        return maxImageBytes;
    }

    public void setMaxImageBytes(long maxImageBytes) {
        this.maxImageBytes = maxImageBytes;
    }

    public long getMaxModelBytes() {
        return maxModelBytes;
    }

    public void setMaxModelBytes(long maxModelBytes) {
        this.maxModelBytes = maxModelBytes;
    }

    public List<String> getAllowedOrigins() {
        return allowedOrigins;
    }

    public void setAllowedOrigins(List<String> allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }
}
