package com.sdvideochat.ws;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.sdvideochat.config.ChatProperties.IceServer;
import com.sdvideochat.room.ChatMessage;
import com.sdvideochat.room.Participant.PeerInfo;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Протокол WebSocket. Каждое сообщение — JSON с полем {@code type}.
 */
final class Messages {

	private Messages() {
	}

	/**
	 * Сообщение от клиента. Используемые поля зависят от типа:
	 * <ul>
	 * <li>{@code join}: name, audio, video</li>
	 * <li>{@code signal}: to, data (SDP или ICE-кандидат, сервер их не разбирает)</li>
	 * <li>{@code chat}: text</li>
	 * <li>{@code state}: audio, video</li>
	 * <li>{@code ping}</li>
	 * </ul>
	 */
	@JsonIgnoreProperties(ignoreUnknown = true)
	record ClientMessage(String type, String name, String to, JsonNode data, String text, Boolean audio,
			Boolean video) {
	}

	/**
	 * @param relayOnly браузер должен слать медиа только через TURN (режим TURN/TLS)
	 */
	record Welcome(String type, String selfId, String roomId, List<PeerInfo> peers, List<ChatMessage> history,
			List<IceServer> iceServers, boolean relayOnly) {

		Welcome(String selfId, String roomId, List<PeerInfo> peers, List<ChatMessage> history,
				List<IceServer> iceServers, boolean relayOnly) {
			this("welcome", selfId, roomId, peers, history, iceServers, relayOnly);
		}

	}

	/** Настройки комнаты изменились (включили или выключили режим TURN/TLS). */
	record RoomSettings(String type, boolean bypass, boolean relayOnly, List<IceServer> iceServers) {

		RoomSettings(boolean bypass, boolean relayOnly, List<IceServer> iceServers) {
			this("room", bypass, relayOnly, iceServers);
		}

	}

	record PeerJoined(String type, PeerInfo peer) {

		PeerJoined(PeerInfo peer) {
			this("peer-joined", peer);
		}

	}

	record PeerLeft(String type, String id) {

		PeerLeft(String id) {
			this("peer-left", id);
		}

	}

	record PeerState(String type, String id, boolean audio, boolean video) {

		PeerState(String id, boolean audio, boolean video) {
			this("peer-state", id, audio, video);
		}

	}

	record Signal(String type, String from, JsonNode data) {

		Signal(String from, JsonNode data) {
			this("signal", from, data);
		}

	}

	record Chat(String type, ChatMessage message) {

		Chat(ChatMessage message) {
			this("chat", message);
		}

	}

	record Error(String type, String code, String message) {

		Error(String code, String message) {
			this("error", code, message);
		}

	}

}
