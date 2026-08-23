package dev.companionai.client.render;

import dev.companionai.CompanionAiMod;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;

/** A simple hovering cube-bot with an antenna; bobs while idle, spins while channeling. */
public class CompanionModel extends EntityModel<CompanionRenderState> {
	public static final ModelLayerLocation LAYER = new ModelLayerLocation(CompanionAiMod.id("companion"), "main");

	private final ModelPart body;

	public CompanionModel(ModelPart root) {
		super(root);
		this.body = root.getChild("body");
	}

	public static LayerDefinition createLayer() {
		MeshDefinition mesh = new MeshDefinition();
		PartDefinition root = mesh.getRoot();
		root.addOrReplaceChild("body", CubeListBuilder.create()
						.texOffs(0, 0).addBox(-4.0f, -8.0f, -4.0f, 8.0f, 8.0f, 8.0f)
						.texOffs(0, 16).addBox(-0.5f, -11.0f, -0.5f, 1.0f, 3.0f, 1.0f),
				PartPose.offset(0.0f, 24.0f, 0.0f));
		return LayerDefinition.create(mesh, 32, 32);
	}

	@Override
	public void setupAnim(CompanionRenderState state) {
		super.setupAnim(state);
		body.y += Mth.sin(state.ageInTicks * 0.12f) * 0.8f;
		if (state.channeling) {
			body.yRot = state.ageInTicks * 0.3f;
		}
	}
}
