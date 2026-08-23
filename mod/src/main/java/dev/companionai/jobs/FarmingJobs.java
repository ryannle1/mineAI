package dev.companionai.jobs;

import dev.companionai.agent.CompanionEntity;
import dev.companionai.agent.CompanionManager;
import dev.companionai.objects.AgentCrateBlockEntity;
import dev.companionai.objects.FieldAnchorBlockEntity;
import dev.companionai.objects.ObjectRegistryState;
import dev.companionai.skills.ToolRegistry;
import dev.companionai.skills.farming.FieldScanner;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * The single entry point for starting, inspecting, and stopping farming work.
 * Every caller - the test command AND the AI decision path - goes through the
 * same server-side checklist (spec section 16). Model output is untrusted;
 * this is the gate that makes that true.
 */
public final class FarmingJobs {
	public static final double MAX_TARGET_DISTANCE = 64.0;

	public record Result(boolean ok, Component message) {
		public static Result error(String key, Object... args) {
			return new Result(false, Component.translatable(key, args));
		}

		public static Result success(Component message) {
			return new Result(true, message);
		}
	}

	/** The full spec-16 checklist, in order. Returns the started job's summary line. */
	public static Result tryStartMaintain(MinecraftServer server, ServerPlayer player,
			String fieldId, Optional<String> requestedCrateId, MaintainMode mode) {
		// Is the requesting player the owner of a companion?
		Optional<CompanionEntity> companionOpt = CompanionManager.byOwner(server, player.getUUID());
		if (companionOpt.isEmpty()) {
			return Result.error("message.companionai.err_no_companion");
		}
		CompanionEntity companion = companionOpt.get();

		// Is the Farming Module installed, and is the tool + mode allowlisted?
		if (!ToolRegistry.isAllowed(companion, ToolRegistry.FARM_MAINTAIN)
				|| !ToolRegistry.MAINTAIN_MODES.contains(mode.wire())) {
			return Result.error("message.companionai.err_no_module");
		}

		// Does the Field Anchor exist and is it owner-bound to this player?
		ObjectRegistryState registry = ObjectRegistryState.get(server);
		Optional<ObjectRegistryState.ObjectRecord> fieldRecord = registry.byId(fieldId)
				.filter(record -> ObjectRegistryState.FIELD_PREFIX.equals(record.type()));
		if (fieldRecord.isEmpty()) {
			return Result.error("message.companionai.err_unknown_field", fieldId);
		}
		if (!fieldRecord.get().owner().equals(player.getUUID())) {
			return Result.error("message.companionai.err_not_your_field");
		}

		// Is a crate linked (or explicitly given), existing, and owner-bound?
		String crateId = requestedCrateId.filter(id -> !id.isEmpty())
				.or(() -> fieldRecord.get().linkedTo())
				.orElse(null);
		if (crateId == null) {
			return Result.error("message.companionai.err_no_crate_linked");
		}
		Optional<ObjectRegistryState.ObjectRecord> crateRecord = registry.byId(crateId)
				.filter(record -> ObjectRegistryState.CRATE_PREFIX.equals(record.type()));
		if (crateRecord.isEmpty()) {
			return Result.error("message.companionai.err_unknown_crate", crateId);
		}
		if (!crateRecord.get().owner().equals(player.getUUID())) {
			return Result.error("message.companionai.err_not_your_crate");
		}

		// Are both physically present and accessible right now?
		ServerLevel level = server.getLevel(
				ResourceKey.create(Registries.DIMENSION, fieldRecord.get().dimension()));
		if (level == null || !level.isLoaded(fieldRecord.get().pos())
				|| !(level.getBlockEntity(fieldRecord.get().pos()) instanceof FieldAnchorBlockEntity)) {
			return Result.error("message.companionai.err_anchor_unloaded");
		}
		if (!fieldRecord.get().dimension().equals(crateRecord.get().dimension())
				|| !level.isLoaded(crateRecord.get().pos())
				|| !(level.getBlockEntity(crateRecord.get().pos()) instanceof AgentCrateBlockEntity)) {
			return Result.error("message.companionai.err_crate_unloaded");
		}

		// Is the target within configured limits?
		BlockPos anchorPos = fieldRecord.get().pos();
		if (player.distanceToSqr(anchorPos.getX() + 0.5, anchorPos.getY() + 0.5, anchorPos.getZ() + 0.5)
				> MAX_TARGET_DISTANCE * MAX_TARGET_DISTANCE) {
			return Result.error("message.companionai.err_too_far");
		}

		// Is another job already active?
		if (JobManager.hasActiveJob(companion.getUUID())) {
			return Result.error("message.companionai.err_busy");
		}

		FarmingJob job = new FarmingJob(companion.getUUID(), player.getUUID(), fieldId, crateId,
				mode, fieldRecord.get().dimension(), anchorPos, crateRecord.get().pos());
		if (!JobManager.start(job)) {
			return Result.error("message.companionai.err_busy");
		}
		return Result.success(Component.translatable("message.companionai.job_started",
				companion.getName().getString(), ObjectRegistryState.pretty(fieldId)));
	}

	/** farm.inspect: read-only scan, spoken through the companion. */
	public static Result inspect(MinecraftServer server, ServerPlayer player, String fieldId) {
		Optional<CompanionEntity> companionOpt = CompanionManager.byOwner(server, player.getUUID());
		if (companionOpt.isEmpty()) {
			return Result.error("message.companionai.err_no_companion");
		}
		if (!ToolRegistry.isAllowed(companionOpt.get(), ToolRegistry.FARM_INSPECT)) {
			return Result.error("message.companionai.err_no_module");
		}
		ObjectRegistryState registry = ObjectRegistryState.get(server);
		Optional<ObjectRegistryState.ObjectRecord> fieldRecord = registry.byId(fieldId)
				.filter(record -> ObjectRegistryState.FIELD_PREFIX.equals(record.type()));
		if (fieldRecord.isEmpty() || !fieldRecord.get().owner().equals(player.getUUID())) {
			return Result.error("message.companionai.err_unknown_field", fieldId);
		}
		ServerLevel level = server.getLevel(
				ResourceKey.create(Registries.DIMENSION, fieldRecord.get().dimension()));
		if (level == null || !level.isLoaded(fieldRecord.get().pos())
				|| !(level.getBlockEntity(fieldRecord.get().pos()) instanceof FieldAnchorBlockEntity anchor)) {
			return Result.error("message.companionai.err_anchor_unloaded");
		}
		FieldScanner.FieldScan scan = anchor.scan();
		return Result.success(Component.translatable("message.companionai.inspect_result",
				ObjectRegistryState.pretty(fieldId),
				scan.matureCount(), scan.immatureCount(), scan.emptyFarmlandCount()));
	}

	/** farm.stop: cancel after the current atomic operation. */
	public static Result stop(MinecraftServer server, ServerPlayer player) {
		Optional<CompanionEntity> companionOpt = CompanionManager.byOwner(server, player.getUUID());
		if (companionOpt.isEmpty()) {
			return Result.error("message.companionai.err_no_companion");
		}
		if (JobManager.requestCancel(companionOpt.get().getUUID())) {
			return Result.success(Component.translatable("message.companionai.job_stopping"));
		}
		return Result.error("message.companionai.err_no_active_job");
	}

	private FarmingJobs() {
	}
}
