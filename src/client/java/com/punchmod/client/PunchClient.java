package com.punchmod.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.punchmod.PunchMod;
import com.punchmod.common.Action;
import com.punchmod.common.Payloads.ActionPayload;
import com.punchmod.common.Payloads.FxPayload;
import com.punchmod.common.Payloads.StatePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

/**
 * Input handling. The mod is ACTIVE only while the camera is in third person and no screen is open.
 * Default keys: LMB punch | 1 2 3 4 = moves 1-4 (the hotbar keys; the selected slot is held in place while active) | F block | Q dash (+W/A/S/D) | G awaken | hold LMB + Space = uppercut
 */
public class PunchClient implements ClientModInitializer {
	static KeyMapping kBlock, kDash, kAwaken;
	private static final boolean[] hotbarDown = new boolean[4];
	private static int lastSlot;
	static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(PunchMod.id("keys"));

	public static StatePayload state;          // latest from server
	public static int cutType, cutTicks, cutMax;
	private static int attackHeld;
	private static boolean uppercutSent, blockSent;

	private static KeyMapping key(String name, int glfw) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.punchmod." + name, InputConstants.Type.KEYSYM, glfw, CATEGORY));
	}

	@Override
	public void onInitializeClient() {
		kBlock = key("block", GLFW.GLFW_KEY_F);
		kDash = key("dash", GLFW.GLFW_KEY_Q);
		kAwaken = key("awaken", GLFW.GLFW_KEY_G);

		ClientPlayNetworking.registerGlobalReceiver(StatePayload.TYPE, (p, ctx) -> state = p);
		ClientPlayNetworking.registerGlobalReceiver(FxPayload.TYPE, (p, ctx) -> { cutType = p.kind(); cutTicks = cutMax = p.duration(); });

		ClientTickEvents.END_CLIENT_TICK.register(PunchClient::tick);
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, PunchMod.id("combat_hud"), PunchHud::render);
	}

	public static boolean active() {
		Minecraft mc = Minecraft.getInstance();
		return mc.player != null && mc.screen == null && mc.options.getCameraType() != CameraType.FIRST_PERSON;
	}

	static void send(Action a) {
		ClientPlayNetworking.send(new ActionPayload(a.ordinal()));
	}

	public static void onM1Pressed() { send(Action.M1); }

	private static void tick(Minecraft mc) {
		if (cutTicks > 0) cutTicks--;
		if (!active()) {
			if (blockSent) { send(Action.BLOCK_OFF); blockSent = false; }
			attackHeld = 0;
			// drain presses so they don't fire later
			while (kDash.consumeClick() || kAwaken.consumeClick()) { }
			for (int i = 0; i < 4; i++) hotbarDown[i] = false;
			lastSlot = mc.player == null ? 0 : mc.player.getInventory().getSelectedSlot();
			return;
		}
		var o = mc.options;

		// hold M1 + jump => uppercut
		if (o.keyAttack.isDown()) {
			attackHeld++;
			if (attackHeld >= 5 && o.keyJump.isDown() && !uppercutSent) { send(Action.UPPERCUT_HOLD); uppercutSent = true; }
		} else { attackHeld = 0; uppercutSent = false; }

		// moves 1-4 = hotbar keys 1-4 (edge detected), and undo the vanilla slot switch they cause
		boolean anyHotbar = false;
		for (int i = 0; i < 4; i++) {
			boolean down = o.keyHotbarSlots[i].isDown();
			if (down) anyHotbar = true;
			if (down && !hotbarDown[i]) send(Action.values()[Action.MOVE1.ordinal() + i]);
			hotbarDown[i] = down;
		}
		if (anyHotbar) mc.player.getInventory().setSelectedSlot(lastSlot);
		else lastSlot = mc.player.getInventory().getSelectedSlot();
		while (kAwaken.consumeClick()) send(Action.AWAKEN);

		// block (hold F)
		boolean b = kBlock.isDown();
		if (b != blockSent) { send(b ? Action.BLOCK_ON : Action.BLOCK_OFF); blockSent = b; }

		// dash: Q + direction. W front, S back, A left, D right (nothing held = front)
		while (kDash.consumeClick()) {
			Action d = Action.DASH_FRONT;
			if (o.keyDown.isDown()) d = Action.DASH_BACK;
			else if (o.keyLeft.isDown()) d = Action.DASH_LEFT;
			else if (o.keyRight.isDown()) d = Action.DASH_RIGHT;
			send(d);
		}
	}
}
