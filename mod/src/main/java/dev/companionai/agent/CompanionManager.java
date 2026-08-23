package dev.companionai.agent;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.Optional;
import java.util.UUID;

/** Server-side companion lookup; enforces the one-companion-per-player rule. */
public final class CompanionManager {
	public static Optional<CompanionEntity> byUuid(MinecraftServer server, UUID companionUuid) {
		for (ServerLevel level : server.getAllLevels()) {
			if (level.getEntity(companionUuid) instanceof CompanionEntity companion) {
				return Optional.of(companion);
			}
		}
		return Optional.empty();
	}

	public static Optional<CompanionEntity> byOwner(MinecraftServer server, UUID ownerUuid) {
		for (ServerLevel level : server.getAllLevels()) {
			for (Entity entity : level.getAllEntities()) {
				if (entity instanceof CompanionEntity companion && ownerUuid.equals(companion.getOwnerUuid())) {
					return Optional.of(companion);
				}
			}
		}
		return Optional.empty();
	}

	private CompanionManager() {
	}
}
