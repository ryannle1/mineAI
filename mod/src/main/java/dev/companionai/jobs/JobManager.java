package dev.companionai.jobs;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * At most one active world-changing job per companion (invariant 9). Jobs are
 * memory-only by design: a world reload cancels anything incomplete (spec 16).
 */
public final class JobManager {
	private static final Map<UUID, FarmingJob> ACTIVE = new HashMap<>();

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(JobManager::tick);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> ACTIVE.clear());
	}

	private static void tick(MinecraftServer server) {
		if (ACTIVE.isEmpty()) {
			return;
		}
		for (FarmingJob job : new ArrayList<>(ACTIVE.values())) {
			job.tick(server);
			if (job.isDone()) {
				ACTIVE.remove(job.companionUuid());
			}
		}
	}

	public static boolean hasActiveJob(UUID companionUuid) {
		return ACTIVE.containsKey(companionUuid);
	}

	public static Optional<FarmingJob> getJob(UUID companionUuid) {
		return Optional.ofNullable(ACTIVE.get(companionUuid));
	}

	public static boolean start(FarmingJob job) {
		if (ACTIVE.containsKey(job.companionUuid())) {
			return false;
		}
		ACTIVE.put(job.companionUuid(), job);
		return true;
	}

	/** Cancellation takes effect after the current atomic crop operation (invariant 10). */
	public static boolean requestCancel(UUID companionUuid) {
		FarmingJob job = ACTIVE.get(companionUuid);
		if (job == null) {
			return false;
		}
		job.requestCancel();
		return true;
	}

	private JobManager() {
	}
}
