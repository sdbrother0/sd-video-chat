package com.sdvideochat.ws;

import com.sdvideochat.config.IceServers;
import com.sdvideochat.room.ChatMessage;
import com.sdvideochat.room.Participant;
import com.sdvideochat.room.Room;
import com.sdvideochat.room.RoomFullException;
import com.sdvideochat.room.RoomRegistry;
import java.io.IOException;
import java.net.URI;
import java.util.Collection;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * WebSocket-обработчик комнаты: передаёт WebRTC-сигналинг между участниками
 * и рассылает текстовые сообщения. Само видео идёт напрямую между браузерами.
 */
@Component
// Сообщения (де)сериализуются вручную через JsonMapper, поэтому для GraalVM native image
// их нужно явно зарегистрировать для рефлексии (вложенные типы регистрируются рекурсивно).
@RegisterReflectionForBinding({ Messages.ClientMessage.class, Messages.Welcome.class, Messages.PeerJoined.class,
		Messages.PeerLeft.class, Messages.PeerState.class, Messages.Signal.class, Messages.Chat.class,
		Messages.Error.class, Messages.RoomSettings.class })
public class SignalingHandler extends TextWebSocketHandler {

	static final int MAX_NAME_LENGTH = 40;
	static final int MAX_TEXT_LENGTH = 2000;

	private static final Logger log = LoggerFactory.getLogger(SignalingHandler.class);
	private static final String ATTR_ROOM = "roomId";
	private static final String ATTR_PARTICIPANT = "participantId";
	private static final String ATTR_SESSION = "safeSession";
	private static final CloseStatus ROOM_NOT_FOUND = new CloseStatus(4404, "Room not found");
	private static final CloseStatus ROOM_FULL = new CloseStatus(4409, "Room is full");
	private static final CloseStatus ROOM_DELETED = new CloseStatus(4410, "Room deleted");

	private final RoomRegistry registry;
	private final IceServers iceServers;
	private final JsonMapper json;

	public SignalingHandler(RoomRegistry registry, IceServers iceServers, JsonMapper json) {
		this.registry = registry;
		this.iceServers = iceServers;
		this.json = json;
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession rawSession) throws Exception {
		// WebSocketSession не потокобезопасна на отправку, а слать в неё могут разные потоки.
		var session = new ConcurrentWebSocketSessionDecorator(rawSession, 10_000, 512 * 1024);
		rawSession.getAttributes().put(ATTR_SESSION, session);

		String roomId = roomIdFrom(rawSession.getUri());
		if (registry.find(roomId).isEmpty()) {
			send(session, new Messages.Error("ROOM_NOT_FOUND", "Чат не найден или уже удалён"));
			session.close(ROOM_NOT_FOUND);
			return;
		}
		rawSession.getAttributes().put(ATTR_ROOM, roomId);
	}

	@Override
	protected void handleTextMessage(WebSocketSession rawSession, TextMessage textMessage) throws Exception {
		var session = safe(rawSession);
		Room room = room(rawSession);
		if (room == null) {
			return;
		}
		Messages.ClientMessage msg;
		try {
			msg = json.readValue(textMessage.getPayload(), Messages.ClientMessage.class);
		}
		catch (JacksonException e) {
			send(session, new Messages.Error("BAD_MESSAGE", "Некорректное сообщение"));
			return;
		}
		if (msg.type() == null) {
			return;
		}
		String selfId = (String) rawSession.getAttributes().get(ATTR_PARTICIPANT);

		if ("join".equals(msg.type())) {
			if (selfId == null) {
				join(rawSession, session, room, msg);
			}
			return;
		}
		if (selfId == null) {
			send(session, new Messages.Error("NOT_JOINED", "Сначала нужно войти в комнату"));
			return;
		}
		switch (msg.type()) {
			case "signal" -> {
				if (msg.to() != null && msg.data() != null) {
					room.participant(msg.to())
						.ifPresent(target -> send(target.session(), new Messages.Signal(selfId, msg.data())));
				}
			}
			case "chat" -> {
				String text = msg.text() == null ? "" : msg.text().strip();
				if (text.isEmpty()) {
					return;
				}
				if (text.length() > MAX_TEXT_LENGTH) {
					text = text.substring(0, MAX_TEXT_LENGTH);
				}
				var self = room.participant(selfId).orElse(null);
				if (self == null) {
					return;
				}
				var message = new ChatMessage(selfId, self.name(), text, registry.clock().millis());
				room.addMessage(message);
				broadcast(room.participants(), new Messages.Chat(message));
			}
			case "state" -> room.participant(selfId).ifPresent(self -> {
				self.updateMedia(Boolean.TRUE.equals(msg.audio()), Boolean.TRUE.equals(msg.video()));
				var others = room.participants().stream().filter(p -> !p.id().equals(selfId)).toList();
				broadcast(others, new Messages.PeerState(selfId, self.audio(), self.video()));
			});
			case "ping" -> {
				// keep-alive, ответ не нужен
			}
			default -> send(session, new Messages.Error("UNKNOWN_TYPE", "Неизвестный тип сообщения: " + msg.type()));
		}
	}

	private void join(WebSocketSession rawSession, WebSocketSession session, Room room, Messages.ClientMessage msg)
			throws IOException {
		String id = UUID.randomUUID().toString();
		var participant = new Participant(id, cleanName(msg.name()), session, Boolean.TRUE.equals(msg.audio()),
				Boolean.TRUE.equals(msg.video()));
		Room.JoinResult result;
		try {
			result = room.join(participant);
		}
		catch (RoomFullException e) {
			send(session, new Messages.Error("ROOM_FULL", e.getMessage()));
			session.close(ROOM_FULL);
			return;
		}
		rawSession.getAttributes().put(ATTR_PARTICIPANT, id);
		log.info("{} ({}) вошёл в комнату {}", participant.name(), id, room.id());

		// Сначала оповещаем остальных, потом отправляем welcome новичку: новичок начнёт
		// WebRTC-согласование только получив welcome, и к этому моменту все уже знают о нём.
		broadcast(result.others(), new Messages.PeerJoined(participant.info()));
		boolean relayOnly = room.bypass() && iceServers.bypassAvailable();
		send(session, new Messages.Welcome(id, room.id(), result.others().stream().map(Participant::info).toList(),
				result.history(), iceServers.forParticipant(id, relayOnly), relayOnly));
	}

	@Override
	public void afterConnectionClosed(WebSocketSession rawSession, CloseStatus status) {
		Room room = room(rawSession);
		String selfId = (String) rawSession.getAttributes().get(ATTR_PARTICIPANT);
		if (room == null || selfId == null) {
			return;
		}
		var remaining = room.leave(selfId, registry.clock().instant());
		log.info("{} покинул комнату {}", selfId, room.id());
		broadcast(remaining, new Messages.PeerLeft(selfId));
	}

	/**
	 * Рассылает участникам новые настройки комнаты: каждому свои ICE-серверы (учётные данные TURN
	 * выдаются на участника). Клиенты применяют их к соединениям без переподключения.
	 */
	public void roomUpdated(Room room) {
		boolean relayOnly = room.bypass() && iceServers.bypassAvailable();
		for (Participant p : room.participants()) {
			send(p.session(),
					new Messages.RoomSettings(room.bypass(), relayOnly, iceServers.forParticipant(p.id(), relayOnly)));
		}
	}

	/**
	 * Выгоняет всех из удалённой комнаты.
	 */
	public void closeRoom(Room room) {
		for (Participant p : room.participants()) {
			send(p.session(), new Messages.Error("ROOM_DELETED", "Комнату удалил её создатель"));
			try {
				p.session().close(ROOM_DELETED);
			}
			catch (IOException e) {
				log.debug("Не удалось закрыть сессию {}: {}", p.session().getId(), e.getMessage());
			}
		}
	}

	@Override
	public void handleTransportError(WebSocketSession session, Throwable exception) {
		log.debug("Ошибка транспорта в сессии {}: {}", session.getId(), exception.getMessage());
	}

	private Room room(WebSocketSession rawSession) {
		return registry.find((String) rawSession.getAttributes().get(ATTR_ROOM)).orElse(null);
	}

	private static WebSocketSession safe(WebSocketSession rawSession) {
		var safe = (WebSocketSession) rawSession.getAttributes().get(ATTR_SESSION);
		return safe != null ? safe : rawSession;
	}

	private void broadcast(Collection<Participant> recipients, Object message) {
		String payload = json.writeValueAsString(message);
		for (Participant p : recipients) {
			sendRaw(p.session(), payload);
		}
	}

	private void send(WebSocketSession session, Object message) {
		sendRaw(session, json.writeValueAsString(message));
	}

	private static void sendRaw(WebSocketSession session, String payload) {
		if (!session.isOpen()) {
			return;
		}
		try {
			session.sendMessage(new TextMessage(payload));
		}
		catch (IOException | IllegalStateException e) {
			log.debug("Не удалось отправить сообщение в сессию {}: {}", session.getId(), e.getMessage());
		}
	}

	static String roomIdFrom(URI uri) {
		if (uri == null) {
			return null;
		}
		String path = uri.getPath();
		return path.substring(path.lastIndexOf('/') + 1);
	}

	static String cleanName(String name) {
		String cleaned = name == null ? "" : name.replaceAll("\\p{Cntrl}", "").strip();
		if (cleaned.isEmpty()) {
			return "Гость";
		}
		return cleaned.length() > MAX_NAME_LENGTH ? cleaned.substring(0, MAX_NAME_LENGTH) : cleaned;
	}

}
