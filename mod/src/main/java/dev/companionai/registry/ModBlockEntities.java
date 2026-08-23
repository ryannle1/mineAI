package dev.companionai.registry;

import dev.companionai.CompanionAiMod;
import dev.companionai.objects.AgentCrateBlockEntity;
import dev.companionai.objects.FieldAnchorBlockEntity;

import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntityType;

public final class ModBlockEntities {
	public static final BlockEntityType<FieldAnchorBlockEntity> FIELD_ANCHOR = Registry.register(
			BuiltInRegistries.BLOCK_ENTITY_TYPE, CompanionAiMod.id("field_anchor"),
			FabricBlockEntityTypeBuilder.create(FieldAnchorBlockEntity::new, ModBlocks.FIELD_ANCHOR).build());

	public static final BlockEntityType<AgentCrateBlockEntity> AGENT_CRATE = Registry.register(
			BuiltInRegistries.BLOCK_ENTITY_TYPE, CompanionAiMod.id("agent_crate"),
			FabricBlockEntityTypeBuilder.create(AgentCrateBlockEntity::new, ModBlocks.AGENT_CRATE).build());

	public static void init() {
	}

	private ModBlockEntities() {
	}
}
