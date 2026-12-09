package com.sdvideochat.room;

/**
 * Текстовое сообщение чата.
 */
public record ChatMessage(String from, String name, String text, long ts) {
}
