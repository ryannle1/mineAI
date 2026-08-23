package dev.companionai.registry;

import dev.companionai.CompanionAiMod;
import dev.companionai.objects.AgentCrateBlock;
import dev.companionai.objects.FieldAnchorBlock;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.function.Function;

public final class ModBlocks {
	public static final Block FIELD_ANCHOR = register("field_anchor", FieldAnchorBlock::new,
			BlockBehaviour.Properties.of().strength(1.5f).sound(SoundType.STONE));

	public static final Block AGENT_CRATE = register("agent_crate", AgentCrateBlock::new,
			BlockBehaviour.Properties.of().strength(1.5f).sound(SoundType.WOOD));

	private static Block register(String name, Function<BlockBehaviour.Properties, Block> factory,
			BlockBehaviour.Properties properties) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, CompanionAiMod.id(name));
		return Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(properties.setId(key)));
	}

	public static void init() {
	}

	private ModBlocks() {
	}
}
