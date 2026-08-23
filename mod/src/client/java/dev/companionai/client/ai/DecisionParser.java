package dev.companionai.client.ai;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Optional;
import java.util.Set;

/**
 * Client-side early check of the runtime's decision (the server re-validates
 * everything again - this only exists to fail fast and to forward a compact,
 * canonical JSON form instead of arbitrary bytes).
 */
public final class DecisionParser {
	private static final Gson GSON = new Gson();
	private static final Set<String> DECISION_KEYS = Set.of("reply", "needs_clarification", "tool_calls");

	/** Returns the canonical compact JSON, or empty if the shape is wrong. */
	public static Optional<String> canonicalize(String body) {
		try {
			JsonElement parsed = JsonParser.parseString(body);
			if (!parsed.isJsonObject()) {
				return Optional.empty();
			}
			JsonObject root = parsed.getAsJsonObject();
			if (!root.keySet().equals(DECISION_KEYS)
					|| !root.get("reply").isJsonPrimitive()
					|| !root.get("needs_clarification").isJsonPrimitive()
					|| !root.get("tool_calls").isJsonArray()
					|| root.getAsJsonArray("tool_calls").size() > 1) {
				return Optional.empty();
			}
			return Optional.of(GSON.toJson(root));
		} catch (Exception e) {
			return Optional.empty();
		}
	}

	private DecisionParser() {
	}
}
