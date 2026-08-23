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

	/** S2C: a line the companion just said, shown as a floating speech bubble. */
	public record CompanionSpeechPayload(int entityId, String text) implements CustomPacketPayload {
		public static final Type<CompanionSpeechPayload> TYPE = new Type<>(CompanionAiMod.id("companion_speech"));
		public static final StreamCodec<RegistryFriendlyByteBuf, CompanionSpeechPayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, CompanionSpeechPayload::entityId,
				ByteBufCodecs.stringUtf8(512), CompanionSpeechPayload::text,
				CompanionSpeechPayload::new);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** S2C: open the companion configuration screen for this entity. */
	public record OpenCompanionScreenPayload(int entityId) implements CustomPacketPayload {
		public static final Type<OpenCompanionScreenPayload> TYPE = new Type<>(CompanionAiMod.id("open_screen"));
		public static final StreamCodec<RegistryFriendlyByteBuf, OpenCompanionScreenPayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_INT, OpenCompanionScreenPayload::entityId, OpenCompanionScreenPayload::new);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** C2S: apply name + personality preset chosen in the companion screen. */
	public record CompanionSettingsPayload(String name, String personalityId) implements CustomPacketPayload {
		public static final Type<CompanionSettingsPayload> TYPE = new Type<>(CompanionAiMod.id("companion_settings"));
		public static final StreamCodec<RegistryFriendlyByteBuf, CompanionSettingsPayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(64), CompanionSettingsPayload::name,
				ByteBufCodecs.stringUtf8(32), CompanionSettingsPayload::personalityId,
				CompanionSettingsPayload::new);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** C2S: refreshed memory summary from the runtime, persisted into the world save. */
	public record MemoryUpdatePayload(String summary) implements CustomPacketPayload {
		public static final Type<MemoryUpdatePayload> TYPE = new Type<>(CompanionAiMod.id("memory_update"));
		public static final StreamCodec<RegistryFriendlyByteBuf, MemoryUpdatePayload> CODEC = StreamCodec.composite(
				ByteBufCodecs.stringUtf8(1200), MemoryUpdatePayload::summary, MemoryUpdatePayload::new);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public static void register() {
		PayloadTypeRegistry.serverboundPlay().register(PromptSubmitPayload.TYPE, PromptSubmitPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(DecisionSubmitPayload.TYPE, DecisionSubmitPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(JobCancelPayload.TYPE, JobCancelPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(CompanionSettingsPayload.TYPE, CompanionSettingsPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(MemoryUpdatePayload.TYPE, MemoryUpdatePayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ObservationStatePayload.TYPE, ObservationStatePayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(HudStatusPayload.TYPE, HudStatusPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(CompanionSpeechPayload.TYPE, CompanionSpeechPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(OpenCompanionScreenPayload.TYPE, OpenCompanionScreenPayload.CODEC);
	}

	private ModPayloads() {
	}
}
