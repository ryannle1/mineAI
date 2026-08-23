package dev.companionai.registry;

import dev.companionai.CompanionAiMod;
import dev.companionai.items.CompanionCoreItem;
import dev.companionai.items.FarmingModuleItem;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

import java.util.function.Function;

public final class ModItems {
	private static final ResourceKey<CreativeModeTab> TOOLS_TAB =
			ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("tools_and_utilities"));

	public static final Item COMPANION_CORE = register("companion_core",
			CompanionCoreItem::new, new Item.Properties().stacksTo(1));

	public static final Item FARMING_MODULE = register("farming_module",
			FarmingModuleItem::new, new Item.Properties().stacksTo(16));

	public static final Item FIELD_ANCHOR_ITEM = registerBlockItem("field_anchor", ModBlocks.FIELD_ANCHOR);
	public static final Item AGENT_CRATE_ITEM = registerBlockItem("agent_crate", ModBlocks.AGENT_CRATE);

	private static Item register(String name, Function<Item.Properties, Item> factory, Item.Properties properties) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, CompanionAiMod.id(name));
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(properties.setId(key)));
	}

	private static Item registerBlockItem(String name, Block block) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, CompanionAiMod.id(name));
		return Registry.register(BuiltInRegistries.ITEM, key,
				new BlockItem(block, new Item.Properties().setId(key).useBlockDescriptionPrefix()));
	}

	public static void init() {
		CreativeModeTabEvents.modifyOutputEvent(TOOLS_TAB).register(output -> {
			output.accept(COMPANION_CORE);
			output.accept(FARMING_MODULE);
			output.accept(FIELD_ANCHOR_ITEM);
			output.accept(AGENT_CRATE_ITEM);
		});
	}

	private ModItems() {
	}
}
