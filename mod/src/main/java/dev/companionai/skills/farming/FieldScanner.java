package dev.companionai.skills.farming;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/** Classifies every position of a Field Anchor's controlled area. Wheat only in V1. */
public final class FieldScanner {
	public record FieldScan(
			List<BlockPos> mature,
			List<BlockPos> immature,
			List<BlockPos> emptyFarmland,
			List<BlockPos> invalid
	) {
		public int matureCount() {
			return mature.size();
		}

		public int immatureCount() {
			return immature.size();
		}

		public int emptyFarmlandCount() {
			return emptyFarmland.size();
		}

		public int plantedCount() {
			return mature.size() + immature.size();
		}
	}

	public static FieldScan scan(Level level, Iterable<BlockPos> positions) {
		List<BlockPos> mature = new ArrayList<>();
		List<BlockPos> immature = new ArrayList<>();
		List<BlockPos> emptyFarmland = new ArrayList<>();
		List<BlockPos> invalid = new ArrayList<>();
		for (BlockPos pos : positions) {
			switch (classify(level, pos)) {
				case MATURE -> mature.add(pos.immutable());
				case IMMATURE -> immature.add(pos.immutable());
				case EMPTY_FARMLAND -> emptyFarmland.add(pos.immutable());
				case INVALID -> invalid.add(pos.immutable());
			}
		}
		return new FieldScan(mature, immature, emptyFarmland, invalid);
	}

	public enum Classification {
		MATURE,
		IMMATURE,
		EMPTY_FARMLAND,
		INVALID
	}

	public static Classification classify(Level level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.is(Blocks.WHEAT) && state.getBlock() instanceof CropBlock crop) {
			return crop.isMaxAge(state) ? Classification.MATURE : Classification.IMMATURE;
		}
		if (state.isAir() && level.getBlockState(pos.below()).is(Blocks.FARMLAND)) {
			return Classification.EMPTY_FARMLAND;
		}
		return Classification.INVALID;
	}

	private FieldScanner() {
	}
}
