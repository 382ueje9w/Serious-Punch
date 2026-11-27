package com.punchmod.common;

import com.punchmod.PunchMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public final class Payloads {
	private Payloads() {}

	/** Client -> server: "I pressed this". */
	public record ActionPayload(int action) implements CustomPacketPayload {
		public static final Type<ActionPayload> TYPE = new Type<>(PunchMod.id("action"));
		public static final StreamCodec<RegistryFriendlyByteBuf, ActionPayload> CODEC =
				CustomPacketPayload.codec(ActionPayload::write, ActionPayload::new);

		public ActionPayload(RegistryFriendlyByteBuf buf) { this(buf.readVarInt()); }
		private void write(RegistryFriendlyByteBuf buf) { buf.writeVarInt(action); }
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}

	/** Server -> client: HUD state (meter, cooldowns, status). */
	public record StatePayload(int meter, boolean awakened, boolean blocking,
	                           int[] cdLeft, int[] cdMax, int dashLeft, int dashMax)
			implements CustomPacketPayload {
		public static final Type<StatePayload> TYPE = new Type<>(PunchMod.id("state"));
		public static final StreamCodec<RegistryFriendlyByteBuf, StatePayload> CODEC =
				CustomPacketPayload.codec(StatePayload::write, StatePayload::read);

		private void write(RegistryFriendlyByteBuf b) {
			b.writeVarInt(meter); b.writeBoolean(awakened); b.writeBoolean(blocking);
			for (int i = 0; i < 4; i++) { b.writeVarInt(cdLeft[i]); b.writeVarInt(cdMax[i]); }
			b.writeVarInt(dashLeft); b.writeVarInt(dashMax);
		}
		private static StatePayload read(RegistryFriendlyByteBuf b) {
			int meter = b.readVarInt(); boolean aw = b.readBoolean(); boolean bl = b.readBoolean();
			int[] l = new int[4], m = new int[4];
			for (int i = 0; i < 4; i++) { l[i] = b.readVarInt(); m[i] = b.readVarInt(); }
			return new StatePayload(meter, aw, bl, l, m, b.readVarInt(), b.readVarInt());
		}
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}

	/** Server -> client: play a cutscene / screen effect. */
	public record FxPayload(int kind, int duration) implements CustomPacketPayload {
		public static final int AWAKEN = 1, OMNI = 2, SERIOUS = 3, TABLE_FLIP = 4,
				DEATH_COUNTER = 5, COUNTER_HIT = 6, RAGDOLL_HIT = 7;
		public static final Type<FxPayload> TYPE = new Type<>(PunchMod.id("fx"));
		public static final StreamCodec<RegistryFriendlyByteBuf, FxPayload> CODEC =
				CustomPacketPayload.codec(FxPayload::write, FxPayload::new);

		public FxPayload(RegistryFriendlyByteBuf b) { this(b.readVarInt(), b.readVarInt()); }
		private void write(RegistryFriendlyByteBuf b) { b.writeVarInt(kind); b.writeVarInt(duration); }
		@Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
	}
}
