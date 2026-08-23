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
	}

	private static void handleObservation(Minecraft client, String observationJson) {
		JsonObject observation;
		String requestId;
		String agentName;
		try {
			observation = JsonParser.parseString(observationJson).getAsJsonObject();
			requestId = observation.get("request_id").getAsString();
			agentName = observation.getAsJsonObject("agent").get("name").getAsString();
		} catch (Exception e) {
			CompanionAiMod.LOGGER.warn("Bad observation state from server: {}", e.getMessage());
			return;
		}

		// Attach frames + screen boxes (no-op until the capture milestone), then
		// hand the completed bundle to the local runtime off-thread.
		ObservationBundler.complete(client, observation).thenAccept(bundle -> {
			ClientHudState.set(agentName + " - Thinking");
			RuntimeClient.decide(bundle.toString()).whenComplete((response, error) ->
					client.execute(() -> onRuntimeResponse(client, requestId, response, error)));
		});
	}

	private static void onRuntimeResponse(Minecraft client, String requestId,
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
	}

	private ClientNetworking() {
	}
}
