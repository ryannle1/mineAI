package dev.companionai.client;

/** The one-line companion status shown on the HUD ("Milo - Thinking"). */
public final class ClientHudState {
	private static volatile String status = "";

	public static String status() {
		return status;
	}

	public static void set(String newStatus) {
		status = newStatus == null ? "" : newStatus;
	}

	public static void clear() {
		status = "";
	}

	private ClientHudState() {
	}
}
