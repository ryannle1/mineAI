package dev.companionai.client.render;

import dev.companionai.objects.FieldAnchorBlockEntity;
import dev.companionai.registry.ModBlocks;
import dev.companionai.registry.ModItems;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;

/**
 * Displays each nearby Field Anchor's controlled boundary with particles while
 * the player holds a Companion Core (spec section 5.3). Facing comes from the
 * block state, so this needs no server sync at all.
 */
public final class FieldBoundaryParticles {
	private static final int SCAN_RADIUS_XZ = 20;
	private static final int SCAN_RADIUS_Y = 5;
	private static final int EVERY_N_TICKS = 10;

	public static void init() {
		ClientTickEvents.END_CLIENT_TICK.register(FieldBoundaryParticles::tick);
	}

	private static void tick(Minecraft client) {
		if (client.level == null || client.player == null || client.isPaused()) {
			return;
		}
		if (client.level.getGameTime() % EVERY_N_TICKS != 0) {
			return;
		}
		boolean holdingCore = client.player.getMainHandItem().is(ModItems.COMPANION_CORE)
				|| client.player.getOffhandItem().is(ModItems.COMPANION_CORE);
		if (!holdingCore) {
			return;
		}
		BlockPos center = client.player.blockPosition();
		for (BlockPos pos : BlockPos.betweenClosed(
				center.offset(-SCAN_RADIUS_XZ, -SCAN_RADIUS_Y, -SCAN_RADIUS_XZ),
				center.offset(SCAN_RADIUS_XZ, SCAN_RADIUS_Y, SCAN_RADIUS_XZ))) {
			if (!client.level.getBlockState(pos).is(ModBlocks.FIELD_ANCHOR)) {
				continue;
			}
			if (client.level.getBlockEntity(pos) instanceof FieldAnchorBlockEntity anchor) {
				for (BlockPos edge : anchor.getBoundaryPositions()) {
					client.level.addParticle(ParticleTypes.END_ROD,
							edge.getX() + 0.5, edge.getY() + 0.9, edge.getZ() + 0.5,
							0.0, 0.005, 0.0);
				}
			}
		}
	}

	private FieldBoundaryParticles() {
	}
}
