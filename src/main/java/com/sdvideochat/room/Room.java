package com.sdvideochat.room;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Комната чата. Все изменения состава синхронизированы, чтобы каждый участник
 * узнавал о каждом другом ровно один раз: либо из списка при входе, либо из события peer-joined.
 *
 * <p>Комната бывает временной (удаляется, когда долго пустует) или постоянной: у постоянной есть
 * имя, она не удаляется сама и вместе с историей сообщений сохраняется на диск.
 */
public final class Room {

	private final String id;
	private final String name;
	private final boolean permanent;
	private final Instant createdAt;
	private volatile boolean bypass;
	private final String ownerKeyHash;
	private final int maxParticipants;
	private final int historySize;
	private final Map<String, Participant> participants = new LinkedHashMap<>();
	private final Deque<ChatMessage> history = new ArrayDeque<>();
	private Instant emptySince;
	private Runnable onChange = () -> {
	};

	Room(String id, String name, boolean permanent, boolean bypass, Instant createdAt, String ownerKeyHash,
			int maxParticipants, int historySize) {
		this.bypass = bypass;
		this.id = id;
		this.name = name;
		this.permanent = permanent;
		this.createdAt = createdAt;
		this.ownerKeyHash = ownerKeyHash;
		this.maxParticipants = maxParticipants;
		this.historySize = historySize;
		this.emptySince = createdAt;
	}

	public String id() {
		return id;
	}

	/** Имя комнаты, у временной может быть {@code null}. */
	public String name() {
		return name;
	}

	public boolean permanent() {
		return permanent;
	}

	/**
	 * Режим TURN/TLS: медиа идёт только через TURN поверх TLS на 443 порту.
	 * Действует на тех, кто входит в комнату после изменения.
	 */
	public boolean bypass() {
		return bypass;
	}

	void bypass(boolean bypass) {
		this.bypass = bypass;
	}

	public Instant createdAt() {
		return createdAt;
	}

	String ownerKeyHash() {
		return ownerKeyHash;
	}

	public int maxParticipants() {
		return maxParticipants;
	}

	void onChange(Runnable onChange) {
		this.onChange = onChange;
	}

	/**
	 * Добавляет участника и возвращает снимок тех, кто уже был в комнате.
	 */
	public synchronized JoinResult join(Participant participant) {
		if (participants.size() >= maxParticipants) {
			throw new RoomFullException(maxParticipants);
		}
		List<Participant> others = new ArrayList<>(participants.values());
		participants.put(participant.id(), participant);
		emptySince = null;
		return new JoinResult(others, List.copyOf(history));
	}

	/**
	 * Удаляет участника и возвращает оставшихся (пустой список, если участника не было).
	 */
	public synchronized List<Participant> leave(String participantId, Instant now) {
		if (participants.remove(participantId) == null) {
			return List.of();
		}
		if (participants.isEmpty()) {
			emptySince = now;
		}
		return new ArrayList<>(participants.values());
	}

	public synchronized Optional<Participant> participant(String participantId) {
		return Optional.ofNullable(participants.get(participantId));
	}

	public synchronized List<Participant> participants() {
		return new ArrayList<>(participants.values());
	}

	public synchronized int size() {
		return participants.size();
	}

	public void addMessage(ChatMessage message) {
		synchronized (this) {
			appendHistory(List.of(message));
		}
		onChange.run();
	}

	synchronized List<ChatMessage> history() {
		return List.copyOf(history);
	}

	synchronized void appendHistory(Collection<ChatMessage> messages) {
		history.addAll(messages);
		while (history.size() > historySize) {
			history.removeFirst();
		}
	}

	synchronized boolean isExpired(Instant now, Duration ttl) {
		return !permanent && participants.isEmpty() && emptySince != null && emptySince.plus(ttl).isBefore(now);
	}

	public record JoinResult(List<Participant> others, List<ChatMessage> history) {
	}

}
