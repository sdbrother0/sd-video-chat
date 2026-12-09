package com.sdvideochat.room;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdvideochat.config.ChatProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class RoomRegistryTest {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));

	@TempDir
	Path dataDir;

	private final ChatProperties properties = new ChatProperties(2, 3, Duration.ofHours(1), null, null, null, 3);

	private RoomRegistry registry;

	@BeforeEach
	void setUp() {
		registry = newRegistry();
	}

	private RoomRegistry newRegistry() {
		return new RoomRegistry(properties, new RoomStore(dataDir, JsonMapper.builder().build()), clock);
	}

	@Test
	void createsRoomsWithUniqueIds() {
		Room a = registry.create();
		Room b = registry.create();
		assertThat(a.id()).hasSize(12).isNotEqualTo(b.id());
		assertThat(registry.find(a.id())).containsSame(a);
		assertThat(registry.find("missing")).isEmpty();
	}

	@Test
	void rejectsParticipantsOverLimit() {
		Room room = registry.create();
		room.join(participant("1"));
		var second = room.join(participant("2"));
		assertThat(second.others()).extracting(Participant::id).containsExactly("1");
		assertThatThrownBy(() -> room.join(participant("3"))).isInstanceOf(RoomFullException.class);
	}

	@Test
	void keepsOnlyLatestHistory() {
		Room room = registry.create();
		for (int i = 0; i < 5; i++) {
			room.addMessage(new ChatMessage("1", "A", "m" + i, i));
		}
		assertThat(room.join(participant("1")).history()).extracting(ChatMessage::text)
			.containsExactly("m2", "m3", "m4");
	}

	@Test
	void removesRoomsEmptyLongerThanTtl() {
		Room active = registry.create();
		Room abandoned = registry.create();
		active.join(participant("1"));

		clock.advance(Duration.ofMinutes(30));
		registry.removeExpired();
		assertThat(registry.find(abandoned.id())).isPresent();

		clock.advance(Duration.ofMinutes(31));
		registry.removeExpired();
		assertThat(registry.find(abandoned.id())).isEmpty();
		assertThat(registry.find(active.id())).isPresent();
	}

	@Test
	void permanentRoomsSurviveRestartWithHistory() {
		var created = registry.createPermanent("  Семья   Ивановых ");
		Room room = created.room();
		assertThat(room.id()).isEqualTo("semya-ivanovykh");
		assertThat(room.name()).isEqualTo("Семья Ивановых");
		for (int i = 0; i < 5; i++) {
			room.addMessage(new ChatMessage("1", "A", "m" + i, i));
		}
		registry.flush();

		clock.advance(Duration.ofDays(30));
		registry.removeExpired();
		assertThat(registry.find(room.id())).isPresent();

		RoomRegistry restarted = newRegistry();
		Room loaded = restarted.find("semya-ivanovykh").orElseThrow();
		assertThat(loaded.permanent()).isTrue();
		assertThat(loaded.name()).isEqualTo("Семья Ивановых");
		assertThat(loaded.join(participant("1")).history()).extracting(ChatMessage::text)
			.containsExactly("m2", "m3", "m4");
		assertThat(restarted.deletePermanent(loaded.id(), created.ownerKey()).status())
			.isEqualTo(RoomRegistry.DeleteResult.Status.DELETED);
	}

	@Test
	void ownerCanToggleBypassAndItIsSaved() {
		var created = registry.createPermanent("Мама", true);
		assertThat(created.room().bypass()).isTrue();
		assertThat(registry.setBypass("mama", "wrong", false)).isEqualTo(RoomRegistry.DeleteResult.Status.FORBIDDEN);
		assertThat(newRegistry().find("mama").orElseThrow().bypass()).isTrue();
		assertThat(registry.setBypass("mama", created.ownerKey(), false))
			.isEqualTo(RoomRegistry.DeleteResult.Status.DELETED);
		assertThat(newRegistry().find("mama").orElseThrow().bypass()).isFalse();
		assertThat(registry.create(true).bypass()).isTrue();
	}

	@Test
	void creatorCanToggleBypassInTemporaryRoom() {
		var created = registry.createTemporary(false);
		String id = created.room().id();
		assertThat(registry.setBypass(id, "wrong", true)).isEqualTo(RoomRegistry.DeleteResult.Status.FORBIDDEN);
		assertThat(registry.setBypass(registry.create().id(), created.ownerKey(), true))
			.isEqualTo(RoomRegistry.DeleteResult.Status.FORBIDDEN);
		assertThat(registry.setBypass(id, created.ownerKey(), true)).isEqualTo(RoomRegistry.DeleteResult.Status.DELETED);
		assertThat(registry.find(id).orElseThrow().bypass()).isTrue();
		assertThat(newRegistry().permanentRooms()).isEmpty();
	}

	@Test
	void loadsFilesWithoutBypassField() throws Exception {
		Files.writeString(dataDir.resolve("rooms.json"), """
				{"version":1,"rooms":[{"id":"old","name":"Old","createdAt":"2026-01-01T00:00:00Z","ownerKeyHash":"x","history":[]}]}
				""");
		assertThat(newRegistry().find("old").orElseThrow().bypass()).isFalse();
	}

	@Test
	void temporaryRoomsAreNotSaved() {
		registry.create();
		registry.createPermanent("Work");
		assertThat(newRegistry().permanentRooms()).extracting(Room::id).containsExactly("work");
	}

	@Test
	void rejectsDuplicateNamesAndTooManyRooms() {
		registry.createPermanent("Работа");
		assertThatThrownBy(() -> registry.createPermanent("работа")).isInstanceOf(RoomConflictException.class);
		assertThatThrownBy(() -> registry.createPermanent("   ")).isInstanceOf(IllegalArgumentException.class);
		Room rabota2 = registry.createPermanent("Rabota").room();
		assertThat(rabota2.id()).startsWith("rabota-").hasSize("rabota-".length() + 4);
		assertThat(registry.createPermanent("!!").room().id()).hasSize(8);
		assertThatThrownBy(() -> registry.createPermanent("Ещё одна")).isInstanceOf(RoomConflictException.class);
	}

	@Test
	void deleteRequiresOwnerKey() throws Exception {
		var created = registry.createPermanent("Друзья");
		String id = created.room().id();
		assertThat(registry.deletePermanent(id, null).status()).isEqualTo(RoomRegistry.DeleteResult.Status.FORBIDDEN);
		assertThat(registry.deletePermanent(id, "wrong").status())
			.isEqualTo(RoomRegistry.DeleteResult.Status.FORBIDDEN);
		assertThat(registry.deletePermanent(registry.create().id(), created.ownerKey()).status())
			.isEqualTo(RoomRegistry.DeleteResult.Status.NOT_FOUND);
		assertThat(registry.deletePermanent(id, created.ownerKey()).status())
			.isEqualTo(RoomRegistry.DeleteResult.Status.DELETED);
		assertThat(registry.find(id)).isEmpty();
		assertThat(newRegistry().permanentRooms()).isEmpty();
		assertThat(Files.readString(dataDir.resolve("rooms.json"))).doesNotContain(created.ownerKey());
	}

	private static Participant participant(String id) {
		return new Participant(id, "User " + id, null, true, true);
	}

	static final class MutableClock extends Clock {

		private Instant now;

		MutableClock(Instant now) {
			this.now = now;
		}

		void advance(Duration d) {
			now = now.plus(d);
		}

		@Override
		public ZoneOffset getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(java.time.ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}

	}

}
