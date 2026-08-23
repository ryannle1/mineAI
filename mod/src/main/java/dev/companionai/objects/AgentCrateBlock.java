package dev.companionai.objects;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import org.jetbrains.annotations.Nullable;

/**
 * The only inventory the farming system may access (spec section 5.4). The
 * owner can open it like a chest; the agent reaches it only through the link.
 */
public class AgentCrateBlock extends BaseEntityBlock {
	public static final MapCodec<AgentCrateBlock> CODEC = simpleCodec(AgentCrateBlock::new);

	public AgentCrateBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return CODEC;
	}

	@Override
	protected RenderShape getRenderShape(BlockState state) {
		return RenderShape.MODEL;
	}

	@Override
	@Nullable
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new AgentCrateBlockEntity(pos, state);
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (level instanceof ServerLevel serverLevel && placer instanceof Player player
				&& level.getBlockEntity(pos) instanceof AgentCrateBlockEntity crate) {
			ObjectRegistryState registry = ObjectRegistryState.get(serverLevel.getServer());
			String id = registry.register(ObjectRegistryState.CRATE_PREFIX,
					serverLevel.dimension().identifier(), pos, player.getUUID());
			crate.setObjectId(id);
			crate.setOwnerUuid(player.getUUID());
			player.sendSystemMessage(Component.translatable("message.companionai.crate_registered",
					ObjectRegistryState.pretty(id)));
		}
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
		super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
		ObjectRegistryState registry = ObjectRegistryState.get(level.getServer());
		registry.findIdAt(level.dimension().identifier(), pos).ifPresent(registry::unregister);
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (level.getBlockEntity(pos) instanceof AgentCrateBlockEntity crate) {
			if (!crate.mayOpen(player)) {
				player.sendOverlayMessage(Component.translatable("message.companionai.crate_locked"));
				return InteractionResult.FAIL;
			}
			player.openMenu(crate);
		}
		return InteractionResult.SUCCESS_SERVER;
	}
}
