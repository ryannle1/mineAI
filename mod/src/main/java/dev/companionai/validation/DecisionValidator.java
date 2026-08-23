package dev.companionai.validation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.companionai.agent.CompanionEntity;
import dev.companionai.jobs.MaintainMode;
import dev.companionai.objects.ObjectRegistryState;
import dev.companionai.skills.ToolRegistry;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Server-side gate for model output (spec sections 11 + 16). The decision JSON
 * arrives from the CLIENT, which got it from a local model - both are
 * untrusted. Anything unexpected rejects the whole decision and nothing in
 * the world changes.
 *
 * Two layers: {@link #parseShape} is a pure structural check mirroring
 * protocol/decision.schema.json (unit-tested without Minecraft);
 * {@link #validate} adds the contextual checks (craft-gated allowlist,
 * ownership, registration).
 */
public final class DecisionValidator {
	private static final Set<String> DECISION_KEYS = Set.of("reply", "needs_clarification", "tool_calls");
	private static final Set<String> CALL_KEYS = Set.of("name", "arguments");
	private static final Map<String, Set<String>> REQUIRED_ARGS = Map.of(
			ToolRegistry.FARM_INSPECT, Set.of("field_id"),
			ToolRegistry.FARM_MAINTAIN, Set.of("field_id", "mode"),
			ToolRegistry.FARM_STOP, Set.of());
	private static final Map<String, Set<String>> ALLOWED_ARGS = Map.of(
			ToolRegistry.FARM_INSPECT, Set.of("field_id"),
			ToolRegistry.FARM_MAINTAIN, Set.of("field_id", "crate_id", "mode"),
			ToolRegistry.FARM_STOP, Set.of());

	public record ToolCall(String name, Map<String, String> arguments) {
	}

	public record ValidatedDecision(String reply, boolean needsClarification, Optional<ToolCall> toolCall) {
	}

	public sealed interface Result permits Valid, Invalid {
	}

	public record Valid(ValidatedDecision decision) implements Result {
	}

	public record Invalid(String reason) implements Result {
	}

	// ------------------------------------------------------------------
	// Layer 1: pure structural validation (no Minecraft classes involved)
	// ------------------------------------------------------------------

	public static Result parseShape(String decisionJson) {
		JsonObject root;
		try {
			JsonElement parsed = JsonParser.parseString(decisionJson);
			if (!parsed.isJsonObject()) {
				return new Invalid("decision is not a JSON object");
			}
			root = parsed.getAsJsonObject();
		} catch (Exception e) {
			return new Invalid("unparseable JSON: " + e.getMessage());
		}

		if (!root.keySet().equals(DECISION_KEYS)) {
			return new Invalid("unexpected decision keys: " + root.keySet());
		}
		if (!isString(root.get("reply"))) {
			return new Invalid("reply must be a string");
		}
		String reply = root.get("reply").getAsString();
		if (reply.isEmpty() || reply.length() > 300) {
			return new Invalid("reply length out of bounds");
		}
		if (!root.get("needs_clarification").isJsonPrimitive()
				|| !root.getAsJsonPrimitive("needs_clarification").isBoolean()) {
			return new Invalid("needs_clarification must be a boolean");
		}
		boolean needsClarification = root.get("needs_clarification").getAsBoolean();
		if (!root.get("tool_calls").isJsonArray()) {
			return new Invalid("tool_calls must be an array");
		}
		JsonArray calls = root.getAsJsonArray("tool_calls");
		if (calls.size() > 1) {
			return new Invalid("at most one tool call is allowed");
		}
		if (calls.isEmpty()) {
			return new Valid(new ValidatedDecision(reply, needsClarification, Optional.empty()));
		}

		if (!calls.get(0).isJsonObject()) {
			return new Invalid("tool call must be an object");
		}
		JsonObject call = calls.get(0).getAsJsonObject();
		if (!call.keySet().equals(CALL_KEYS)) {
			return new Invalid("unexpected tool call keys: " + call.keySet());
		}
		String name = isString(call.get("name")) ? call.get("name").getAsString() : "";
		if (!REQUIRED_ARGS.containsKey(name)) {
			return new Invalid("unknown tool: " + name);
		}
		if (!call.get("arguments").isJsonObject()) {
			return new Invalid("arguments must be an object");
		}
		Map<String, String> arguments = new HashMap<>();
		for (Map.Entry<String, JsonElement> entry : call.getAsJsonObject("arguments").entrySet()) {
			if (!isString(entry.getValue())) {
				return new Invalid("argument " + entry.getKey() + " must be a string");
			}
			arguments.put(entry.getKey(), entry.getValue().getAsString());
		}
		if (!arguments.keySet().containsAll(REQUIRED_ARGS.get(name))) {
			return new Invalid("missing required arguments for " + name);
		}
		if (!ALLOWED_ARGS.get(name).containsAll(arguments.keySet())) {
			return new Invalid("unexpected arguments for " + name + ": " + arguments.keySet());
		}
		String mode = arguments.get("mode");
		if (mode != null && MaintainMode.fromWire(mode).isEmpty()) {
			return new Invalid("unknown mode: " + mode);
		}
		return new Valid(new ValidatedDecision(reply, needsClarification, Optional.of(new ToolCall(name, arguments))));
	}

	private static boolean isString(JsonElement element) {
		return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
	}

	// ------------------------------------------------------------------
	// Layer 2: contextual validation against the live world
	// ------------------------------------------------------------------

	public static Result validate(MinecraftServer server, ServerPlayer player,
			CompanionEntity companion, String decisionJson) {
		Result shape = parseShape(decisionJson);
		if (!(shape instanceof Valid valid) || valid.decision().toolCall().isEmpty()) {
			return shape;
		}
		ToolCall call = valid.decision().toolCall().get();

		// The craft-gated allowlist: no module installed means no tools, period.
		if (!ToolRegistry.isAllowed(companion, call.name())) {
			return new Invalid("tool not allowed for this companion: " + call.name());
		}

		// Object ids must be registered, correctly typed, and owned by this player.
		ObjectRegistryState registry = ObjectRegistryState.get(server);
		String fieldId = call.arguments().get("field_id");
		if (fieldId != null && !isOwnedObject(registry, fieldId, ObjectRegistryState.FIELD_PREFIX, player)) {
			return new Invalid("field_id is not a registered field of this player: " + fieldId);
		}
		String crateId = call.arguments().get("crate_id");
		if (crateId != null && !isOwnedObject(registry, crateId, ObjectRegistryState.CRATE_PREFIX, player)) {
			return new Invalid("crate_id is not a registered crate of this player: " + crateId);
		}
		return shape;
	}

	private static boolean isOwnedObject(ObjectRegistryState registry, String id, String type, ServerPlayer player) {
		return registry.byId(id)
				.filter(record -> type.equals(record.type()))
				.filter(record -> record.owner().equals(player.getUUID()))
				.isPresent();
	}

	private DecisionValidator() {
	}
}
