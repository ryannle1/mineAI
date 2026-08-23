package dev.companionai.agent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The personality strings fed verbatim into the model's system prompt. */
public final class PersonalityPresets {
	private static final Map<String, String> PRESETS = new LinkedHashMap<>();

	static {
		PRESETS.put("friendly", "friendly, practical, concise");
		PRESETS.put("cheerful", "cheerful, enthusiastic, a little dramatic");
		PRESETS.put("dry", "dry, laconic, precise");
		PRESETS.put("formal", "formal, polite, thorough");
	}

	public static List<String> ids() {
		return List.copyOf(PRESETS.keySet());
	}

	public static String text(String id) {
		return PRESETS.getOrDefault(id, PRESETS.get("friendly"));
	}

	public static String idForText(String text) {
		return PRESETS.entrySet().stream()
				.filter(entry -> entry.getValue().equals(text))
				.map(Map.Entry::getKey)
				.findFirst()
				.orElse("friendly");
	}

	private PersonalityPresets() {
	}
}
