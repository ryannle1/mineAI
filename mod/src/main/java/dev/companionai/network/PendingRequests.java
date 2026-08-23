package dev.companionai.network;

import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side ledger of in-flight observation requests. A decision is only
 * accepted if it answers a request the server itself issued to that same
 * player, recently - the client cannot fabricate request ids.
 */
public final class PendingRequests {
	private static final long EXPIRY_MS = 120_000;
	private static final Map<String, Pending> PENDING = new ConcurrentHashMap<>();

	public record Pending(UUID playerUuid, UUID companionUuid, long createdMs) {
	}

	public static void put(String requestId, UUID playerUuid, UUID companionUuid) {
		sweep();
		PENDING.put(requestId, new Pending(playerUuid, companionUuid, System.currentTimeMillis()));
	}

	/** Removes and returns the request - but only if it belongs to this player. */
	public static Optional<Pending> take(String requestId, UUID playerUuid) {
		Pending pending = PENDING.get(requestId);
		if (pending == null || !pending.playerUuid().equals(playerUuid)) {
			return Optional.empty();
		}
		PENDING.remove(requestId);
		if (System.currentTimeMillis() - pending.createdMs() > EXPIRY_MS) {
			return Optional.empty();
		}
		return Optional.of(pending);
	}

	private static void sweep() {
		long now = System.currentTimeMillis();
		Iterator<Map.Entry<String, Pending>> iterator = PENDING.entrySet().iterator();
		while (iterator.hasNext()) {
			if (now - iterator.next().getValue().createdMs() > EXPIRY_MS) {
				iterator.remove();
			}
		}
	}

	private PendingRequests() {
	}
}
