package dev.companionai.objects;

import com.mojang.serialization.MapCodec;

import dev.companionai.registry.ModBlockEntities;
import dev.companionai.skills.farming.FieldScanner;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

import net.minecraft.core.Direction;

import org.jetbrains.annotations.Nullable;

/**
 * Defines the exact 5x5 area the companion may maintain (spec section 5.3).
 * The facing (set toward where the player looked when placing) determines the
 * controlled area, which extends 5 forward and 2 to each side.
 */
public class FieldAnchorBlock extends BaseEntityBlock {
	public static final MapCodec<FieldAnchorBlock> CODEC = simpleCodec(FieldAnchorBlock::new);
	public static final EnumProperty<Direction> FACING = HorizontalDirectionalBlock.FACING;

	public FieldAnchorBlock(Properties properties) {
		super(properties);
		this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
		builder.add(FACING);
	}

	@Override
	@Nullable
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		// Player looks toward the field while placing -> area extends into the field.
		return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection());
	}

	@Override
	protected RenderShape getRenderShape(BlockState state) {
		return RenderShape.MODEL;
	}

	@Override
	@Nullable
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new FieldAnchorBlockEntity(pos, state);
	}

	@Override
	@Nullable
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		return level.isClientSide() ? null
				: createTickerHelper(type, ModBlockEntities.FIELD_ANCHOR, FieldAnchorBlockEntity::serverTick);
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (level instanceof ServerLevel serverLevel && placer instanceof Player player
				&& level.getBlockEntity(pos) instanceof FieldAnchorBlockEntity anchor) {
			ObjectRegistryState registry = ObjectRegistryState.get(serverLevel.getServer());
			String id = registry.register(ObjectRegistryState.FIELD_PREFIX,
					serverLevel.dimension().identifier(), pos, player.getUUID());
			anchor.setObjectId(id);
			anchor.setOwnerUuid(player.getUUID());
			player.sendSystemMessage(Component.translatable("message.companionai.anchor_registered",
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
		if (level.getBlockEntity(pos) instanceof FieldAnchorBlockEntity anchor) {
			FieldScanner.FieldScan scan = anchor.scan();
			String linked = anchor.getLinkedCrateId().isEmpty()
					? "none"
					: ObjectRegistryState.pretty(anchor.getLinkedCrateId());
			player.sendSystemMessage(Component.translatable("message.companionai.anchor_status",
					ObjectRegistryState.pretty(anchor.getObjectId()),
					scan.matureCount(), scan.immatureCount(), scan.emptyFarmlandCount(), linked));
		}
		return InteractionResult.SUCCESS_SERVER;
	}
}
