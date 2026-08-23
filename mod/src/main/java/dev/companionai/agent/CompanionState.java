package dev.companionai.agent;

/** The four visible behaviors from the spec (section 4). */
public enum CompanionState {
	IDLE,
	FOLLOW_OWNER,
	MOVE_TO_AGENT_OBJECT,
	CHANNEL_OBJECT_ACTION;

	private static final CompanionState[] VALUES = values();

	public static CompanionState byOrdinal(int ordinal) {
		return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : IDLE;
	}
}
