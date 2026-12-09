package com.sdvideochat.room;

import org.springframework.web.socket.WebSocketSession;

/**
 * Участник комнаты: одно WebSocket-подключение.
 */
public final class Participant {

	private final String id;
	private final String name;
	private final WebSocketSession session;
	private volatile boolean audio;
	private volatile boolean video;

	public Participant(String id, String name, WebSocketSession session, boolean audio, boolean video) {
		this.id = id;
		this.name = name;
		this.session = session;
		this.audio = audio;
		this.video = video;
	}

	public String id() {
		return id;
	}

	public String name() {
		return name;
	}

	public WebSocketSession session() {
		return session;
	}

	public boolean audio() {
		return audio;
	}

	public boolean video() {
		return video;
	}

	public void updateMedia(boolean audio, boolean video) {
		this.audio = audio;
		this.video = video;
	}

	public PeerInfo info() {
		return new PeerInfo(id, name, audio, video);
	}

	/** То, что видят о участнике другие клиенты. */
	public record PeerInfo(String id, String name, boolean audio, boolean video) {
	}

}
