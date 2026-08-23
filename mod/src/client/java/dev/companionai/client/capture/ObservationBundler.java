package dev.companionai.client.capture;

import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;

import java.util.concurrent.CompletableFuture;

/**
 * Completes the server's observation state into a full ObservationBundle:
 * captured frames plus per-object visibility and screen boxes. Until the
 * capture milestone lands this passes the bundle through untouched (the
 * runtime treats frames as optional).
 */
public final class ObservationBundler {
	public static CompletableFuture<JsonObject> complete(Minecraft client, JsonObject observation) {
		return CompletableFuture.completedFuture(observation);
	}

	private ObservationBundler() {
	}
}
