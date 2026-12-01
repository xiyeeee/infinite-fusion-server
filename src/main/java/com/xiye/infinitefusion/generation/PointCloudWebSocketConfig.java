package com.xiye.infinitefusion.generation;

import com.xiye.infinitefusion.auth.AuthHandshakeInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

@Configuration
@EnableWebSocket
public class PointCloudWebSocketConfig implements WebSocketConfigurer {
    private final PythonEventRelayHandler relayHandler;
    private final InferenceProperties properties;
    private final AuthHandshakeInterceptor authInterceptor;

    public PointCloudWebSocketConfig(PythonEventRelayHandler relayHandler, InferenceProperties properties,
            AuthHandshakeInterceptor authInterceptor) {
        this.relayHandler = relayHandler;
        this.properties = properties;
        this.authInterceptor = authInterceptor;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(relayHandler, "/ws/generation/tasks/{taskId}/events")
                .addInterceptors(authInterceptor)
                .setAllowedOrigins(properties.getAllowedOrigins().toArray(String[]::new));
    }

    @Bean
    public ServletServerContainerFactoryBean webSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(2 * 1024 * 1024);
        container.setMaxBinaryMessageBufferSize(1024 * 1024);
        return container;
    }
}
