package dev.companionai.registry;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.companionai.CompanionAiMod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.UUID;
import java.util.function.UnaryOperator;

public final class ModComponents {
	/** Stored on the Companion Core: which companion this core is bound to. */
	public record CompanionBinding(UUID companionUuid, String companionName) {
		public static final Codec<CompanionBinding> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				UUIDUtil.CODEC.fieldOf("companion").forGetter(CompanionBinding::companionUuid),
				Codec.STRING.fieldOf("name").forGetter(CompanionBinding::companionName)
		).apply(instance, CompanionBinding::new));
	}

	public static final DataComponentType<CompanionBinding> BINDING =
			register("binding", builder -> builder.persistent(CompanionBinding.CODEC));

	/** Stored on the Companion Core while linking: the Field Anchor selected as link source. */
	public static final DataComponentType<BlockPos> LINK_SELECTION =
			register("link_selection", builder -> builder.persistent(BlockPos.CODEC));

	private static <T> DataComponentType<T> register(String name, UnaryOperator<DataComponentType.Builder<T>> op) {
		return Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, CompanionAiMod.id(name),
				op.apply(DataComponentType.builder()).build());
	}

	public static void init() {
	}

	private ModComponents() {
	}
}
