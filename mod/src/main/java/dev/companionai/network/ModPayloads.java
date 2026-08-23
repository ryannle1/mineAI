package dev.companionai.network;

import dev.companionai.CompanionAiMod;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Only small JSON/strings ever cross the Minecraft channel (serverbound cap is
 * 32,767 bytes). Frames go from the client straight to the localhost runtime.
 */
public final class ModPayloads {
	/** C2S: the player addressed the companion (chat intercept or /companion). */
	public record PromptSubmitPayload(String prompt) implements CustomPacketPayload {
		public static final Type<PromptSubmitPayload> TYPE = new Type<>(CompanionAiMod.id("prompt_submit"));
		public static final StreamCodec<RegistryFriendlyByteBuf, PromptSubmitPayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(2000), PromptSubmitPayload::prompt, PromptSubmitPayload::new);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** S2C: authoritative observation state; the client attaches frames and calls the runtime. */
	public record ObservationStatePayload(String observationJson) implements CustomPacketPayload {
		public static final Type<ObservationStatePayload> TYPE = new Type<>(CompanionAiMod.id("observation_state"));
		public static final StreamCodec<RegistryFriendlyByteBuf, ObservationStatePayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(500_000), ObservationStatePayload::observationJson, ObservationStatePayload::new);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** C2S: the model's decision - an UNTRUSTED proposal the server fully re-validates. */
	public record DecisionSubmitPayload(String requestId, String decisionJson) implements CustomPacketPayload {
		public static final Type<DecisionSubmitPayload> TYPE = new Type<>(CompanionAiMod.id("decision_submit"));
		public static final StreamCodec<RegistryFriendlyByteBuf, DecisionSubmitPayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(128), DecisionSubmitPayload::requestId,
				ByteBufCodecs.stringUtf8(8000), DecisionSubmitPayload::decisionJson,
				DecisionSubmitPayload::new);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** C2S: cancel the active job (HUD/screen button or "stop" without AI). */
	public record JobCancelPayload() implements CustomPacketPayload {
		public static final Type<JobCancelPayload> TYPE = new Type<>(CompanionAiMod.id("job_cancel"));
		public static final StreamCodec<RegistryFriendlyByteBuf, JobCancelPayload> CODEC =
				StreamCodec.unit(new JobCancelPayload());

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** S2C: the companion HUD status line ("Milo - Farming 12/18"). Empty clears it. */
	public record HudStatusPayload(String status) implements CustomPacketPayload {
		public static final Type<HudStatusPayload> TYPE = new Type<>(CompanionAiMod.id("hud_status"));
		public static final StreamCodec<RegistryFriendlyByteBuf, HudStatusPayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(256), HudStatusPayload::status, HudStatusPayload::new);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public static void register() {
		PayloadTypeRegistry.serverboundPlay().register(PromptSubmitPayload.TYPE, PromptSubmitPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(DecisionSubmitPayload.TYPE, DecisionSubmitPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(JobCancelPayload.TYPE, JobCancelPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ObservationStatePayload.TYPE, ObservationStatePayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(HudStatusPayload.TYPE, HudStatusPayload.CODEC);
	}

	private ModPayloads() {
	}
}
