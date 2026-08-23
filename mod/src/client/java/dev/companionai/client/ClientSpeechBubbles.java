package dev.companionai.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Recently spoken companion lines, shown as floating text above the entity. */
public final class ClientSpeechBubbles {
	private record Bubble(String text, long expiresAtMs) {
	}

	private static final Map<Integer, Bubble> BUBBLES = new ConcurrentHashMap<>();
	private static final int MAX_SHOWN_CHARS = 45;

	public static void show(int entityId, String text) {
		String shown = text.length() > MAX_SHOWN_CHARS ? text.substring(0, MAX_SHOWN_CHARS - 1) + "…" : text;
		long duration = 3000 + 40L * text.length();
		BUBBLES.put(entityId, new Bubble(shown, System.currentTimeMillis() + duration));
	}

	public static String active(int entityId) {
		Bubble bubble = BUBBLES.get(entityId);
		if (bubble == null) {
			return null;
		}
		if (System.currentTimeMillis() > bubble.expiresAtMs()) {
			BUBBLES.remove(entityId);
			return null;
		}
		return bubble.text();
	}

	private ClientSpeechBubbles() {
	}
}
