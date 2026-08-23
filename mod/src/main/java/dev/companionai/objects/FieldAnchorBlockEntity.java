package dev.companionai.objects;

import dev.companionai.registry.ModBlockEntities;
import dev.companionai.skills.farming.FieldScanner;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class FieldAnchorBlockEntity extends BlockEntity {
	public static final int FIELD_DEPTH = 5;
	public static final int FIELD_HALF_WIDTH = 2;

	private String objectId = "";
	private String linkedCrateId = "";
	@Nullable
	private UUID ownerUuid;

	public FieldAnchorBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlockEntities.FIELD_ANCHOR, pos, state);
	}

	// ------------------------------------------------------------------

	public String getObjectId() {
		return objectId;
	}

	public void setObjectId(String objectId) {
		this.objectId = objectId;
		setChanged();
	}

	public String getLinkedCrateId() {
		return linkedCrateId;
	}

	public void setLinkedCrateId(String linkedCrateId) {
		this.linkedCrateId = linkedCrateId;
		setChanged();
	}

	@Nullable
	public UUID getOwnerUuid() {
		return ownerUuid;
	}

	public void setOwnerUuid(@Nullable UUID ownerUuid) {
		this.ownerUuid = ownerUuid;
		setChanged();
	}

	public Direction getFacing() {
		return getBlockState().getValue(FieldAnchorBlock.FACING);
	}

	/**
	 * The controlled 5x5 area: 5 positions deep starting one block in front of
	 * the anchor, 2 to each side, at the anchor's own Y (the crop layer).
	 */
	public List<BlockPos> getControlledPositions() {
		Direction forward = getFacing();
		Direction right = forward.getClockWise();
		List<BlockPos> positions = new ArrayList<>(FIELD_DEPTH * (2 * FIELD_HALF_WIDTH + 1));
		for (int depth = 1; depth <= FIELD_DEPTH; depth++) {
			for (int offset = -FIELD_HALF_WIDTH; offset <= FIELD_HALF_WIDTH; offset++) {
				positions.add(worldPosition.relative(forward, depth).relative(right, offset));
			}
		}
		return positions;
	}

	public boolean isInside(BlockPos pos) {
		return getControlledPositions().contains(pos);
	}

	/** The outer ring of the controlled area, for the boundary display. */
	public List<BlockPos> getBoundaryPositions() {
		Direction forward = getFacing();
		Direction right = forward.getClockWise();
		List<BlockPos> positions = new ArrayList<>();
		for (int depth = 1; depth <= FIELD_DEPTH; depth++) {
			for (int offset = -FIELD_HALF_WIDTH; offset <= FIELD_HALF_WIDTH; offset++) {
				boolean edge = depth == 1 || depth == FIELD_DEPTH
						|| offset == -FIELD_HALF_WIDTH || offset == FIELD_HALF_WIDTH;
				if (edge) {
					positions.add(worldPosition.relative(forward, depth).relative(right, offset));
				}
			}
		}
		return positions;
	}

	public FieldScanner.FieldScan scan() {
		return FieldScanner.scan(level, getControlledPositions());
	}

	// ------------------------------------------------------------------

	public static void serverTick(net.minecraft.world.level.Level level, BlockPos pos, BlockState state, FieldAnchorBlockEntity anchor) {
		// The farming job state machine steps here (Milestone B).
	}

	// ------------------------------------------------------------------

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putString("ObjectId", objectId);
		output.putString("LinkedCrate", linkedCrateId);
		output.storeNullable("Owner", UUIDUtil.CODEC, ownerUuid);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		this.objectId = input.getStringOr("ObjectId", "");
		this.linkedCrateId = input.getStringOr("LinkedCrate", "");
		this.ownerUuid = input.read("Owner", UUIDUtil.CODEC).orElse(null);
	}
}
