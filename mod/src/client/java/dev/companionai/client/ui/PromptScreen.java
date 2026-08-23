package dev.companionai.client.ui;

import dev.companionai.network.ModPayloads;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import org.lwjgl.glfw.GLFW;

/** The prompt-key trigger (spec section 7): type a message, Enter sends it. */
public class PromptScreen extends Screen {
	private EditBox input;

	public PromptScreen() {
		super(Component.translatable("screen.companionai.prompt_title"));
	}

	@Override
	protected void init() {
		input = new EditBox(this.font, this.width / 2 - 160, this.height - 64, 320, 20,
				Component.translatable("screen.companionai.prompt_hint"));
		input.setMaxLength(500);
		addRenderableWidget(input);
		addRenderableWidget(Button.builder(Component.translatable("screen.companionai.send"), button -> submit())
				.bounds(this.width / 2 - 40, this.height - 38, 80, 20)
				.build());
		setInitialFocus(input);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
			submit();
			return true;
		}
		return super.keyPressed(event);
	}

	private void submit() {
		String text = input.getValue().strip();
		if (!text.isEmpty()) {
			ClientPlayNetworking.send(new ModPayloads.PromptSubmitPayload(text));
		}
		onClose();
	}
}
