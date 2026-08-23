package dev.companionai.client.chat;

import dev.companionai.agent.CompanionEntity;
import dev.companionai.network.ModPayloads;

import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/**
 * The "@Milo ..." prompt trigger (spec section 7). Only messages that address
 * a loaded companion by name are intercepted; everything else stays normal
 * chat. Normal chat, signs, and books can never start a job.
 */
public final class ChatPromptInterceptor {
	private static final double MAX_ADDRESS_RANGE_SQ = 64.0 * 64.0;

	public static void init() {
		ClientSendMessageEvents.ALLOW_CHAT.register(ChatPromptInterceptor::onChat);
	}

	private static boolean onChat(String message) {
		if (!message.startsWith("@") || message.length() < 2) {
			return true;
		}
		Minecraft client = Minecraft.getInstance();
		if (client.level == null || client.player == null) {
			return true;
		}
		int space = message.indexOf(' ');
		String addressed = (space > 0 ? message.substring(1, space) : message.substring(1)).strip();
		// "@ do something" (no name) addresses your companion directly; a name is
		// matched case-insensitively against loaded companions.
		if (addressed.isEmpty()) {
			if (!anyCompanionNearby(client)) {
				return true;
			}
		} else if (!isLoadedCompanionName(client, addressed)) {
			return true;
		}
		ClientPlayNetworking.send(new ModPayloads.PromptSubmitPayload(message));
		return false;
	}

	private static boolean anyCompanionNearby(Minecraft client) {
		for (Entity entity : client.level.entitiesForRendering()) {
			if (entity instanceof CompanionEntity companion
					&& companion.distanceToSqr(client.player) <= MAX_ADDRESS_RANGE_SQ) {
				return true;
			}
		}
		return false;
	}

	private static boolean isLoadedCompanionName(Minecraft client, String name) {
		for (Entity entity : client.level.entitiesForRendering()) {
			if (entity instanceof CompanionEntity companion
					&& companion.distanceToSqr(client.player) <= MAX_ADDRESS_RANGE_SQ
					&& companion.getName().getString().equalsIgnoreCase(name)) {
				return true;
			}
		}
		return false;
	}

	private ChatPromptInterceptor() {
	}
}
