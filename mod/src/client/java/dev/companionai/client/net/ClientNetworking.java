package dev.companionai.client.net;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.companionai.CompanionAiMod;
import dev.companionai.client.ClientHudState;
import dev.companionai.client.ai.DecisionParser;
import dev.companionai.client.ai.RuntimeClient;
import dev.companionai.client.capture.ObservationBundler;
import dev.companionai.network.ModPayloads;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.Optional;

public final class ClientNetworking {
	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(ModPayloads.ObservationStatePayload.TYPE,
				(payload, context) -> handleObservation(context.client(), payload.observationJson()));

		ClientPlayNetworking.registerGlobalReceiver(ModPayloads.HudStatusPayload.TYPE,
				(payload, context) -> ClientHudState.set(payload.status()));

		ClientPlayNetworking.registerGlobalReceiver(ModPayloads.CompanionSpeechPayload.TYPE,
				(payload, context) -> dev.companionai.client.ClientSpeechBubbles.show(
						payload.entityId(), payload.text()));

		ClientPlayNetworking.registerGlobalReceiver(ModPayloads.OpenCompanionScreenPayload.TYPE,
				(payload, context) -> context.client().gui.setScreen(
						new dev.companionai.client.ui.CompanionScreen(payload.entityId())));
	}

	private static void handleObservation(Minecraft client, String observationJson) {
		JsonObject observation;
		String requestId;
		String agentName;
		String agentId;
		try {
			observation = JsonParser.parseString(observationJson).getAsJsonObject();
			requestId = observation.get("request_id").getAsString();
			agentName = observation.getAsJsonObject("agent").get("name").getAsString();
			agentId = observation.getAsJsonObject("agent").get("id").getAsString();
		} catch (Exception e) {
			CompanionAiMod.LOGGER.warn("Bad observation state from server: {}", e.getMessage());
			return;
		}

		// Attach a captured frame + screen boxes, then hand the completed bundle
		// to the local runtime off-thread.
		ObservationBundler.complete(client, observation).thenAccept(bundle -> {
			ClientHudState.set(agentName + " - Thinking");
			RuntimeClient.decide(bundle.toString()).whenComplete((response, error) ->
					client.execute(() -> onRuntimeResponse(client, requestId, agentId, response, error)));
		});
	}

	private static void onRuntimeResponse(Minecraft client, String requestId, String agentId,
			java.net.http.HttpResponse<String> response, Throwable error) {
		if (client.player == null) {
			return;
		}
		if (error != null) {
			ClientHudState.clear();
			client.player.sendSystemMessage(Component.translatable(
					"message.companionai.runtime_offline", RuntimeClient.baseUrl()));
			CompanionAiMod.LOGGER.warn("Companion runtime unreachable: {}", error.getMessage());
			return;
		}
		if (response.statusCode() == 409) {
			// The runtime is still working on the previous prompt; keep the
			// Thinking HUD and just nudge the player.
			client.player.sendOverlayMessage(Component.translatable("message.companionai.still_thinking"));
			return;
		}
		if (response.statusCode() != 200) {
			ClientHudState.clear();
			client.player.sendSystemMessage(Component.translatable(
					"message.companionai.runtime_error", response.statusCode()));
			CompanionAiMod.LOGGER.warn("Companion runtime returned {}: {}",
					response.statusCode(),
					response.body().substring(0, Math.min(200, response.body().length())));
			return;
		}
		Optional<String> canonical = DecisionParser.canonicalize(response.body());
		if (canonical.isEmpty()) {
			ClientHudState.clear();
			client.player.sendSystemMessage(Component.translatable("message.companionai.runtime_bad_decision"));
			return;
		}
		ClientPlayNetworking.send(new ModPayloads.DecisionSubmitPayload(requestId, canonical.get()));
		refreshMemorySummary(client, agentId);
	}

	/**
	 * Spec section 15: the runtime compresses recent conversation into a short
	 * summary and the MOD persists it in the world save (via the server).
	 * Fire-and-forget; failures just mean slightly staler memory.
	 */
	private static void refreshMemorySummary(Minecraft client, String agentId) {
		RuntimeClient.summarizeMemory(agentId).thenAccept(response -> {
			if (response.statusCode() != 200) {
				return;
			}
			try {
				String summary = JsonParser.parseString(response.body())
						.getAsJsonObject().get("summary").getAsString();
				if (!summary.isEmpty()) {
					client.execute(() ->
							ClientPlayNetworking.send(new ModPayloads.MemoryUpdatePayload(summary)));
				}
			} catch (Exception ignored) {
			}
		});
	}

	private ClientNetworking() {
	}
}
