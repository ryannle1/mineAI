package dev.companionai.network;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dev.companionai.agent.CompanionEntity;
import dev.companionai.agent.CompanionManager;
import dev.companionai.jobs.FarmingJobs;
import dev.companionai.objects.AgentCrateBlockEntity;
import dev.companionai.objects.FieldAnchorBlockEntity;
import dev.companionai.objects.ObjectRegistryState;
import dev.companionai.skills.ToolRegistry;
import dev.companionai.skills.farming.FieldScanner;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Builds the authoritative half of the ObservationBundle (spec section 10):
 * registered objects with real crop counts, the craft-gated tool allowlist,
 * agent identity and memory. The client adds frames + screen boxes, then POSTs
 * the whole bundle to the local runtime. The model never receives coordinates -
 * "world_pos" entries are stripped by the client before the bundle is sent and
 * exist only for screen-box projection.
 */
public final class ObservationAssembler {
	private static final Gson GSON = new Gson();
	private static final double OBJECT_RANGE = FarmingJobs.MAX_TARGET_DISTANCE;

	/** Assembles and sends the observation state for this prompt to the player's client. */
	public static void beginRequest(ServerPlayer player, String prompt) {
		Optional<CompanionEntity> companionOpt = CompanionManager.byOwner(player.level().getServer(), player.getUUID());
		if (companionOpt.isEmpty()) {
			player.sendSystemMessage(Component.translatable("message.companionai.err_no_companion"));
			return;
		}
		CompanionEntity companion = companionOpt.get();
		String requestId = "req_" + Long.toHexString(ThreadLocalRandom.current().nextLong() & Long.MAX_VALUE);

		JsonObject observation = new JsonObject();
		observation.addProperty("request_id", requestId);
		observation.addProperty("player_prompt", prompt);
		observation.add("frames", new JsonArray());
		observation.add("agent", agentJson(companion));
		observation.add("objects", objectsJson(player));
		observation.add("allowed_tools", toolsJson(companion));

		PendingRequests.put(requestId, player.getUUID(), companion.getUUID());
		ServerPlayNetworking.send(player, new ModPayloads.ObservationStatePayload(GSON.toJson(observation)));
		ServerPlayNetworking.send(player, new ModPayloads.HudStatusPayload(
				companion.getName().getString() + " - Listening"));
	}

	private static JsonObject agentJson(CompanionEntity companion) {
		JsonObject agent = new JsonObject();
		agent.addProperty("id", agentId(companion));
		agent.addProperty("name", companion.getName().getString());
		agent.addProperty("personality", companion.getPersonality());
		JsonArray modules = new JsonArray();
		if (!companion.getInstalledModule().isEmpty()) {
			modules.add(companion.getInstalledModule());
		}
		agent.add("installed_modules", modules);
		if (companion.getMemorySummary().isEmpty()) {
			agent.add("memory_summary", JsonNull.INSTANCE);
		} else {
			agent.addProperty("memory_summary", companion.getMemorySummary());
		}
		JsonObject preferences = new JsonObject();
		if (!companion.getLastFieldId().isEmpty()) {
			preferences.addProperty("last_field", companion.getLastFieldId());
		}
		agent.add("preferences", preferences);
		return agent;
	}

	public static String agentId(CompanionEntity companion) {
		return "agent_" + companion.getUUID().toString().replace("-", "").substring(0, 8).toLowerCase(Locale.ROOT);
	}

	private static JsonArray objectsJson(ServerPlayer player) {
		JsonArray objects = new JsonArray();
		ServerLevel level = (ServerLevel) player.level();
		ObjectRegistryState registry = ObjectRegistryState.get(level.getServer());
		for (Map.Entry<String, ObjectRegistryState.ObjectRecord> entry : registry.all().entrySet()) {
			ObjectRegistryState.ObjectRecord record = entry.getValue();
			if (!record.owner().equals(player.getUUID())
					|| !record.dimension().equals(level.dimension().identifier())) {
				continue;
			}
			BlockPos pos = record.pos();
			if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)
					> OBJECT_RANGE * OBJECT_RANGE || !level.isLoaded(pos)) {
				continue;
			}
			JsonObject object = new JsonObject();
			object.addProperty("id", entry.getKey());
			object.addProperty("visible", false);
			object.add("screen_box", JsonNull.INSTANCE);
			JsonArray worldPos = new JsonArray();
			worldPos.add(pos.getX());
			worldPos.add(pos.getY());
			worldPos.add(pos.getZ());
			object.add("world_pos", worldPos);

			if (ObjectRegistryState.FIELD_PREFIX.equals(record.type())
					&& level.getBlockEntity(pos) instanceof FieldAnchorBlockEntity anchor) {
				object.addProperty("type", "field_anchor");
				FieldScanner.FieldScan scan = anchor.scan();
				JsonObject state = new JsonObject();
				state.addProperty("crop", "wheat");
				state.addProperty("mature", scan.matureCount());
				state.addProperty("immature", scan.immatureCount());
				state.addProperty("empty_farmland", scan.emptyFarmlandCount());
				if (!anchor.getLinkedCrateId().isEmpty()) {
					state.addProperty("linked_crate", anchor.getLinkedCrateId());
				}
				object.add("state", state);
			} else if (ObjectRegistryState.CRATE_PREFIX.equals(record.type())
					&& level.getBlockEntity(pos) instanceof AgentCrateBlockEntity crate) {
				object.addProperty("type", "agent_crate");
				JsonObject state = new JsonObject();
				state.addProperty("wheat_seeds", crate.countItem(net.minecraft.world.item.Items.WHEAT_SEEDS));
				state.addProperty("free_slots", crate.freeSlots());
				object.add("state", state);
			} else {
				continue;
			}
			objects.add(object);
		}
		return objects;
	}

	private static JsonArray toolsJson(CompanionEntity companion) {
		JsonArray tools = new JsonArray();
		for (ToolRegistry.ToolDef def : ToolRegistry.toolsFor(companion)) {
			JsonObject tool = new JsonObject();
			tool.addProperty("name", def.name());
			JsonArray targets = new JsonArray();
			def.targetTypes().forEach(targets::add);
			tool.add("target_types", targets);
			if (!def.arguments().isEmpty()) {
				JsonObject arguments = new JsonObject();
				def.arguments().forEach((argName, values) -> {
					JsonArray enumValues = new JsonArray();
					values.forEach(enumValues::add);
					arguments.add(argName, enumValues);
				});
				tool.add("arguments", arguments);
			}
			tools.add(tool);
		}
		return tools;
	}

	private ObservationAssembler() {
	}
}
