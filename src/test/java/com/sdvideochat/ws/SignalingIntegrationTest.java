package com.sdvideochat.ws;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = { "chat.max-participants=3", "chat.data-dir=build/test-data/${random.uuid}" })
class SignalingIntegrationTest {

	@Value("${local.server.port}")
	int port;

	@Autowired
	JsonMapper json;

	private final HttpClient http = HttpClient.newHttpClient();

	@Test
	void roomPageAndApi() throws Exception {
		String roomId = createRoom();
		var room = http.send(HttpRequest.newBuilder(uri("http", "/api/rooms/" + roomId)).build(),
				HttpResponse.BodyHandlers.ofString());
		assertThat(room.statusCode()).isEqualTo(200);
		assertThat(json.readTree(room.body()).get("maxParticipants").asInt()).isEqualTo(3);

		var missing = http.send(HttpRequest.newBuilder(uri("http", "/api/rooms/nope")).build(),
				HttpResponse.BodyHandlers.discarding());
		assertThat(missing.statusCode()).isEqualTo(404);

		var page = http.send(HttpRequest.newBuilder(uri("http", "/room/" + roomId)).build(),
				HttpResponse.BodyHandlers.ofString());
		assertThat(page.statusCode()).isEqualTo(200);
		assertThat(page.body()).contains("/js/room.js");
	}

	@Test
	void groupSignalingChatAndLeave() throws Exception {
		String roomId = createRoom();

		Client alice = connect(roomId);
		alice.send("{\"type\":\"join\",\"name\":\"Alice\",\"audio\":true,\"video\":true}");
		JsonNode aliceWelcome = alice.next("welcome");
		String aliceId = aliceWelcome.get("selfId").asString();
		assertThat(aliceWelcome.get("peers")).isEmpty();
		assertThat(aliceWelcome.get("iceServers")).isNotEmpty();

		alice.send("{\"type\":\"chat\",\"text\":\"  привет  \"}");
		assertThat(alice.next("chat").get("message").get("text").asString()).isEqualTo("привет");

		Client bob = connect(roomId);
		bob.send("{\"type\":\"join\",\"name\":\"Bob\",\"audio\":false,\"video\":true}");
		JsonNode bobWelcome = bob.next("welcome");
		String bobId = bobWelcome.get("selfId").asString();
		assertThat(bobWelcome.get("peers").get(0).get("name").asString()).isEqualTo("Alice");
		assertThat(bobWelcome.get("history").get(0).get("text").asString()).isEqualTo("привет");
		assertThat(alice.next("peer-joined").get("peer").get("id").asString()).isEqualTo(bobId);

		Client carol = connect(roomId);
		carol.send("{\"type\":\"join\",\"name\":\"Carol\"}");
		assertThat(carol.next("welcome").get("peers")).hasSize(2);
		alice.next("peer-joined");
		bob.next("peer-joined");

		// Room is full now
		Client dave = connect(roomId);
		dave.send("{\"type\":\"join\",\"name\":\"Dave\"}");
		assertThat(dave.next("error").get("code").asString()).isEqualTo("ROOM_FULL");

		// Signal is delivered only to the addressee, with sender id
		bob.send("{\"type\":\"signal\",\"to\":\"" + aliceId + "\",\"data\":{\"description\":{\"type\":\"offer\",\"sdp\":\"x\"}}}");
		JsonNode signal = alice.next("signal");
		assertThat(signal.get("from").asString()).isEqualTo(bobId);
		assertThat(signal.get("data").get("description").get("type").asString()).isEqualTo("offer");

		bob.send("{\"type\":\"state\",\"audio\":true,\"video\":false}");
		JsonNode peerState = alice.next("peer-state");
		assertThat(peerState.get("id").asString()).isEqualTo(bobId);
		assertThat(peerState.get("video").asBoolean()).isFalse();

		bob.close();
		assertThat(alice.next("peer-left").get("id").asString()).isEqualTo(bobId);
		assertThat(carol.next("peer-left").get("id").asString()).isEqualTo(bobId);
	}

	@Test
	void permanentRoomLifecycle() throws Exception {
		var res = http.send(HttpRequest.newBuilder(uri("http", "/api/rooms"))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"Тест Комната\",\"permanent\":true}"))
			.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(res.statusCode()).isEqualTo(201);
		JsonNode created = json.readTree(res.body());
		String id = created.get("id").asString();
		String ownerKey = created.get("ownerKey").asString();
		assertThat(id).isEqualTo("test-komnata");

		var dup = http.send(HttpRequest.newBuilder(uri("http", "/api/rooms"))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"тест комната\",\"permanent\":true}"))
			.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(dup.statusCode()).isEqualTo(409);
		assertThat(json.readTree(dup.body()).get("code").asString()).isEqualTo("NAME_TAKEN");

		var list = http.send(HttpRequest.newBuilder(uri("http", "/api/rooms")).build(),
				HttpResponse.BodyHandlers.ofString());
		JsonNode rooms = json.readTree(list.body());
		assertThat(rooms).hasSize(1);
		assertThat(rooms.get(0).get("name").asString()).isEqualTo("Тест Комната");
		assertThat(rooms.get(0).has("ownerKey")).isFalse();

		Client alice = connect(id);
		alice.send("{\"type\":\"join\",\"name\":\"Alice\"}");
		alice.next("welcome");

		var forbidden = http.send(HttpRequest.newBuilder(uri("http", "/api/rooms/" + id)).DELETE().build(),
				HttpResponse.BodyHandlers.discarding());
		assertThat(forbidden.statusCode()).isEqualTo(403);

		var deleted = http.send(
				HttpRequest.newBuilder(uri("http", "/api/rooms/" + id)).header("X-Owner-Key", ownerKey).DELETE().build(),
				HttpResponse.BodyHandlers.discarding());
		assertThat(deleted.statusCode()).isEqualTo(204);
		assertThat(alice.next("error").get("code").asString()).isEqualTo("ROOM_DELETED");
	}

	@Test
	void creatorTogglesTurnsInTemporaryRoomAndParticipantsAreNotified() throws Exception {
		var res = http.send(HttpRequest.newBuilder(uri("http", "/api/rooms"))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString("{}"))
			.build(), HttpResponse.BodyHandlers.ofString());
		JsonNode created = json.readTree(res.body());
		String id = created.get("id").asString();
		String ownerKey = created.get("ownerKey").asString();
		assertThat(created.get("bypass").asBoolean()).isFalse();

		Client alice = connect(id);
		alice.send("{\"type\":\"join\",\"name\":\"Alice\"}");
		alice.next("welcome");

		var forbidden = http.send(HttpRequest.newBuilder(uri("http", "/api/rooms/" + id))
			.header("Content-Type", "application/json")
			.method("PATCH", HttpRequest.BodyPublishers.ofString("{\"bypass\":true}"))
			.build(), HttpResponse.BodyHandlers.discarding());
		assertThat(forbidden.statusCode()).isEqualTo(403);

		var patched = http.send(HttpRequest.newBuilder(uri("http", "/api/rooms/" + id))
			.header("Content-Type", "application/json")
			.header("X-Owner-Key", ownerKey)
			.method("PATCH", HttpRequest.BodyPublishers.ofString("{\"bypass\":true}"))
			.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(patched.statusCode()).isEqualTo(200);
		assertThat(json.readTree(patched.body()).get("bypass").asBoolean()).isTrue();
		JsonNode settings = alice.next("room");
		assertThat(settings.get("bypass").asBoolean()).isTrue();
		assertThat(settings.has("iceServers")).isTrue();
	}

	@Test
	void unknownRoomIsRejected() throws Exception {
		Client client = connect("does-not-exist");
		assertThat(client.next("error").get("code").asString()).isEqualTo("ROOM_NOT_FOUND");
	}

	private String createRoom() throws Exception {
		var res = http.send(HttpRequest.newBuilder(uri("http", "/api/rooms"))
			.POST(HttpRequest.BodyPublishers.noBody())
			.build(), HttpResponse.BodyHandlers.ofString());
		assertThat(res.statusCode()).isEqualTo(201);
		return json.readTree(res.body()).get("id").asString();
	}

	private URI uri(String scheme, String path) {
		return URI.create(scheme + "://localhost:" + port + path);
	}

	private Client connect(String roomId) throws Exception {
		var client = new Client();
		client.ws = http.newWebSocketBuilder()
			.header("Origin", "http://localhost:" + port)
			.buildAsync(uri("ws", "/ws/rooms/" + roomId), client)
			.get(5, TimeUnit.SECONDS);
		return client;
	}

	private final class Client implements WebSocket.Listener {

		private final BlockingQueue<JsonNode> inbox = new LinkedBlockingQueue<>();
		private final StringBuilder partial = new StringBuilder();
		WebSocket ws;

		void send(String text) {
			ws.sendText(text, true).join();
		}

		void close() {
			ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye").join();
		}

		/** Next message of the given type, skipping others. */
		JsonNode next(String type) throws InterruptedException {
			long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
			while (true) {
				JsonNode msg = inbox.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
				assertThat(msg).as("waiting for '%s'", type).isNotNull();
				if (type.equals(msg.get("type").asString())) {
					return msg;
				}
			}
		}

		@Override
		public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
			partial.append(data);
			if (last) {
				inbox.add(json.readTree(partial.toString()));
				partial.setLength(0);
			}
			webSocket.request(1);
			return null;
		}

	}

}
