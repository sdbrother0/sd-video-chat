package com.sdvideochat.room;

import com.sdvideochat.config.ChatProperties;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Хранилище комнат. Временные комнаты живут только в памяти, постоянные дополнительно
 * сохраняются в {@link RoomStore}: сразу при создании и удалении, а новые сообщения чата —
 * раз в несколько секунд и при остановке приложения.
 */
@Component
// Для GraalVM native image: файл комнат (де)сериализуется через рефлексию. Аннотация работает
// только на Spring-бинах, поэтому она здесь, а не на RoomStore.
@RegisterReflectionForBinding({ RoomStore.Snapshot.class, RoomStore.StoredRoom.class, ChatMessage.class })
public class RoomRegistry {

	public static final int MAX_NAME_LENGTH = 60;

	private static final Logger log = LoggerFactory.getLogger(RoomRegistry.class);
	private static final String ALPHABET = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
	private static final int ID_LENGTH = 12;

	private final Map<String, Room> rooms = new ConcurrentHashMap<>();
	private final SecureRandom random = new SecureRandom();
	private final AtomicBoolean dirty = new AtomicBoolean();
	private final Object saveLock = new Object();
	private final ChatProperties properties;
	private final RoomStore store;
	private final Clock clock;

	@Autowired
	public RoomRegistry(ChatProperties properties, JsonMapper json) {
		this(properties, new RoomStore(properties.dataDir(), json), Clock.systemUTC());
	}

	RoomRegistry(ChatProperties properties, RoomStore store, Clock clock) {
		this.properties = properties;
		this.store = store;
		this.clock = clock;
		for (var stored : store.load()) {
			Room room = newRoom(stored.id(), stored.name(), true, Boolean.TRUE.equals(stored.bypass()), stored.createdAt(),
					stored.ownerKeyHash());
			if (stored.history() != null) {
				room.appendHistory(stored.history());
			}
			rooms.put(room.id(), room);
		}
		log.info("Загружено постоянных комнат: {} ({})", rooms.size(), store.file().toAbsolutePath());
	}

	/** Создаёт временную комнату со случайным адресом. */
	public Room create() {
		return create(false);
	}

	/** Создаёт временную комнату со случайным адресом. */
	public Room create(boolean bypass) {
		return create(bypass, null);
	}

	/**
	 * Создаёт временную комнату и ключ её создателя: с ним можно менять настройки комнаты.
	 */
	public Created createTemporary(boolean bypass) {
		String ownerKey = randomId(24);
		return new Created(create(bypass, sha256(ownerKey)), ownerKey);
	}

	private Room create(boolean bypass, String keyHash) {
		while (true) {
			Room room = newRoom(randomId(ID_LENGTH), null, false, bypass, clock.instant(), keyHash);
			if (rooms.putIfAbsent(room.id(), room) == null) {
				log.info("Создана комната {}", room.id());
				return room;
			}
		}
	}

	/**
	 * Создаёт постоянную комнату. Адрес получается из имени («Семья» → semya), при совпадении
	 * к нему добавляется случайный хвост.
	 *
	 * @return комната и ключ владельца, которым её потом можно удалить
	 * @throws RoomConflictException если имя занято или постоянных комнат уже слишком много
	 */
	public Created createPermanent(String rawName) {
		return createPermanent(rawName, false);
	}

	public Created createPermanent(String rawName, boolean bypass) {
		String name = cleanName(rawName);
		if (name.isEmpty()) {
			throw new IllegalArgumentException("Укажите название комнаты");
		}
		String ownerKey = randomId(24);
		Room room;
		synchronized (saveLock) {
			List<Room> permanent = permanentRooms();
			if (permanent.size() >= properties.maxPermanentRooms()) {
				throw new RoomConflictException("LIMIT",
						"Постоянных комнат уже максимум (" + properties.maxPermanentRooms() + "). Удалите ненужные.");
			}
			if (permanent.stream().anyMatch(r -> r.name().equalsIgnoreCase(name))) {
				throw new RoomConflictException("NAME_TAKEN", "Комната «" + name + "» уже есть");
			}
			String base = Slugs.slugify(name);
			String id = base.length() >= 3 ? base : randomId(8).toLowerCase(Locale.ROOT);
			while (rooms.containsKey(id)) {
				id = (base.isEmpty() ? "room" : base) + "-" + randomId(4).toLowerCase(Locale.ROOT);
			}
			room = newRoom(id, name, true, bypass, clock.instant(), sha256(ownerKey));
			rooms.put(id, room);
			saveNow();
		}
		log.info("Создана постоянная комната {} «{}»", room.id(), name);
		return new Created(room, ownerKey);
	}

	/**
	 * Удаляет постоянную комнату, если ключ владельца верный.
	 */
	public DeleteResult deletePermanent(String id, String ownerKey) {
		synchronized (saveLock) {
			Room room = find(id).filter(Room::permanent).orElse(null);
			var status = checkOwner(room, ownerKey);
			if (status != DeleteResult.Status.DELETED) {
				return new DeleteResult(status, null);
			}
			rooms.remove(id);
			saveNow();
			log.info("Удалена постоянная комната {} «{}»", id, room.name());
			return new DeleteResult(DeleteResult.Status.DELETED, room);
		}
	}

	/**
	 * Включает или выключает режим TURN/TLS в комнате (нужен ключ создателя).
	 */
	public DeleteResult.Status setBypass(String id, String ownerKey, boolean bypass) {
		synchronized (saveLock) {
			Room room = find(id).orElse(null);
			var status = checkOwner(room, ownerKey);
			if (status == DeleteResult.Status.DELETED) {
				room.bypass(bypass);
				if (room.permanent()) {
					saveNow();
				}
				log.info("Комната {}: TURN/TLS {}", id, bypass ? "включён" : "выключен");
			}
			return status;
		}
	}

	/** DELETED означает «можно»: комната есть и ключ верный. */
	private static DeleteResult.Status checkOwner(Room room, String ownerKey) {
		if (room == null) {
			return DeleteResult.Status.NOT_FOUND;
		}
		if (ownerKey == null || room.ownerKeyHash() == null || !MessageDigest.isEqual(sha256(ownerKey).getBytes(StandardCharsets.US_ASCII),
				room.ownerKeyHash().getBytes(StandardCharsets.US_ASCII))) {
			return DeleteResult.Status.FORBIDDEN;
		}
		return DeleteResult.Status.DELETED;
	}

	public Optional<Room> find(String id) {
		return Optional.ofNullable(id).map(rooms::get);
	}

	/** Постоянные комнаты по алфавиту. */
	public List<Room> permanentRooms() {
		return rooms.values()
			.stream()
			.filter(Room::permanent)
			.sorted(Comparator.comparing(Room::name, String.CASE_INSENSITIVE_ORDER))
			.toList();
	}

	@Scheduled(fixedDelayString = "PT5M")
	public void removeExpired() {
		var now = clock.instant();
		rooms.values().removeIf(room -> {
			boolean expired = room.isExpired(now, properties.emptyRoomTtl());
			if (expired) {
				log.info("Удалена пустая комната {}", room.id());
			}
			return expired;
		});
	}

	/** Сохраняет новые сообщения постоянных комнат, если они были. */
	@Scheduled(fixedDelayString = "PT5S")
	@PreDestroy
	public void flush() {
		if (dirty.get()) {
			synchronized (saveLock) {
				saveNow();
			}
		}
	}

	public Clock clock() {
		return clock;
	}

	private Room newRoom(String id, String name, boolean permanent, boolean bypass, java.time.Instant createdAt,
			String keyHash) {
		Room room = new Room(id, name, permanent, bypass, createdAt, keyHash, properties.maxParticipants(),
				properties.historySize());
		if (permanent) {
			room.onChange(() -> dirty.set(true));
		}
		return room;
	}

	private void saveNow() {
		dirty.set(false);
		var snapshot = permanentRooms().stream()
			.map(r -> new RoomStore.StoredRoom(r.id(), r.name(), r.createdAt(), r.ownerKeyHash(), r.bypass(),
					r.history()))
			.toList();
		try {
			store.save(snapshot);
		}
		catch (IOException e) {
			dirty.set(true);
			log.error("Не удалось сохранить комнаты в {}: {}", store.file(), e.toString());
		}
	}

	static String cleanName(String name) {
		String cleaned = name == null ? "" : name.replaceAll("\\p{Cntrl}", "").replaceAll("\\s+", " ").strip();
		return cleaned.length() > MAX_NAME_LENGTH ? cleaned.substring(0, MAX_NAME_LENGTH).strip() : cleaned;
	}

	private String randomId(int length) {
		var sb = new StringBuilder(length);
		for (int i = 0; i < length; i++) {
			sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
		}
		return sb.toString();
	}

	private static String sha256(String value) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	public record Created(Room room, String ownerKey) {
	}

	public record DeleteResult(Status status, Room room) {

		public enum Status {

			DELETED, NOT_FOUND, FORBIDDEN

		}

	}

}
