package dev.companionai.registry;

import dev.companionai.CompanionAiMod;
import dev.companionai.agent.CompanionEntity;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class ModEntities {
	public static final ResourceKey<EntityType<?>> COMPANION_KEY =
			ResourceKey.create(Registries.ENTITY_TYPE, CompanionAiMod.id("companion"));

	public static final EntityType<CompanionEntity> COMPANION = Registry.register(
			BuiltInRegistries.ENTITY_TYPE, COMPANION_KEY,
			EntityType.Builder.<CompanionEntity>of(CompanionEntity::new, MobCategory.MISC)
					.sized(0.6f, 0.7f)
					.eyeHeight(0.4f)
					.clientTrackingRange(10)
					.build(COMPANION_KEY));

	public static void init() {
		FabricDefaultAttributeRegistry.register(COMPANION, CompanionEntity.createAttributes());
	}

	private ModEntities() {
	}
}
