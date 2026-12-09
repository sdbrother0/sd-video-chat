package com.sdvideochat.room;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/**
 * Хранит постоянные комнаты в JSON-файле. Файл перезаписывается целиком через временный файл,
 * поэтому даже при падении посреди записи на диске остаётся предыдущая целая версия.
 */
public class RoomStore {

	private final Path file;
	private final JsonMapper json;

	public RoomStore(Path dataDir, JsonMapper json) {
		this.file = dataDir.resolve("rooms.json");
		this.json = json;
	}

	public Path file() {
		return file;
	}

	public List<StoredRoom> load() {
		if (!Files.exists(file)) {
			return List.of();
		}
		try {
			Snapshot snapshot = json.readValue(Files.readString(file), Snapshot.class);
			return snapshot.rooms() == null ? List.of() : snapshot.rooms();
		}
		catch (IOException e) {
			throw new UncheckedIOException("Не удалось прочитать " + file, e);
		}
	}

	public void save(List<StoredRoom> rooms) throws IOException {
		Files.createDirectories(file.getParent());
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(tmp, json.writerWithDefaultPrettyPrinter().writeValueAsString(new Snapshot(1, rooms)));
		try {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		}
		catch (AtomicMoveNotSupportedException e) {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	public record Snapshot(int version, List<StoredRoom> rooms) {
	}

	/**
	 * @param ownerKeyHash SHA-256 от ключа владельца (сам ключ знает только создатель комнаты)
	 */
	public record StoredRoom(String id, String name, Instant createdAt, String ownerKeyHash, Boolean bypass,
			List<ChatMessage> history) {
	}

}
