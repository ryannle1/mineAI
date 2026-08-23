package dev.companionai.client.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.companionai.agent.CompanionEntity;
import dev.companionai.agent.PersonalityPresets;
import dev.companionai.client.ClientHudState;
import dev.companionai.client.ai.RuntimeClient;
import dev.companionai.network.ModPayloads;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * The Companion Core screen (spec section 17): name, personality preset,
 * installed module, local AI status, active job with cancel.
 */
public class CompanionScreen extends Screen {
	private final int entityId;
	private EditBox nameInput;
	private Button personalityButton;
	private int personalityIndex;
	private String aiStatus = "...";
	private String moduleLine = "None";

	public CompanionScreen(int entityId) {
		super(Component.translatable("screen.companionai.companion_title"));
		this.entityId = entityId;
	}

	@Override
	protected void init() {
		int centerX = this.width / 2;
		int top = this.height / 2 - 70;

		nameInput = new EditBox(this.font, centerX - 100, top + 16, 200, 20,
				Component.translatable("screen.companionai.name_label"));
		nameInput.setMaxLength(32);

		if (this.minecraft != null && this.minecraft.level != null
				&& this.minecraft.level.getEntity(entityId) instanceof CompanionEntity companion) {
			nameInput.setValue(companion.getName().getString());
			personalityIndex = Math.max(0,
					PersonalityPresets.ids().indexOf(PersonalityPresets.idForText(companion.getPersonality())));
			moduleLine = companion.hasFarmingModule()
					? Component.translatable("item.companionai.farming_module").getString()
					: Component.translatable("screen.companionai.no_module").getString();
		}
		addRenderableWidget(nameInput);

		personalityButton = Button.builder(personalityLabel(), button -> {
			personalityIndex = (personalityIndex + 1) % PersonalityPresets.ids().size();
			button.setMessage(personalityLabel());
		}).bounds(centerX - 100, top + 42, 200, 20).build();
		addRenderableWidget(personalityButton);

		addRenderableWidget(Button.builder(Component.translatable("screen.companionai.cancel_job"),
						button -> ClientPlayNetworking.send(new ModPayloads.JobCancelPayload()))
				.bounds(centerX - 100, top + 108, 200, 20).build());

		addRenderableWidget(Button.builder(Component.translatable("screen.companionai.done"), button -> onClose())
				.bounds(centerX - 100, top + 134, 200, 20).build());

		RuntimeClient.health().whenComplete((response, error) -> {
			String status;
			if (error != null || response.statusCode() != 200) {
				status = Component.translatable("screen.companionai.ai_offline").getString();
			} else {
				try {
					JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
					String model = body.get("model").getAsString();
					status = "ok".equals(body.get("status").getAsString())
							? Component.translatable("screen.companionai.ai_connected", model).getString()
							: Component.translatable("screen.companionai.ai_degraded", model).getString();
				} catch (Exception e) {
					status = Component.translatable("screen.companionai.ai_offline").getString();
				}
			}
			String finalStatus = status;
			Minecraft.getInstance().execute(() -> this.aiStatus = finalStatus);
		});
	}

	private Component personalityLabel() {
		String id = PersonalityPresets.ids().get(personalityIndex);
		return Component.translatable("screen.companionai.personality_label",
				Component.translatable("personality.companionai." + id));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		int centerX = this.width / 2;
		int top = this.height / 2 - 70;
		graphics.text(this.font, this.title.getString(), centerX - this.font.width(this.title.getString()) / 2,
				top - 16, 0xFFFFFFFF, true);
		graphics.text(this.font, Component.translatable("screen.companionai.name_label").getString(),
				centerX - 100, top + 6, 0xFFA0A0A0, true);
		graphics.text(this.font,
				Component.translatable("screen.companionai.module_label", moduleLine).getString(),
				centerX - 100, top + 70, 0xFFE0E0E0, true);
		graphics.text(this.font, aiStatus, centerX - 100, top + 82, 0xFFB8E8FF, true);
		String job = ClientHudState.status();
		graphics.text(this.font,
				Component.translatable("screen.companionai.job_label",
						job.isEmpty() ? Component.translatable("screen.companionai.job_none").getString() : job).getString(),
				centerX - 100, top + 94, 0xFFE0E0E0, true);
	}

	@Override
	public void onClose() {
		String name = nameInput.getValue().strip();
		List<String> ids = PersonalityPresets.ids();
		ClientPlayNetworking.send(new ModPayloads.CompanionSettingsPayload(
				name, ids.get(personalityIndex)));
		super.onClose();
	}
}
