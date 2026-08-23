package dev.companionai.client.ui;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;

import net.minecraft.client.KeyMapping;

import org.lwjgl.glfw.GLFW;

public final class PromptKeybind {
	private static KeyMapping key;

	public static void init() {
		key = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.companionai.prompt", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, KeyMapping.Category.MISC));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (key.consumeClick()) {
				if (client.player != null && client.level != null) {
					client.gui.setScreen(new PromptScreen());
				}
			}
		});
	}

	private PromptKeybind() {
	}
}
