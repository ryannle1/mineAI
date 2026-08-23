package dev.companionai.client;

import dev.companionai.client.capture.FrameCapturer;
import dev.companionai.client.chat.ChatPromptInterceptor;
import dev.companionai.client.net.ClientNetworking;
import dev.companionai.client.render.CompanionModel;
import dev.companionai.client.render.CompanionRenderer;
import dev.companionai.client.render.FieldBoundaryParticles;
import dev.companionai.client.ui.CompanionHudElement;
import dev.companionai.client.ui.PromptKeybind;
import dev.companionai.registry.ModEntities;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry;

public class CompanionAiClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ModelLayerRegistry.registerModelLayer(CompanionModel.LAYER, CompanionModel::createLayer);
		EntityRendererRegistry.register(ModEntities.COMPANION, CompanionRenderer::new);
		FieldBoundaryParticles.init();
		ClientNetworking.init();
		ChatPromptInterceptor.init();
		CompanionHudElement.init();
		FrameCapturer.init();
		PromptKeybind.init();
	}
}
