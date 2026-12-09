package com.sdvideochat.room;

public class RoomFullException extends RuntimeException {

	public RoomFullException(int max) {
		super("В комнате уже максимум участников: " + max);
	}

}
