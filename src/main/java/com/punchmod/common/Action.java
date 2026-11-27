package com.punchmod.common;

/** Everything the client can ask the server to do. */
public enum Action {
	M1,
	MOVE1, MOVE2, MOVE3, MOVE4,
	UPPERCUT_HOLD,          // hold M1 + jump
	BLOCK_ON, BLOCK_OFF,
	DASH_FRONT, DASH_BACK, DASH_LEFT, DASH_RIGHT,
	AWAKEN;

	public static final Action[] VALUES = values();
}
