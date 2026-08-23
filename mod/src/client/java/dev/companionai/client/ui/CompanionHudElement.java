package dev.companionai.client.ui;

import dev.companionai.CompanionAiMod;
import dev.companionai.client.ClientHudState;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import net.minecraft.client.Minecraft;

public final class CompanionHudElement {
	public static void init() {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, CompanionAiMod.id("status"),
				(graphics, deltaTracker) -> {
					String status = ClientHudState.status();
					if (status.isEmpty()) {
						return;
					}
					Minecraft minecraft = Minecraft.getInstance();
					graphics.text(minecraft.font, status, 4, 4, 0xFFE0F5FF, true);
				});
	}

	private CompanionHudElement() {
	}
}
