package dev.companionai.jobs;

import dev.companionai.agent.CompanionEntity;
import dev.companionai.agent.CompanionManager;
import dev.companionai.agent.CompanionState;
import dev.companionai.objects.AgentCrateBlockEntity;
import dev.companionai.objects.FieldAnchorBlockEntity;
import dev.companionai.skills.farming.FieldScanner;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.List;
import java.util.UUID;

/**
 * The deterministic farming state machine (spec section 12). The model never
 * touches this: it only ever *requested* the job. Every invariant lives here.
 *
 * One position's harvest + replant + crate transfer is a single atomic
 * operation executed in one tick; cancellation takes effect between
 * operations. Jobs are memory-only: a world reload cancels them (spec 16).
 */
public class FarmingJob {
	private static final int WORK_INTERVAL_TICKS = 10;
	private static final int MOVE_RECHECK_TICKS = 10;
	private static final int PAUSE_RETRY_TICKS = 100;
	private static final int MOVE_TIMEOUT_TICKS = 400;
	private static final int MAX_ACTIVE_TICKS = 6000; // 5 min of non-paused work
	private static final double ANCHOR_REACH_SQ = 6.25; // 2.5 blocks

	public enum Phase {
		VALIDATE,
		MOVE_TO_ANCHOR,
		SCAN,
		WORK,
		PAUSED,
		REPORT,
		DONE
	}

	public enum PauseReason {
		CRATE_FULL,
		CHUNK_UNLOADED
	}

	private final UUID companionUuid;
	private final UUID ownerUuid;
	private final String fieldId;
	private final String crateId;
	private final MaintainMode mode;
	private final Identifier dimensionId;
	private final BlockPos anchorPos;
	private final BlockPos cratePos;

	private Phase phase = Phase.VALIDATE;
	@Nullable
	private PauseReason pauseReason;
	private Phase resumePhase = Phase.WORK;
	private int cooldown;
	private int moveTicks;
	private int activeTicks;
	private boolean cancelRequested;
	private boolean crateFullNoteSent;

	private final ArrayDeque<BlockPos> workQueue = new ArrayDeque<>();
	private int plannedOps;
	private int harvested;
	private int replanted;
	private int seedShortage;
	private int storedWheat;
	private int storedSeeds;
	private boolean stoppedByCrateFull;
	@Nullable
	private String pendingPauseHud;

	public FarmingJob(UUID companionUuid, UUID ownerUuid, String fieldId, String crateId,
			MaintainMode mode, Identifier dimensionId, BlockPos anchorPos, BlockPos cratePos) {
		this.companionUuid = companionUuid;
		this.ownerUuid = ownerUuid;
		this.fieldId = fieldId;
		this.crateId = crateId;
		this.mode = mode;
		this.dimensionId = dimensionId;
		this.anchorPos = anchorPos;
		this.cratePos = cratePos;
	}

	public UUID companionUuid() {
		return companionUuid;
	}

	public String fieldId() {
		return fieldId;
	}

	public MaintainMode mode() {
		return mode;
	}

	public boolean isDone() {
		return phase == Phase.DONE;
	}

	public Phase phase() {
		return phase;
	}

	public int totalPlanned() {
		return harvested + replanted + seedShortage + workQueue.size();
	}

	public int completedOps() {
		return Math.max(harvested, replanted);
	}

	public void requestCancel() {
		this.cancelRequested = true;
	}

	// ------------------------------------------------------------------

	public void tick(MinecraftServer server) {
		if (phase == Phase.DONE) {
			return;
		}
		// Watchdog: a job actively working (not paused) far beyond any sane
		// duration is wedged - stop it safely rather than blocking forever.
		if (phase != Phase.PAUSED && ++activeTicks > MAX_ACTIVE_TICKS) {
			finishNow(server, Component.translatable("message.companionai.job_watchdog"));
			return;
		}
		if (cooldown > 0) {
			cooldown--;
			return;
		}
		ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimensionId));
		if (level == null) {
			finishNow(server, null);
			return;
		}
		switch (phase) {
			case VALIDATE -> tickValidate(server, level);
			case MOVE_TO_ANCHOR -> tickMove(server, level);
			case SCAN -> tickScan(server, level);
			case WORK -> tickWork(server, level);
			case PAUSED -> tickPaused(server, level);
			case REPORT -> tickReport(server, level);
			case DONE -> {
			}
		}
	}

	private void tickValidate(MinecraftServer server, ServerLevel level) {
		CompanionEntity companion = companion(server);
		if (companion == null || anchor(level) == null || crate(level) == null) {
			finishNow(server, Component.translatable("message.companionai.job_setup_gone"));
			return;
		}
		companion.setCompanionState(CompanionState.MOVE_TO_AGENT_OBJECT);
		companion.setLastFieldId(fieldId);
		sendHud(server, " - Moving to Field Anchor");
		phase = Phase.MOVE_TO_ANCHOR;
	}

	private void tickMove(MinecraftServer server, ServerLevel level) {
		if (cancelRequested) {
			phase = Phase.REPORT;
			return;
		}
		if (!checkWorld(server, level)) {
			return;
		}
		CompanionEntity companion = companion(server);
		if (companion == null) {
			finishNow(server, Component.translatable("message.companionai.job_companion_gone"));
			return;
		}
		double distSq = companion.distanceToSqr(anchorPos.getX() + 0.5, anchorPos.getY() + 1.0, anchorPos.getZ() + 0.5);
		if (distSq <= ANCHOR_REACH_SQ) {
			companion.getNavigation().stop();
			companion.setCompanionState(CompanionState.CHANNEL_OBJECT_ACTION);
			phase = Phase.SCAN;
			return;
		}
		moveTicks += MOVE_RECHECK_TICKS;
		if (moveTicks >= MOVE_TIMEOUT_TICKS) {
			// Pathing failed (walls, weird terrain): hovering robots may pop over.
			companion.setPos(anchorPos.getX() + 0.5, anchorPos.getY() + 1.5, anchorPos.getZ() + 0.5);
			companion.getNavigation().stop();
			return;
		}
		companion.getNavigation().moveTo(
				anchorPos.getX() + 0.5, anchorPos.getY() + 1.5, anchorPos.getZ() + 0.5, 1.1);
		cooldown = MOVE_RECHECK_TICKS;
	}

	private void tickScan(MinecraftServer server, ServerLevel level) {
		if (!checkWorld(server, level)) {
			return;
		}
		FieldAnchorBlockEntity anchor = anchor(level);
		if (anchor == null) {
			finishNow(server, Component.translatable("message.companionai.job_anchor_removed"));
			return;
		}
		FieldScanner.FieldScan scan = anchor.scan();
		workQueue.clear();
		switch (mode) {
			case HARVEST_ONLY, HARVEST_AND_REPLANT -> workQueue.addAll(scan.mature());
			case REPLANT_ONLY -> workQueue.addAll(scan.emptyFarmland());
		}
		this.plannedOps = workQueue.size();
		phase = Phase.WORK;
		cooldown = WORK_INTERVAL_TICKS;
	}

	private void tickWork(MinecraftServer server, ServerLevel level) {
		if (cancelRequested || workQueue.isEmpty()) {
			phase = Phase.REPORT;
			return;
		}
		if (!checkWorld(server, level)) {
			return;
		}
		// Invariant 7: anchor or crate removal cancels safely. Invariant 6:
		// everything is revalidated immediately before each modification.
		FieldAnchorBlockEntity anchor = anchor(level);
		if (anchor == null) {
			finishNow(server, Component.translatable("message.companionai.job_anchor_removed"));
			return;
		}
		AgentCrateBlockEntity crate = crate(level);
		if (crate == null) {
			finishNow(server, Component.translatable("message.companionai.job_crate_removed"));
			return;
		}
		CompanionEntity companion = companion(server);
		if (companion == null) {
			finishNow(server, Component.translatable("message.companionai.job_companion_gone"));
			return;
		}

		BlockPos pos = workQueue.peek();
		// Invariant 2: never touch anything outside the anchor's boundary.
		if (!anchor.isInside(pos)) {
			workQueue.poll();
			return;
		}
		boolean advanced = switch (mode) {
			case HARVEST_AND_REPLANT -> workHarvestAndReplant(level, crate, pos);
			case HARVEST_ONLY -> workHarvestOnly(level, crate, pos);
			case REPLANT_ONLY -> workReplantOnly(level, crate, pos);
		};
		if (advanced) {
			workQueue.poll();
			level.sendParticles(ParticleTypes.HAPPY_VILLAGER,
					pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 4, 0.25, 0.25, 0.25, 0.0);
			cooldown = WORK_INTERVAL_TICKS;
			sendHud(server, " - Farming " + (plannedOps - workQueue.size()) + "/" + plannedOps);
		}
		if (workQueue.isEmpty() && phase == Phase.WORK) {
			phase = Phase.REPORT;
		}
	}

	private boolean workHarvestAndReplant(ServerLevel level, AgentCrateBlockEntity crate, BlockPos pos) {
		if (FieldScanner.classify(level, pos) != FieldScanner.Classification.MATURE) {
			return true; // world changed under us: skip, never touch (invariants 1, 6)
		}
		if (!hasRoomForHarvest(crate)) {
			pause(PauseReason.CRATE_FULL);
			return false;
		}
		// Invariant 4: reserve the seed BEFORE harvesting; invariant 5 + spec 16:
		// without a seed we skip the crop entirely so the planted count never drops.
		if (!crate.takeOne(Items.WHEAT_SEEDS)) {
			seedShortage++;
			return true;
		}
		harvestInto(level, crate, pos);
		level.setBlockAndUpdate(pos, Blocks.WHEAT.defaultBlockState());
		replanted++;
		return true;
	}

	private boolean workHarvestOnly(ServerLevel level, AgentCrateBlockEntity crate, BlockPos pos) {
		if (FieldScanner.classify(level, pos) != FieldScanner.Classification.MATURE) {
			return true;
		}
		if (!hasRoomForHarvest(crate)) {
			pause(PauseReason.CRATE_FULL);
			return false;
		}
		harvestInto(level, crate, pos);
		return true;
	}

	private boolean workReplantOnly(ServerLevel level, AgentCrateBlockEntity crate, BlockPos pos) {
		if (FieldScanner.classify(level, pos) != FieldScanner.Classification.EMPTY_FARMLAND) {
			return true;
		}
		if (!crate.takeOne(Items.WHEAT_SEEDS)) {
			seedShortage += workQueue.size();
			workQueue.clear();
			phase = Phase.REPORT;
			return false;
		}
		level.setBlockAndUpdate(pos, Blocks.WHEAT.defaultBlockState());
		replanted++;
		return true;
	}

	private void harvestInto(ServerLevel level, AgentCrateBlockEntity crate, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		List<ItemStack> drops = Block.getDrops(state, level, pos, null);
		level.destroyBlock(pos, false);
		harvested++;
		for (ItemStack drop : drops) {
			if (drop.is(Items.WHEAT)) {
				storedWheat += drop.getCount();
			} else if (drop.is(Items.WHEAT_SEEDS)) {
				storedSeeds += drop.getCount();
			}
			// Invariant 3: only the linked Agent Crate ever receives output.
			ItemStack leftover = crate.insert(drop);
			if (!leftover.isEmpty()) {
				Block.popResource(level, cratePos.above(), leftover);
			}
		}
	}

	private boolean hasRoomForHarvest(AgentCrateBlockEntity crate) {
		return crate.hasRoomFor(new ItemStack(Items.WHEAT, 1))
				&& crate.hasRoomFor(new ItemStack(Items.WHEAT_SEEDS, 3));
	}

	private void tickPaused(MinecraftServer server, ServerLevel level) {
		if (pendingPauseHud != null) {
			sendHud(server, pendingPauseHud);
			pendingPauseHud = null;
		}
		if (cancelRequested) {
			stoppedByCrateFull = pauseReason == PauseReason.CRATE_FULL;
			phase = Phase.REPORT;
			return;
		}
		cooldown = PAUSE_RETRY_TICKS;
		if (pauseReason == PauseReason.CHUNK_UNLOADED) {
			if (level.isLoaded(anchorPos) && level.isLoaded(cratePos)) {
				phase = resumePhase;
				cooldown = 0;
			}
			return;
		}
		AgentCrateBlockEntity crate = crate(level);
		if (crate == null) {
			finishNow(server, Component.translatable("message.companionai.job_crate_removed"));
			return;
		}
		if (hasRoomForHarvest(crate)) {
			say(server, Component.translatable("message.companionai.job_resumed"));
			phase = Phase.WORK;
			cooldown = 0;
		} else if (!crateFullNoteSent) {
			crateFullNoteSent = true;
			say(server, Component.translatable("message.companionai.job_note_crate_full"));
		}
	}

	private void tickReport(MinecraftServer server, ServerLevel level) {
		Component summary = buildSummary();
		say(server, summary);
		finishNow(server, null);
	}

	// ------------------------------------------------------------------

	/** Invariant 8: chunk unload pauses the job. */
	private boolean checkWorld(MinecraftServer server, ServerLevel level) {
		if (!level.isLoaded(anchorPos) || !level.isLoaded(cratePos)) {
			pause(PauseReason.CHUNK_UNLOADED);
			return false;
		}
		return true;
	}

	private void pause(PauseReason reason) {
		if (phase != Phase.PAUSED) {
			resumePhase = phase == Phase.PAUSED ? resumePhase : phase;
			pauseReason = reason;
			phase = Phase.PAUSED;
			cooldown = PAUSE_RETRY_TICKS;
			this.pendingPauseHud = reason == PauseReason.CRATE_FULL
					? " - Blocked: Agent Crate full"
					: " - Paused: area not loaded";
		}
	}

	private void finishNow(MinecraftServer server, @Nullable Component message) {
		if (message != null) {
			say(server, message);
		}
		CompanionEntity companion = companion(server);
		if (companion != null && companion.isBusyWithJob()) {
			companion.setCompanionState(CompanionState.IDLE);
			companion.getNavigation().stop();
		}
		dev.companionai.network.CompanionSpeech.sendHud(server, ownerUuid, "");
		phase = Phase.DONE;
	}

	private Component buildSummary() {
		String prefix = cancelRequested ? "stopped" : "done";
		Component base = switch (mode) {
			case HARVEST_AND_REPLANT -> Component.translatable(
					"message.companionai.job_" + prefix + "_maintain", harvested, replanted, storedWheat, storedSeeds);
			case HARVEST_ONLY -> Component.translatable(
					"message.companionai.job_" + prefix + "_harvest", harvested, storedWheat, storedSeeds);
			case REPLANT_ONLY -> Component.translatable(
					"message.companionai.job_" + prefix + "_replant", replanted);
		};
		net.minecraft.network.chat.MutableComponent summary = base.copy();
		if (seedShortage > 0) {
			summary.append(" ").append(Component.translatable("message.companionai.job_note_seed_shortage", seedShortage));
		}
		if (stoppedByCrateFull) {
			summary.append(" ").append(Component.translatable("message.companionai.job_note_stopped_crate_full"));
		}
		return summary;
	}

	private void say(MinecraftServer server, Component message) {
		CompanionEntity companion = companion(server);
		if (companion != null) {
			dev.companionai.network.CompanionSpeech.say(server, companion, ownerUuid, message);
			return;
		}
		ServerPlayer owner = server.getPlayerList().getPlayer(ownerUuid);
		if (owner != null) {
			owner.sendSystemMessage(Component.literal("<Companion> ").append(message));
		}
	}

	private void sendHud(MinecraftServer server, String suffix) {
		CompanionEntity companion = companion(server);
		String name = companion != null ? companion.getName().getString() : "Companion";
		dev.companionai.network.CompanionSpeech.sendHud(server, ownerUuid, name + suffix);
	}

	@Nullable
	private CompanionEntity companion(MinecraftServer server) {
		return CompanionManager.byUuid(server, companionUuid).orElse(null);
	}

	@Nullable
	private FieldAnchorBlockEntity anchor(ServerLevel level) {
		if (level.getBlockEntity(anchorPos) instanceof FieldAnchorBlockEntity anchor
				&& fieldId.equals(anchor.getObjectId())) {
			return anchor;
		}
		return null;
	}

	@Nullable
	private AgentCrateBlockEntity crate(ServerLevel level) {
		if (level.getBlockEntity(cratePos) instanceof AgentCrateBlockEntity crateEntity
				&& crateId.equals(crateEntity.getObjectId())) {
			return crateEntity;
		}
		return null;
	}
}
