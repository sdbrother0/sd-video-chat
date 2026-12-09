package com.sdvideochat.room;

/** Комнату нельзя создать: имя занято или достигнут лимит. */
public class RoomConflictException extends RuntimeException {

	private final String code;

	/**
	 * @param code машинный код для клиента (по нему выбирается перевод): NAME_TAKEN, LIMIT
	 */
	public RoomConflictException(String code, String message) {
		super(message);
		this.code = code;
	}

	public String code() {
		return code;
	}

}
