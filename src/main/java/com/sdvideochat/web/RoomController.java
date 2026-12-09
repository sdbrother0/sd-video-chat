package com.sdvideochat.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdvideochat.room.Room;
import com.sdvideochat.room.RoomConflictException;
import com.sdvideochat.room.RoomRegistry;
import com.sdvideochat.ws.SignalingHandler;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/rooms")
public class RoomController {

	static final String OWNER_KEY_HEADER = "X-Owner-Key";

	private final RoomRegistry registry;
	private final SignalingHandler signaling;

	public RoomController(RoomRegistry registry, SignalingHandler signaling) {
		this.registry = registry;
		this.signaling = signaling;
	}

	/**
	 * Без тела создаёт временную комнату, с {@code {"name": "...", "permanent": true}} —
	 * постоянную. В ответе есть {@code ownerKey} создателя: он нужен, чтобы менять настройки
	 * комнаты, а постоянную — и удалить.
	 * {@code "bypass": true} включает режим TURN/TLS.
	 */
	@PostMapping
	public ResponseEntity<RoomDto> create(@RequestBody(required = false) CreateRequest request) {
		boolean bypass = request != null && request.isBypass();
		if (request != null && request.isPermanent()) {
			var created = registry.createPermanent(request.name(), bypass);
			return ResponseEntity.status(HttpStatus.CREATED).body(RoomDto.of(created.room(), created.ownerKey()));
		}
		var created = registry.createTemporary(bypass);
		return ResponseEntity.status(HttpStatus.CREATED).body(RoomDto.of(created.room(), created.ownerKey()));
	}

	/**
	 * Изменить настройки комнаты ({@code {"bypass": true}}); нужен ключ создателя. Участники звонка
	 * получают новые настройки сразу.
	 */
	@PatchMapping("/{id}")
	public ResponseEntity<?> update(@PathVariable String id,
			@RequestHeader(name = OWNER_KEY_HEADER, required = false) String ownerKey,
			@RequestBody UpdateRequest request) {
		if (request.bypass() == null) {
			return ResponseEntity.badRequest().body(Map.of("message", "Нечего менять"));
		}
		return switch (registry.setBypass(id, ownerKey, request.bypass())) {
			case DELETED -> {
				Room room = registry.find(id).orElseThrow();
				signaling.roomUpdated(room);
				yield ResponseEntity.ok(RoomDto.of(room, null));
			}
			case NOT_FOUND -> ResponseEntity.notFound().build();
			case FORBIDDEN -> ResponseEntity.status(HttpStatus.FORBIDDEN)
				.body(Map.of("code", "FORBIDDEN", "message", "Менять комнату может только тот, кто её создал"));
		};
	}

	/** Список постоянных комнат. */
	@GetMapping
	public List<RoomDto> list() {
		return registry.permanentRooms().stream().map(r -> RoomDto.of(r, null)).toList();
	}

	@GetMapping("/{id}")
	public ResponseEntity<RoomDto> get(@PathVariable String id) {
		return registry.find(id)
			.map(r -> RoomDto.of(r, null))
			.map(ResponseEntity::ok)
			.orElseGet(() -> ResponseEntity.notFound().build());
	}

	/** Удаляет постоянную комнату; нужен ключ владельца в заголовке {@code X-Owner-Key}. */
	@DeleteMapping("/{id}")
	public ResponseEntity<Map<String, String>> delete(@PathVariable String id,
			@RequestHeader(name = OWNER_KEY_HEADER, required = false) String ownerKey) {
		var result = registry.deletePermanent(id, ownerKey);
		return switch (result.status()) {
			case DELETED -> {
				signaling.closeRoom(result.room());
				yield ResponseEntity.noContent().build();
			}
			case NOT_FOUND -> ResponseEntity.notFound().build();
			case FORBIDDEN -> ResponseEntity.status(HttpStatus.FORBIDDEN)
				.body(Map.of("code", "FORBIDDEN", "message", "Удалить комнату может только тот, кто её создал"));
		};
	}

	@ExceptionHandler(RoomConflictException.class)
	ResponseEntity<Map<String, String>> conflict(RoomConflictException e) {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", e.code(), "message", e.getMessage()));
	}

	@ExceptionHandler(IllegalArgumentException.class)
	ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
		return ResponseEntity.badRequest().body(Map.of("code", "NAME_REQUIRED", "message", e.getMessage()));
	}

	public record CreateRequest(String name, Boolean permanent, Boolean bypass) {

		boolean isPermanent() {
			return Boolean.TRUE.equals(permanent);
		}

		boolean isBypass() {
			return Boolean.TRUE.equals(bypass);
		}

	}

	public record UpdateRequest(Boolean bypass) {
	}

	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record RoomDto(String id, String name, boolean permanent, boolean bypass, int participants,
			int maxParticipants, String ownerKey) {

		static RoomDto of(Room room, String ownerKey) {
			return new RoomDto(room.id(), room.name(), room.permanent(), room.bypass(), room.size(),
					room.maxParticipants(), ownerKey);
		}

	}

}
