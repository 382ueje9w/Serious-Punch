package com.punchmod.client;

import com.punchmod.common.Payloads.FxPayload;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Move bar with cooldown fill + ultimate meter (modelled on the Roblox reference) and cutscene overlays. */
final class PunchHud {
	private static final String[] NORMAL = {"Normal Punch", "Consecutive Punches", "Shove", "Uppercut"};
	private static final String[] ULT = {"Omni-Directional Punch", "Serious Punch", "Table Flip", "Death Counter"};
	private static final String[] TITLE = {"", "AWAKENING", "OMNI-DIRECTIONAL PUNCH", "SERIOUS PUNCH", "TABLE FLIP", "DEATH COUNTER", "COUNTER!", ""};

	private PunchHud() {}

	static void render(GuiGraphics g, DeltaTracker dt) {
		Minecraft mc = Minecraft.getInstance();
		if (!PunchClient.active() || mc.options.hideGui) return;
		Font f = mc.font;
		int w = g.guiWidth(), h = g.guiHeight();
		var s = PunchClient.state;
		boolean awakened = s != null && s.awakened();
		String[] names = awakened ? ULT : NORMAL;

		// 4 move slots
		int slotW = 56, slotH = 30, gap = 4;
		int total = 4 * slotW + 3 * gap;
		int x0 = (w - total) / 2, y = h - 62;
		for (int i = 0; i < 4; i++) {
			int x = x0 + i * (slotW + gap);
			g.fill(x, y, x + slotW, y + slotH, 0xAA202020);
			int left = s == null ? 0 : s.cdLeft()[i], max = s == null ? 1 : Math.max(1, s.cdMax()[i]);
			if (left > 0) {                                  // red cooldown fill, drains downward
				int fh = (int) (slotH * (left / (float) max));
				g.fill(x, y + slotH - fh, x + slotW, y + slotH, 0xCCB02020);
			}
			g.drawString(f, String.valueOf(i + 1), x + 3, y + 2, 0xFFFFFFFF, true);
			String n = names[i];
			if (f.width(n) > slotW - 4) n = f.plainSubstrByWidth(n, slotW - 8) + "..";
			g.drawString(f, n, x + (slotW - f.width(n)) / 2, y + 17, 0xFFDDDDDD, true);
		}

		// ultimate meter
		int bw = total, by = y - 10;
		int meter = s == null ? 0 : s.meter();
		g.fill(x0, by, x0 + bw, by + 6, 0xAA101010);
		int color = awakened ? 0xFFFFB020 : (meter >= 100 ? 0xFFFF3030 : 0xFFB02020);
		g.fill(x0, by, x0 + (int) (bw * meter / 100f), by + 6, color);
		String label = awakened ? "AWAKENED" : (meter >= 100 ? "SERIOUS MODE READY - PRESS G" : "SERIOUS MODE");
		g.drawString(f, label, (w - f.width(label)) / 2, by - 10, 0xFFFFFFFF, true);

		// dash + block indicators
		if (s != null) {
			int dx = x0 + total + 8;
			g.drawString(f, "Dash " + (s.dashLeft() > 0 ? String.format("%.1fs", s.dashLeft() / 20f) : "OK"), dx, y + 2, 0xFFFFFFFF, true);
			g.drawString(f, s.blocking() ? "BLOCKING" : "Block [F]", dx, y + 14, s.blocking() ? 0xFF55AAFF : 0xFFAAAAAA, true);
		}

		cutscene(g, f, w, h);
	}

	/** Letterbox bars, title, and a flash. Camera shake/FOV tricks are left out to avoid extra mixins. */
	private static void cutscene(GuiGraphics g, Font f, int w, int h) {
		int t = PunchClient.cutTicks, max = PunchClient.cutMax;
		if (t <= 0 || max <= 0) return;
		int type = PunchClient.cutType;
		float p = 1f - t / (float) max;                         // 0 -> 1
		if (type == FxPayload.RAGDOLL_HIT) {                    // quick red vignette when you get ragdolled
			g.fill(0, 0, w, h, ((int) (90 * (1 - p)) << 24) | 0x00FF0000);
			return;
		}
		float ease = Math.min(1f, Math.min(p * 6f, (1f - p) * 6f));   // bars slide in/out
		int bar = (int) (h * 0.13f * ease);
		g.fill(0, 0, w, bar, 0xFF000000);
		g.fill(0, h - bar, w, h, 0xFF000000);
		if (p < 0.25f) {                                        // white impact flash at the start
			g.fill(0, 0, w, h, ((int) (200 * (1 - p / 0.25f)) << 24) | 0x00FFFFFF);
		}
		String title = TITLE[Math.min(type, TITLE.length - 1)];
		if (!title.isEmpty() && ease > 0.5f) {
			var pose = g.pose();
			pose.pushMatrix();
			pose.translate(w / 2f, h * 0.25f);
			pose.scale(3f, 3f);
			g.drawString(f, title, -f.width(title) / 2, 0, 0xFFFF3030, true);
			pose.popMatrix();
		}
	}
}
