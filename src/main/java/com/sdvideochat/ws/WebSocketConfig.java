package com.sdvideochat.ws;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

	private final SignalingHandler signalingHandler;

	public WebSocketConfig(SignalingHandler signalingHandler) {
		this.signalingHandler = signalingHandler;
	}

	@Override
	public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
		// Разрешён только тот же origin, с которого отдан фронт (по умолчанию в Spring).
		registry.addHandler(signalingHandler, "/ws/rooms/*");
	}

	@Bean
	public ServletServerContainerFactoryBean createWebSocketContainer() {
		var container = new ServletServerContainerFactoryBean();
		// SDP-описания WebRTC бывают больше стандартных 8 КБ
		container.setMaxTextMessageBufferSize(64 * 1024);
		// Клиент шлёт ping каждые 25 секунд
		container.setMaxSessionIdleTimeout(90_000L);
		return container;
	}

}
