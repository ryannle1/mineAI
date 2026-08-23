package dev.companionai.items;

import dev.companionai.agent.CompanionEntity;
import dev.companionai.agent.CompanionManager;
import dev.companionai.objects.ObjectLinker;
import dev.companionai.registry.ModComponents;
import dev.companionai.registry.ModEntities;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * Creates, binds, recalls, and links the companion (spec section 5.1).
 * Use in air: spawn/bind (or show status). Sneak-use in air: recall.
 * Use on Field Anchor then Agent Crate: link them.
 */
public class CompanionCoreItem extends Item {
	public static final String DEFAULT_NAME = "Milo";

	public CompanionCoreItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		ServerLevel serverLevel = (ServerLevel) level;
		ItemStack stack = player.getItemInHand(hand);

		Optional<CompanionEntity> existing = resolveCompanion(serverLevel, player, stack);
		if (existing.isEmpty()) {
			spawnCompanion(serverLevel, player, stack);
			return InteractionResult.SUCCESS_SERVER;
		}

		CompanionEntity companion = existing.get();
		if (player.isShiftKeyDown()) {
			companion.setPos(player.getX(), player.getY() + 1.5, player.getZ());
			companion.getNavigation().stop();
			player.sendOverlayMessage(Component.translatable("message.companionai.recalled",
					companion.getName().getString()));
		} else {
			String module = companion.getInstalledModule().isEmpty()
					? "none"
					: companion.getInstalledModule();
			player.sendSystemMessage(Component.translatable("message.companionai.core_status",
					companion.getName().getString(), companion.getPersonality(), module));
		}
		return InteractionResult.SUCCESS_SERVER;
	}

	/** Find the bound companion; falls back to any loaded companion owned by this player. */
	private Optional<CompanionEntity> resolveCompanion(ServerLevel level, Player player, ItemStack stack) {
		ModComponents.CompanionBinding binding = stack.get(ModComponents.BINDING);
		if (binding != null) {
			Optional<CompanionEntity> byUuid = CompanionManager.byUuid(level.getServer(), binding.companionUuid());
			if (byUuid.isPresent()) {
				return byUuid;
			}
		}
		// One companion per player: rebind instead of spawning a second one.
		Optional<CompanionEntity> byOwner = CompanionManager.byOwner(level.getServer(), player.getUUID());
		byOwner.ifPresent(companion -> stack.set(ModComponents.BINDING,
				new ModComponents.CompanionBinding(companion.getUUID(), companion.getName().getString())));
		return byOwner;
	}

	private void spawnCompanion(ServerLevel level, Player player, ItemStack stack) {
		CompanionEntity companion = new CompanionEntity(ModEntities.COMPANION, level);
		Vec3 look = player.getLookAngle();
		companion.setPos(player.getX() + look.x * 2.0, player.getEyeY(), player.getZ() + look.z * 2.0);
		companion.setOwnerUuid(player.getUUID());
		companion.setCustomName(Component.literal(DEFAULT_NAME));
		level.addFreshEntity(companion);
		stack.set(ModComponents.BINDING,
				new ModComponents.CompanionBinding(companion.getUUID(), DEFAULT_NAME));
		player.sendSystemMessage(Component.translatable("message.companionai.companion_created", DEFAULT_NAME));
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		Level level = context.getLevel();
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		Player player = context.getPlayer();
		if (player == null) {
			return InteractionResult.PASS;
		}
		InteractionResult result = ObjectLinker.handleCoreUse(
				(ServerLevel) level, context.getClickedPos(), player, context.getItemInHand());
		if (result == InteractionResult.PASS) {
			// Not an agent object: fall through to the plain use behavior.
			return use(level, player, context.getHand());
		}
		return result;
	}
}
