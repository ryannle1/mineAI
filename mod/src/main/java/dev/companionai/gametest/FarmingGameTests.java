package dev.companionai.gametest;

import dev.companionai.agent.CompanionEntity;
import dev.companionai.jobs.FarmingJob;
import dev.companionai.jobs.JobManager;
import dev.companionai.jobs.MaintainMode;
import dev.companionai.objects.AgentCrateBlockEntity;
import dev.companionai.objects.FieldAnchorBlock;
import dev.companionai.objects.FieldAnchorBlockEntity;
import dev.companionai.registry.ModBlocks;
import dev.companionai.registry.ModEntities;

import net.fabricmc.fabric.api.gametest.v1.CustomTestMethodInvoker;
import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server gametests for the deterministic farming invariants (spec section 12).
 * These drive {@link FarmingJob} directly - no AI, no player - inside a real
 * level, and run headlessly via the "gametest" run configuration.
 */
public class FarmingGameTests implements CustomTestMethodInvoker {
	private static final BlockPos ANCHOR = new BlockPos(3, 2, 0);
	private static final BlockPos CRATE = new BlockPos(0, 2, 0);
	private static final int FIELD_SIZE = 25;
	private static final int MATURE = 7;

	@Override
	public void invokeTestMethod(GameTestHelper helper, Method method) throws ReflectiveOperationException {
		method.invoke(this, helper);
	}

	private record Farm(CompanionEntity companion, AgentCrateBlockEntity crate,
			BlockPos anchorAbs, BlockPos crateAbs, List<BlockPos> fieldRel) {
	}

	/** Anchor at (3,2,0) facing south: field x 1..5, z 1..5, wheat layer y=2, farmland y=1. */
	private Farm setUpFarm(GameTestHelper helper, int seeds, int wheatAge) {
		UUID owner = UUID.randomUUID();
		helper.setBlock(ANCHOR, ModBlocks.FIELD_ANCHOR.defaultBlockState()
				.setValue(FieldAnchorBlock.FACING, Direction.SOUTH));
		helper.setBlock(CRATE, ModBlocks.AGENT_CRATE.defaultBlockState());

		List<BlockPos> fieldRel = new ArrayList<>();
		for (int x = 1; x <= 5; x++) {
			for (int z = 1; z <= 5; z++) {
				helper.setBlock(new BlockPos(x, 1, z), moistFarmland());
				if (wheatAge >= 0) {
					helper.setBlock(new BlockPos(x, 2, z), wheatState(wheatAge));
				}
				fieldRel.add(new BlockPos(x, 2, z));
			}
		}

		ServerLevel level = helper.getLevel();
		BlockPos anchorAbs = helper.absolutePos(ANCHOR);
		BlockPos crateAbs = helper.absolutePos(CRATE);
		FieldAnchorBlockEntity anchor = (FieldAnchorBlockEntity) level.getBlockEntity(anchorAbs);
		anchor.setObjectId("field_a");
		anchor.setOwnerUuid(owner);
		anchor.setLinkedCrateId("crate_a");
		AgentCrateBlockEntity crate = (AgentCrateBlockEntity) level.getBlockEntity(crateAbs);
		crate.setObjectId("crate_a");
		crate.setOwnerUuid(owner);
		if (seeds > 0) {
			crate.insert(new ItemStack(Items.WHEAT_SEEDS, seeds));
		}

		CompanionEntity companion = helper.spawn(ModEntities.COMPANION, new BlockPos(3, 3, 0));
		companion.setOwnerUuid(owner);
		companion.setInstalledModule(CompanionEntity.FARMING_MODULE_ID);
		return new Farm(companion, crate, anchorAbs, crateAbs, fieldRel);
	}

	private FarmingJob startJob(GameTestHelper helper, Farm farm, MaintainMode mode) {
		FarmingJob job = new FarmingJob(farm.companion().getUUID(), farm.companion().getOwnerUuid(),
				"field_a", "crate_a", mode, helper.getLevel().dimension().identifier(),
				farm.anchorAbs(), farm.crateAbs());
		helper.assertTrue(JobManager.start(job), Component.literal("job did not start"));
		return job;
	}

	private static BlockState wheatState(int age) {
		return ((CropBlock) Blocks.WHEAT).getStateForAge(age);
	}

	/** Fully hydrated so empty farmland does not revert to dirt during long tests. */
	private static BlockState moistFarmland() {
		return Blocks.FARMLAND.defaultBlockState()
				.setValue(net.minecraft.world.level.block.FarmlandBlock.MOISTURE, 7);
	}

	private void assertFieldIs(GameTestHelper helper, Farm farm, java.util.function.Predicate<BlockState> predicate,
			String description) {
		for (BlockPos rel : farm.fieldRel()) {
			BlockState state = helper.getBlockState(rel);
			helper.assertTrue(predicate.test(state),
					Component.literal("expected " + description + " at " + rel + " but found " + state));
		}
	}

	private void assertJobFinished(GameTestHelper helper, Farm farm) {
		helper.assertTrue(!JobManager.hasActiveJob(farm.companion().getUUID()),
				Component.literal("job still active"));
	}

	// ------------------------------------------------------------------

	@GameTest(maxTicks = 800)
	public void harvestAndReplant(GameTestHelper helper) {
		Farm farm = setUpFarm(helper, 32, MATURE);
		startJob(helper, farm, MaintainMode.HARVEST_AND_REPLANT);
		helper.succeedWhen(() -> {
			assertJobFinished(helper, farm);
			assertFieldIs(helper, farm,
					state -> state.is(Blocks.WHEAT) && state.getValue(CropBlock.AGE) < MATURE, "replanted wheat");
			helper.assertTrue(farm.crate().countItem(Items.WHEAT) == FIELD_SIZE,
					Component.literal("expected 25 wheat in crate, found " + farm.crate().countItem(Items.WHEAT)));
		});
	}

	@GameTest(maxTicks = 800)
	public void harvestOnlyEmptiesField(GameTestHelper helper) {
		Farm farm = setUpFarm(helper, 0, MATURE);
		startJob(helper, farm, MaintainMode.HARVEST_ONLY);
		helper.succeedWhen(() -> {
			assertJobFinished(helper, farm);
			assertFieldIs(helper, farm, BlockState::isAir, "air");
			helper.assertTrue(farm.crate().countItem(Items.WHEAT) == FIELD_SIZE,
					Component.literal("expected 25 wheat in crate"));
		});
	}

	@GameTest(maxTicks = 800)
	public void replantOnlyFillsField(GameTestHelper helper) {
		Farm farm = setUpFarm(helper, 30, -1);
		startJob(helper, farm, MaintainMode.REPLANT_ONLY);
		helper.succeedWhen(() -> {
			assertJobFinished(helper, farm);
			assertFieldIs(helper, farm,
					state -> state.is(Blocks.WHEAT) && state.getValue(CropBlock.AGE) < MATURE, "planted wheat");
			helper.assertTrue(farm.crate().countItem(Items.WHEAT_SEEDS) == 5,
					Component.literal("expected exactly 25 seeds consumed"));
		});
	}

	/** Invariants 4 + 5: without seeds, harvest_and_replant must not reduce the planted count. */
	@GameTest(maxTicks = 400)
	public void seedShortagePreservesPlantedCount(GameTestHelper helper) {
		Farm farm = setUpFarm(helper, 0, MATURE);
		startJob(helper, farm, MaintainMode.HARVEST_AND_REPLANT);
		helper.succeedWhen(() -> {
			assertJobFinished(helper, farm);
			assertFieldIs(helper, farm,
					state -> state.is(Blocks.WHEAT) && state.getValue(CropBlock.AGE) == MATURE, "untouched mature wheat");
			helper.assertTrue(farm.crate().countItem(Items.WHEAT) == 0,
					Component.literal("nothing should have been harvested"));
		});
	}

	/** Invariant 2: blocks outside the anchor boundary are never modified. */
	@GameTest(maxTicks = 800)
	public void boundaryIsRespected(GameTestHelper helper) {
		Farm farm = setUpFarm(helper, 64, MATURE);
		BlockPos outside = new BlockPos(3, 2, 6);
		helper.setBlock(new BlockPos(3, 1, 6), moistFarmland());
		helper.setBlock(outside, wheatState(MATURE));
		startJob(helper, farm, MaintainMode.HARVEST_AND_REPLANT);
		helper.succeedWhen(() -> {
			assertJobFinished(helper, farm);
			BlockState outsideState = helper.getBlockState(outside);
			helper.assertTrue(outsideState.is(Blocks.WHEAT) && outsideState.getValue(CropBlock.AGE) == MATURE,
					Component.literal("wheat outside the boundary was modified: " + outsideState));
			assertFieldIs(helper, farm,
					state -> state.is(Blocks.WHEAT) && state.getValue(CropBlock.AGE) < MATURE, "replanted wheat");
		});
	}

	/** Spec 16: a full crate pauses the job; cancel then ends it safely with no harvest. */
	@GameTest(maxTicks = 600)
	public void fullCratePausesThenCancelsSafely(GameTestHelper helper) {
		Farm farm = setUpFarm(helper, 0, MATURE);
		for (int slot = 0; slot < AgentCrateBlockEntity.SIZE; slot++) {
			farm.crate().setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
		}
		FarmingJob job = startJob(helper, farm, MaintainMode.HARVEST_AND_REPLANT);
		helper.startSequence()
				.thenWaitUntil(() -> helper.assertTrue(job.phase() == FarmingJob.Phase.PAUSED,
						Component.literal("job is not paused, phase=" + job.phase())))
				.thenExecute(() -> assertFieldIs(helper, farm,
						state -> state.is(Blocks.WHEAT) && state.getValue(CropBlock.AGE) == MATURE,
						"untouched mature wheat while paused"))
				.thenExecute(job::requestCancel)
				.thenWaitUntil(() -> assertJobFinished(helper, farm))
				.thenSucceed();
	}

	/** Invariant 7: removing the Field Anchor mid-job cancels safely. */
	@GameTest(maxTicks = 600)
	public void anchorRemovalCancelsJob(GameTestHelper helper) {
		Farm farm = setUpFarm(helper, 64, MATURE);
		startJob(helper, farm, MaintainMode.HARVEST_AND_REPLANT);
		helper.startSequence()
				.thenWaitUntil(() -> helper.assertTrue(farm.crate().countItem(Items.WHEAT) >= 3,
						Component.literal("job has not harvested enough yet")))
				.thenExecute(() -> helper.setBlock(ANCHOR, Blocks.AIR.defaultBlockState()))
				.thenWaitUntil(() -> assertJobFinished(helper, farm))
				.thenSucceed();
	}
}
