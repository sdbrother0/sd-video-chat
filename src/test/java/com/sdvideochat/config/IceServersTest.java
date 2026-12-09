package com.sdvideochat.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdvideochat.config.ChatProperties.Turn;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class IceServersTest {

	private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

	@Test
	void withoutTurnReturnsOnlyStun() {
		var props = new ChatProperties(8, 10, Duration.ofHours(1), null, null, null, 50);
		var servers = new IceServers(props, clock).forParticipant("p1");
		assertThat(servers).singleElement().satisfies(s -> {
			assertThat(s.urls()).allMatch(u -> u.startsWith("stun:"));
			assertThat(s.username()).isNull();
		});
	}

	@Test
	void turnCredentialsFollowCoturnRestApi() {
		var turn = new Turn(List.of("turn:example.org:3478?transport=udp"), "s3cret", Duration.ofHours(12), null);
		var props = new ChatProperties(8, 10, Duration.ofHours(1), null, turn, null, 50);

		var servers = new IceServers(props, clock).forParticipant("p1");

		assertThat(servers).hasSize(2);
		var turnServer = servers.get(1);
		assertThat(turnServer.urls()).containsExactly("turn:example.org:3478?transport=udp");
		// Эталон посчитан независимо: python hmac.new(b"s3cret", b"1767268800:p1", sha1) -> base64
		assertThat(turnServer.username()).isEqualTo("1767268800:p1");
		assertThat(turnServer.credential()).isEqualTo("Rv1KddYN3VDZktMb1PNIOGyjX4k=");
	}

	@Test
	void turnWithoutSecretIsDisabled() {
		var turn = new Turn(List.of("turn:example.org:3478"), " ", Duration.ofHours(12), null);
		var props = new ChatProperties(8, 10, Duration.ofHours(1), null, turn, null, 50);
		assertThat(new IceServers(props, clock).forParticipant("p1")).hasSize(1);
	}

	@Test
	void bypassRoomsGetOnlyTurnOverTls() {
		var turn = new Turn(List.of("turn:example.org:3478?transport=udp"), "s3cret", Duration.ofHours(12),
				List.of("turns:turn.example.org:443?transport=tcp", " "));
		var ice = new IceServers(new ChatProperties(8, 10, Duration.ofHours(1), null, turn, null, 50), clock);
		assertThat(ice.bypassAvailable()).isTrue();
		assertThat(ice.forParticipant("p1", true)).singleElement().satisfies(s -> {
			assertThat(s.urls()).containsExactly("turns:turn.example.org:443?transport=tcp");
			assertThat(s.credential()).isEqualTo("Rv1KddYN3VDZktMb1PNIOGyjX4k=");
		});
		assertThat(ice.forParticipant("p1", false)).hasSize(2);
	}

	@Test
	void bypassUnavailableWithoutTlsUrls() {
		var turn = new Turn(List.of("turn:example.org:3478"), "s3cret", Duration.ofHours(12), List.of(""));
		var ice = new IceServers(new ChatProperties(8, 10, Duration.ofHours(1), null, turn, null, 50), clock);
		assertThat(ice.bypassAvailable()).isFalse();
		assertThat(ice.forParticipant("p1", true)).hasSize(2);
	}

}
