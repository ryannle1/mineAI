package dev.companionai.jobs;

import java.util.Optional;

public enum MaintainMode {
	HARVEST_ONLY("harvest_only"),
	REPLANT_ONLY("replant_only"),
	HARVEST_AND_REPLANT("harvest_and_replant");

	private final String wire;

	MaintainMode(String wire) {
		this.wire = wire;
	}

	public String wire() {
		return wire;
	}

	public static Optional<MaintainMode> fromWire(String wire) {
		for (MaintainMode mode : values()) {
			if (mode.wire.equals(wire)) {
				return Optional.of(mode);
			}
		}
		return Optional.empty();
	}
}
