package dev.companionai.network;

import dev.companionai.CompanionAiMod;
import dev.companionai.agent.CompanionEntity;
import dev.companionai.agent.CompanionManager;
import dev.companionai.jobs.FarmingJobs;
import dev.companionai.jobs.MaintainMode;
import dev.companionai.skills.ToolRegistry;
import dev.companionai.validation.DecisionValidator;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

public final class ServerNetworking {
	public static void init() {
		ServerPlayNetworking.registerGlobalReceiver(ModPayloads.PromptSubmitPayload.TYPE,
				(payload, context) -> handlePrompt(context.player(), payload.prompt()));

		ServerPlayNetworking.registerGlobalReceiver(ModPayloads.DecisionSubmitPayload.TYPE,
				(payload, context) -> handleDecision(context.server(), context.player(),
						payload.requestId(), payload.decisionJson()));

		ServerPlayNetworking.registerGlobalReceiver(ModPayloads.JobCancelPayload.TYPE,
				(payload, context) -> {
					FarmingJobs.Result result = FarmingJobs.stop(context.server(), context.player());
					context.player().sendSystemMessage(result.message());
				});

		ServerPlayNetworking.registerGlobalReceiver(ModPayloads.CompanionSettingsPayload.TYPE,
				(payload, context) -> handleSettings(context.server(), context.player(),
						payload.name(), payload.personalityId()));

		ServerPlayNetworking.registerGlobalReceiver(ModPayloads.MemoryUpdatePayload.TYPE,
				(payload, context) -> CompanionManager.byOwner(context.server(), context.player().getUUID())
						.ifPresent(companion -> {
							String summary = payload.summary();
							companion.setMemorySummary(
									summary.length() > 600 ? summary.substring(0, 600) : summary);
						}));
	}

	private static void handleSettings(MinecraftServer server, ServerPlayer player,
			String rawName, String personalityId) {
		CompanionManager.byOwner(server, player.getUUID()).ifPresent(companion -> {
			String name = rawName.strip();
			if (!name.isEmpty() && name.length() <= 32) {
				companion.setCustomName(Component.literal(name));
			}
			companion.setPersonality(dev.companionai.agent.PersonalityPresets.text(personalityId));
		});
	}

	/**
	 * Prompt gating (spec section 7): only an explicit direct-address event
	 * reaches this point. "@Name ..." arrives with the prefix still attached
	 * and must match the player's actual companion.
	 */
	public static void handlePrompt(ServerPlayer player, String rawPrompt) {
		String prompt = rawPrompt.strip();
		if (prompt.isEmpty()) {
			return;
		}
		if (prompt.startsWith("@")) {
			int space = prompt.indexOf(' ');
			String addressed = (space > 0 ? prompt.substring(1, space) : prompt.substring(1)).strip();
			// "@ message" (no name) always means the player's own companion; a
			// name must match it case-insensitively.
			if (!addressed.isEmpty()) {
				Optional<CompanionEntity> companion =
						CompanionManager.byOwner(player.level().getServer(), player.getUUID());
				if (companion.isEmpty()
						|| !companion.get().getName().getString().equalsIgnoreCase(addressed)) {
					player.sendSystemMessage(Component.translatable(
							"message.companionai.err_no_companion_named", addressed));
					return;
				}
			}
			prompt = space > 0 ? prompt.substring(space + 1).strip() : "";
			if (prompt.isEmpty()) {
				return;
			}
		}
		if (prompt.length() > 1000) {
			prompt = prompt.substring(0, 1000);
		}
		ObservationAssembler.beginRequest(player, prompt);
	}

	private static void handleDecision(MinecraftServer server, ServerPlayer player,
			String requestId, String decisionJson) {
		Optional<PendingRequests.Pending> pending = PendingRequests.take(requestId, player.getUUID());
		if (pending.isEmpty()) {
			CompanionAiMod.LOGGER.warn("Rejected decision for unknown/expired request {} from {}",
					requestId, player.getName().getString());
			return;
		}
		Optional<CompanionEntity> companionOpt =
				CompanionManager.byUuid(server, pending.get().companionUuid());
		if (companionOpt.isEmpty() || !companionOpt.get().isOwner(player)) {
			return;
		}
		CompanionEntity companion = companionOpt.get();

		DecisionValidator.Result result =
				DecisionValidator.validate(server, player, companion, decisionJson);
		if (result instanceof DecisionValidator.Invalid invalid) {
			// Spec 16: invalid model output means NO world mutation, ever.
			CompanionAiMod.LOGGER.warn("Invalid decision for {} rejected: {} (json: {})",
					requestId, invalid.reason(),
					decisionJson.substring(0, Math.min(200, decisionJson.length())));
			say(player, companion, Component.translatable("message.companionai.err_confused"));
			clearHud(player);
			return;
		}

		DecisionValidator.ValidatedDecision decision = ((DecisionValidator.Valid) result).decision();
		say(player, companion, Component.literal(decision.reply()));

		if (decision.toolCall().isEmpty()) {
			clearHud(player);
			return;
		}
		DecisionValidator.ToolCall call = decision.toolCall().get();
		switch (call.name()) {
			case ToolRegistry.FARM_MAINTAIN -> {
				MaintainMode mode = MaintainMode.fromWire(call.arguments().get("mode")).orElseThrow();
				FarmingJobs.Result jobResult = FarmingJobs.tryStartMaintain(server, player,
						call.arguments().get("field_id"),
						Optional.ofNullable(call.arguments().get("crate_id")), mode);
				if (!jobResult.ok()) {
					say(player, companion, jobResult.message());
					clearHud(player);
				} else {
					ServerPlayNetworking.send(player, new ModPayloads.HudStatusPayload(
							companion.getName().getString() + " - Moving to Field Anchor"));
				}
			}
			case ToolRegistry.FARM_INSPECT -> {
				FarmingJobs.Result inspectResult = FarmingJobs.inspect(server, player,
						call.arguments().get("field_id"));
				say(player, companion, inspectResult.message());
				clearHud(player);
			}
			case ToolRegistry.FARM_STOP -> {
				FarmingJobs.Result stopResult = FarmingJobs.stop(server, player);
				if (!stopResult.ok()) {
					say(player, companion, stopResult.message());
				}
				clearHud(player);
			}
			default -> clearHud(player);
		}
	}

	public static void say(ServerPlayer player, CompanionEntity companion, Component message) {
		CompanionSpeech.say(((net.minecraft.server.level.ServerLevel) player.level()).getServer(),
				companion, player.getUUID(), message);
	}

	private static void clearHud(ServerPlayer player) {
		ServerPlayNetworking.send(player, new ModPayloads.HudStatusPayload(""));
	}

	private ServerNetworking() {
	}
}
