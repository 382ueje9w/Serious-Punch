package com.punchmod;

import com.punchmod.common.Payloads;
import com.punchmod.server.CombatManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;

public class PunchMod implements ModInitializer {
	public static final String MOD_ID = "punchmod";

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		PayloadTypeRegistry.serverboundPlay().register(Payloads.ActionPayload.TYPE, Payloads.ActionPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Payloads.StatePayload.TYPE, Payloads.StatePayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Payloads.FxPayload.TYPE, Payloads.FxPayload.CODEC);

		ServerPlayNetworking.registerGlobalReceiver(Payloads.ActionPayload.TYPE,
				(payload, ctx) -> ctx.server().execute(() -> CombatManager.handle(ctx.player(), payload.action())));

		CombatManager.init();
	}
}
