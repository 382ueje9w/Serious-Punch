package com.punchmod.server;

import net.minecraft.world.entity.Entity;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Minecraft 26.x renamed/hid a few fields I need. These helpers look them up by name at runtime so the
 * mod compiles regardless, and try every known name for "tell the client this entity's velocity changed".
 */
final class Util {
	private Util() {}
	private static boolean warned;

	/** Make the client notice a server-side velocity change (needed for knockback / dashes on players). */
	static void sync(Entity e) {
		try {
			Method m = find(e.getClass(), "markHurt");
			if (m != null) { m.setAccessible(true); m.invoke(e); return; }
		} catch (Throwable ignored) {}
		for (String n : new String[]{"hurtMarked", "needsSync", "velocityChanged"}) {
			Field f = field(e.getClass(), n);
			if (f != null && f.getType() == boolean.class) {
				try { f.setAccessible(true); f.setBoolean(e, true); return; } catch (Throwable ignored) {}
			}
		}
		if (!warned) { warned = true; System.err.println("[punchmod] could not find velocity-sync member; knockback may look laggy"); }
	}

	/** Allow rapid multi-hits by clearing the target's invulnerability frames. */
	static void resetIFrames(Entity e) {
		Field f = field(e.getClass(), "invulnerableTime");
		if (f == null) return;
		try { f.setAccessible(true); f.setInt(e, 0); } catch (Throwable ignored) {}
	}

	private static Field field(Class<?> c, String name) {
		for (; c != null; c = c.getSuperclass()) {
			try { return c.getDeclaredField(name); } catch (NoSuchFieldException ignored) {}
		}
		return null;
	}

	private static Method find(Class<?> c, String name) {
		for (; c != null; c = c.getSuperclass()) {
			try { return c.getDeclaredMethod(name); } catch (NoSuchMethodException ignored) {}
		}
		return null;
	}
}
