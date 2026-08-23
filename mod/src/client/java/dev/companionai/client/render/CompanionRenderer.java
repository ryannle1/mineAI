package dev.companionai.client.render;

import dev.companionai.CompanionAiMod;
import dev.companionai.agent.CompanionEntity;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.Identifier;

public class CompanionRenderer extends MobRenderer<CompanionEntity, CompanionRenderState, CompanionModel> {
	private static final Identifier TEXTURE = CompanionAiMod.id("textures/entity/companion.png");

	public CompanionRenderer(EntityRendererProvider.Context context) {
		super(context, new CompanionModel(context.bakeLayer(CompanionModel.LAYER)), 0.3f);
	}

	@Override
	public CompanionRenderState createRenderState() {
		return new CompanionRenderState();
	}

	@Override
	public void extractRenderState(CompanionEntity entity, CompanionRenderState state, float tickDelta) {
		super.extractRenderState(entity, state, tickDelta);
		state.channeling = entity.isChanneling();
		String bubble = dev.companionai.client.ClientSpeechBubbles.active(entity.getId());
		if (bubble != null) {
			state.nameTag = net.minecraft.network.chat.Component.literal(bubble);
		}
	}

	@Override
	public Identifier getTextureLocation(CompanionRenderState state) {
		return TEXTURE;
	}
}
