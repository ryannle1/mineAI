package dev.companionai.network;

import dev.companionai.agent.CompanionEntity;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/** Everything the companion says: chat line for the log + floating speech bubble. */
public final class CompanionSpeech {
	public static void say(MinecraftServer server, CompanionEntity companion, UUID ownerUuid, Component message) {
		ServerPlayer owner = server.getPlayerList().getPlayer(ownerUuid);
		if (owner == null) {
			return;
		}
		owner.sendSystemMessage(
				Component.literal("<" + companion.getName().getString() + "> ").append(message));
		String bubble = message.getString();
		if (bubble.length() > 200) {
			bubble = bubble.substring(0, 200);
		}
		ServerPlayNetworking.send(owner, new ModPayloads.CompanionSpeechPayload(companion.getId(), bubble));
	}

	public static void sendHud(MinecraftServer server, UUID ownerUuid, String status) {
		ServerPlayer owner = server.getPlayerList().getPlayer(ownerUuid);
		if (owner != null) {
			ServerPlayNetworking.send(owner, new ModPayloads.HudStatusPayload(status));
		}
	}

	private CompanionSpeech() {
	}
}
