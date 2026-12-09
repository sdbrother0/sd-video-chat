package com.sdvideochat.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Настройки чата из application.properties (префикс {@code chat}).
 */
@ConfigurationProperties("chat")
public record ChatProperties(
		@DefaultValue("8") int maxParticipants,
		@DefaultValue("200") int historySize,
		@DefaultValue("24h") Duration emptyRoomTtl,
		List<IceServer> iceServers,
		@DefaultValue Turn turn,
		@DefaultValue("data") Path dataDir,
		@DefaultValue("50") int maxPermanentRooms) {

	public ChatProperties {
		if (dataDir == null) {
			dataDir = Path.of("data");
		}
		if (iceServers == null || iceServers.isEmpty()) {
			iceServers = List.of(new IceServer(List.of("stun:stun.l.google.com:19302"), null, null));
		}
		if (turn == null) {
			turn = new Turn(List.of(), null, Duration.ofHours(12), List.of());
		}
	}

	/** Описание ICE-сервера в формате RTCIceServer браузера. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record IceServer(List<String> urls, String username, String credential) {
	}

	/**
	 * Собственный TURN-сервер (coturn с {@code use-auth-secret}). Каждый участник получает
	 * временные логин и пароль, подписанные общим секретом. Если urls или secret не заданы,
	 * TURN не используется.
	 *
	 * @param urls адреса TURN, например {@code turn:example.org:3478?transport=udp}
	 * @param secret общий секрет, тот же, что {@code static-auth-secret} в coturn
	 * @param credentialTtl сколько действуют выданные учётные данные
	 * @param tlsUrls TURN поверх TLS на 443 порту для комнат в режиме TURN/TLS, например
	 * {@code turns:turn.example.org:443?transport=tcp}.
	 */
	public record Turn(List<String> urls, String secret, @DefaultValue("12h") Duration credentialTtl,
			List<String> tlsUrls) {

		public Turn {
			urls = nonBlank(urls);
			tlsUrls = nonBlank(tlsUrls);
		}

		public boolean enabled() {
			return !urls.isEmpty() && secret != null && !secret.isBlank();
		}

		/** Можно ли включать режим TURN/TLS. */
		public boolean tlsEnabled() {
			return !tlsUrls.isEmpty() && secret != null && !secret.isBlank();
		}

		// Пустая переменная окружения (CHAT_TURN_TLS_URLS_0="") даёт список из одной пустой строки
		private static List<String> nonBlank(List<String> list) {
			return list == null ? List.of() : list.stream().filter(s -> s != null && !s.isBlank()).toList();
		}

	}

}
