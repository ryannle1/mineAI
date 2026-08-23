package dev.companionai.objects;

import dev.companionai.registry.ModComponents;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * The Companion Core linking flow: use on a Field Anchor to select it, then
 * use on an Agent Crate to link the two. Owner-bound on both ends.
 */
public final class ObjectLinker {
	public static InteractionResult handleCoreUse(ServerLevel level, BlockPos pos, Player player, ItemStack core) {
		if (level.getBlockEntity(pos) instanceof FieldAnchorBlockEntity anchor) {
			return selectAnchor(level, pos, player, core, anchor);
		}
		if (level.getBlockEntity(pos) instanceof AgentCrateBlockEntity crate) {
			return linkToCrate(level, pos, player, core, crate);
		}
		return InteractionResult.PASS;
	}

	private static InteractionResult selectAnchor(ServerLevel level, BlockPos pos, Player player,
			ItemStack core, FieldAnchorBlockEntity anchor) {
		if (notOwner(player, anchor.getOwnerUuid())) {
			player.sendOverlayMessage(Component.translatable("message.companionai.not_owner"));
			return InteractionResult.FAIL;
		}
		core.set(ModComponents.LINK_SELECTION, pos.immutable());
		player.sendSystemMessage(Component.translatable("message.companionai.anchor_selected",
				ObjectRegistryState.pretty(anchor.getObjectId())));
		return InteractionResult.SUCCESS_SERVER;
	}

	private static InteractionResult linkToCrate(ServerLevel level, BlockPos pos, Player player,
			ItemStack core, AgentCrateBlockEntity crate) {
		if (notOwner(player, crate.getOwnerUuid())) {
			player.sendOverlayMessage(Component.translatable("message.companionai.not_owner"));
			return InteractionResult.FAIL;
		}
		BlockPos selected = core.get(ModComponents.LINK_SELECTION);
		if (selected == null) {
			player.sendOverlayMessage(Component.translatable("message.companionai.select_anchor_first"));
			return InteractionResult.FAIL;
		}
		if (!(level.getBlockEntity(selected) instanceof FieldAnchorBlockEntity anchor)
				|| anchor.getObjectId().isEmpty()) {
			core.remove(ModComponents.LINK_SELECTION);
			player.sendOverlayMessage(Component.translatable("message.companionai.selection_gone"));
			return InteractionResult.FAIL;
		}
		ObjectRegistryState registry = ObjectRegistryState.get(level.getServer());
		registry.link(anchor.getObjectId(), crate.getObjectId());
		anchor.setLinkedCrateId(crate.getObjectId());
		core.remove(ModComponents.LINK_SELECTION);
		player.sendSystemMessage(Component.translatable("message.companionai.linked",
				ObjectRegistryState.pretty(anchor.getObjectId()),
				ObjectRegistryState.pretty(crate.getObjectId())));
		return InteractionResult.SUCCESS_SERVER;
	}

	private static boolean notOwner(Player player, java.util.UUID owner) {
		return owner != null && !owner.equals(player.getUUID());
	}

	private ObjectLinker() {
	}
}
