package com.sdvideochat.config;

import com.sdvideochat.config.ChatProperties.IceServer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Список ICE-серверов для участника: STUN из настроек плюс TURN с временными учётными данными
 * по схеме «TURN REST API» (coturn {@code use-auth-secret}):
 * {@code username = "<unix-время истечения>:<id участника>"},
 * {@code credential = base64(HMAC-SHA1(secret, username))}.
 */
@Component
public class IceServers {

	private final ChatProperties properties;
	private final Clock clock;

	@Autowired
	public IceServers(ChatProperties properties) {
		this(properties, Clock.systemUTC());
	}

	IceServers(ChatProperties properties, Clock clock) {
		this.properties = properties;
		this.clock = clock;
	}

	public List<IceServer> forParticipant(String participantId) {
		return forParticipant(participantId, false);
	}

	/**
	 * @param bypass режим TURN/TLS: только TURN поверх TLS (браузер при этом
	 * шлёт всё через него, см. {@link #bypassAvailable()})
	 */
	public List<IceServer> forParticipant(String participantId, boolean bypass) {
		var turn = properties.turn();
		if (bypass && turn.tlsEnabled()) {
			return List.of(credentials(turn.tlsUrls(), participantId));
		}
		if (!turn.enabled()) {
			return properties.iceServers();
		}
		var result = new ArrayList<>(properties.iceServers());
		result.add(credentials(turn.urls(), participantId));
		return result;
	}

	public boolean bypassAvailable() {
		return properties.turn().tlsEnabled();
	}

	private IceServer credentials(List<String> urls, String participantId) {
		var turn = properties.turn();
		long expiresAt = clock.instant().plus(turn.credentialTtl()).getEpochSecond();
		String username = expiresAt + ":" + participantId;
		return new IceServer(urls, username, hmacSha1Base64(turn.secret(), username));
	}

	static String hmacSha1Base64(String secret, String data) {
		try {
			var mac = Mac.getInstance("HmacSHA1");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
			return Base64.getEncoder().encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException("HmacSHA1 недоступен", e);
		}
	}

}
