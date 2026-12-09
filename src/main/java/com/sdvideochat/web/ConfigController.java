package com.sdvideochat.web;

import com.sdvideochat.config.IceServers;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ConfigController {

	private final IceServers iceServers;

	public ConfigController(IceServers iceServers) {
		this.iceServers = iceServers;
	}

	/** Что умеет сервер: {@code bypassAvailable} — настроен ли TURN поверх TLS (режим TURN/TLS). */
	@GetMapping("/api/config")
	public Map<String, Boolean> config() {
		return Map.of("bypassAvailable", iceServers.bypassAvailable());
	}

}
