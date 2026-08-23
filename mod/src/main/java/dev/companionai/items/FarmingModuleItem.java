package dev.companionai.items;

import dev.companionai.agent.CompanionEntity;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Unlocks the farming tools when installed (spec section 5.2). Without it the
 * model is never shown farming tools at all. Install by using it on the companion.
 */
public class FarmingModuleItem extends Item {
	public FarmingModuleItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
		if (!(target instanceof CompanionEntity companion)) {
			return InteractionResult.PASS;
		}
		if (player.level().isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (!companion.isOwner(player)) {
			player.sendOverlayMessage(Component.translatable("message.companionai.not_your_companion"));
			return InteractionResult.FAIL;
		}
		if (companion.hasFarmingModule()) {
			player.sendOverlayMessage(Component.translatable("message.companionai.module_already_installed",
					companion.getName().getString()));
			return InteractionResult.FAIL;
		}
		companion.setInstalledModule(CompanionEntity.FARMING_MODULE_ID);
		if (!player.getAbilities().instabuild) {
			stack.shrink(1);
		}
		player.sendSystemMessage(Component.translatable("message.companionai.module_installed",
				companion.getName().getString()));
		return InteractionResult.SUCCESS_SERVER;
	}
}
