package com.punchmod.server;

import com.punchmod.common.Action;
import com.punchmod.common.Payloads.FxPayload;
import com.punchmod.common.Payloads.StatePayload;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * All gameplay lives on the server so it works in singleplayer and on servers alike.
 * The client only sends "I pressed X" and renders the HUD from StatePayload.
 */
public final class CombatManager {
	private CombatManager() {}

	// ---- tuning -------------------------------------------------------------------------
	static final int M1_DELAY = 8;            // ticks between punches
	static final int COMBO_RESET = 25;        // ticks without punching resets the 4-hit chain
	static final int[] CD = {80, 160, 120, 140};            // normal moves 1-4
	static final int[] ULT_CD = {300, 400, 300, 400};       // omni, serious punch, table flip, death counter
	static final int DASH_CD = 30;
	static final int AWAKEN_TICKS = 800;
	static final int BLOCK_MAX = 80, BLOCK_LOCK = 40;
	static final double REACH = 3.2;

	static final class PState {
		int combo, lastM1 = -1000, nextM1;
		float meter;                          // 0..100
		int awakenedUntil = -1;
		int[] cdUntil = new int[4], cdMax = {1, 1, 1, 1};
		int dashUntil;
		int blockSince = -1, blockLockUntil;
		int counterUntil = -1;
		int busyUntil;                        // can't start another move while an ultimate plays
		boolean awakened(int now) { return now < awakenedUntil; }
		boolean blocking() { return blockSince >= 0; }
	}

	private static final Map<UUID, PState> STATES = new HashMap<>();
	private record Task(int at, Runnable run) {}
	private static final List<Task> TASKS = new ArrayList<>();

	private static PState st(ServerPlayer p) { return STATES.computeIfAbsent(p.getUUID(), k -> new PState()); }
	private static int now(ServerPlayer p) { return p.level().getServer().getTickCount(); }
	private static void later(ServerPlayer p, int delay, Runnable r) { TASKS.add(new Task(now(p) + delay, r)); }

	// ---- setup --------------------------------------------------------------------------
	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			int t = server.getTickCount();
			for (Iterator<Task> it = TASKS.iterator(); it.hasNext(); ) {   // run due tasks (tasks may add tasks)
				Task k = it.next();
				if (t >= k.at) { it.remove(); try { k.run.run(); } catch (Exception ignored) {} }
			}
			for (ServerPlayer p : server.getPlayerList().getPlayers()) tickPlayer(p, t);
		});

		// Ultimate meter fills when a player deals damage.
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
			if (source.getEntity() instanceof ServerPlayer p && entity != p && taken > 0) {
				PState s = st(p);
				if (!s.awakened(now(p))) s.meter = Math.min(100f, s.meter + taken * 3f);
			}
		});

		// Block + Death Counter intercept incoming damage.
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (!(entity instanceof ServerPlayer p)) return true;
			PState s = st(p);
			int t = now(p);
			Entity attacker = source.getEntity();
			if (t < s.counterUntil) {
				s.counterUntil = -1;
				if (attacker instanceof LivingEntity a && a.isAlive()) deathCounterStrike(p, a);
				return false;
			}
			if (s.blocking() && attacker != null) {
				Vec3 toAtk = attacker.position().subtract(p.position()).multiply(1, 0, 1);
				if (toAtk.lengthSqr() < 1e-4 || toAtk.normalize().dot(p.getLookAngle().multiply(1, 0, 1).normalize()) > 0) {
					((ServerLevel) p.level()).sendParticles(ParticleTypes.CRIT, p.getX(), p.getY() + 1.2, p.getZ(), 8, .4, .4, .4, .2);
					return false;
				}
			}
			return true;
		});
	}

	private static void tickPlayer(ServerPlayer p, int t) {
		PState s = st(p);
		if (s.combo > 0 && t - s.lastM1 > COMBO_RESET) s.combo = 0;
		if (s.blocking() && t - s.blockSince > BLOCK_MAX) { s.blockSince = -1; s.blockLockUntil = t + BLOCK_LOCK; }
		if (s.awakened(t)) s.meter = Math.max(0, 100f * (s.awakenedUntil - t) / AWAKEN_TICKS);
		if (t % 2 == 0) sendState(p, s, t);
	}

	private static void sendState(ServerPlayer p, PState s, int t) {
		int[] left = new int[4];
		for (int i = 0; i < 4; i++) left[i] = Math.max(0, s.cdUntil[i] - t);
		ServerPlayNetworking.send(p, new StatePayload((int) s.meter, s.awakened(t), s.blocking(),
				left, s.cdMax.clone(), Math.max(0, s.dashUntil - t), DASH_CD));
	}

	// ---- input dispatch -----------------------------------------------------------------
	public static void handle(ServerPlayer p, int actionId) {
		if (actionId < 0 || actionId >= Action.VALUES.length || !p.isAlive()) return;
		PState s = st(p);
		int t = now(p);
		Action a = Action.VALUES[actionId];
		switch (a) {
			case BLOCK_ON -> { if (t >= s.blockLockUntil && t >= s.busyUntil) s.blockSince = t; }
			case BLOCK_OFF -> s.blockSince = -1;
			case AWAKEN -> awaken(p, s, t);
			case DASH_FRONT, DASH_BACK, DASH_LEFT, DASH_RIGHT -> dash(p, s, t, a);
			case M1 -> m1(p, s, t);
			case UPPERCUT_HOLD -> useMove(p, s, t, 3);
			case MOVE1 -> useMove(p, s, t, 0);
			case MOVE2 -> useMove(p, s, t, 1);
			case MOVE3 -> useMove(p, s, t, 2);
			case MOVE4 -> useMove(p, s, t, 3);
		}
	}

	// ---- M1 chain -----------------------------------------------------------------------
	private static void m1(ServerPlayer p, PState s, int t) {
		if (t < s.nextM1 || t < s.busyUntil || s.blocking()) return;
		s.nextM1 = t + M1_DELAY;
		if (t - s.lastM1 > COMBO_RESET) s.combo = 0;
		s.lastM1 = t;
		p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);

		// 3 punches, jump, 4th M1 = downward foot slam
		if (s.combo == 3 && !p.onGround()) {
			s.combo = 0;
			footSlam(p);
			return;
		}
		s.combo++;
		boolean finisher = s.combo >= 4;
		if (finisher) s.combo = 0;

		LivingEntity target = nearest(p, REACH, 0.35);
		lunge(p, 0.25);
		if (target != null) {
			hit(p, target, finisher ? 4f : 2f, finisher ? 1.6 : 0.35, finisher ? 0.55 : 0.1);
			if (finisher) ragdoll(p, target);
			burst(p, target, finisher ? 14 : 5);
		}
	}

	/** True ragdoll physics aren't possible in vanilla; this launches + spins-out the victim and stuns them. */
	private static void ragdoll(ServerPlayer p, LivingEntity t) {
		Vec3 d = t.position().subtract(p.position()).multiply(1, 0, 1);
		d = d.lengthSqr() < 1e-4 ? p.getLookAngle().multiply(1, 0, 1) : d.normalize();
		t.setDeltaMovement(d.x * 1.9, 0.75, d.z * 1.9);
		t.hurtMarked = true;
		t.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 30, 4));
		t.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 30, 2));
		ServerLevel lv = (ServerLevel) p.level();
		lv.sendParticles(ParticleTypes.EXPLOSION, t.getX(), t.getY() + 1, t.getZ(), 1, 0, 0, 0, 0);
		if (t instanceof ServerPlayer sp) ServerPlayNetworking.send(sp, new FxPayload(FxPayload.RAGDOLL_HIT, 20));
	}

	private static void footSlam(ServerPlayer p) {
		LivingEntity target = nearest(p, REACH + 1, 0.0);
		p.setDeltaMovement(p.getDeltaMovement().x, -1.6, p.getDeltaMovement().z);
		p.hurtMarked = true;
		if (target != null) {
			hit(p, target, 5f, 0.2, -1.2);
			target.setDeltaMovement(0, -1.5, 0);
			target.hurtMarked = true;
			ServerLevel lv = (ServerLevel) p.level();
			lv.sendParticles(ParticleTypes.POOF, target.getX(), target.getY(), target.getZ(), 20, .5, .1, .5, .1);
			lv.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + .3, target.getZ(), 15, .4, .1, .4, .3);
		}
	}

	// ---- the 4 hotbar moves -------------------------------------------------------------
	private static void useMove(ServerPlayer p, PState s, int t, int slot) {
		if (t < s.cdUntil[slot] || t < s.busyUntil || s.blocking()) return;
		boolean ult = s.awakened(t);
		int cd = ult ? ULT_CD[slot] : CD[slot];
		s.cdUntil[slot] = t + cd;
		s.cdMax[slot] = cd;
		if (ult) ultMove(p, s, t, slot); else normalMove(p, slot);
	}

	private static void normalMove(ServerPlayer p, int slot) {
		p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
		switch (slot) {
			case 0 -> { // Normal Punch
				lunge(p, 0.5);
				LivingEntity x = nearest(p, REACH + 0.8, 0.3);
				if (x != null) { hit(p, x, 6f, 0.9, 0.2); burst(p, x, 12); }
			}
			case 1 -> { // Consecutive Punches
				for (int i = 0; i < 10; i++) later(p, i * 2, () -> {
					p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
					LivingEntity x = nearest(p, REACH + 0.8, 0.2);
					if (x != null) { hit(p, x, 1.6f, 0.05, 0.0); burst(p, x, 4); x.setDeltaMovement(x.getDeltaMovement().multiply(0.2, 1, 0.2)); x.hurtMarked = true; }
					lunge(p, 0.12);
				});
			}
			case 2 -> { // Shove
				LivingEntity x = nearest(p, REACH, 0.3);
				if (x != null) { hit(p, x, 3f, 2.2, 0.25); burst(p, x, 10);
					((ServerLevel) p.level()).sendParticles(ParticleTypes.CLOUD, x.getX(), x.getY() + .5, x.getZ(), 20, .3, .2, .3, .15); }
			}
			case 3 -> { // Uppercut
				LivingEntity x = nearest(p, REACH + 0.5, 0.3);
				p.setDeltaMovement(p.getDeltaMovement().x, 0.7, p.getDeltaMovement().z);
				p.hurtMarked = true;
				if (x != null) {
					hit(p, x, 5f, 0.1, 1.1);
					((ServerLevel) p.level()).sendParticles(ParticleTypes.SWEEP_ATTACK, x.getX(), x.getY() + 1, x.getZ(), 1, 0, 0, 0, 0);
					burst(p, x, 14);
				}
			}
		}
	}

	// ---- dash ---------------------------------------------------------------------------
	private static void dash(ServerPlayer p, PState s, int t, Action a) {
		if (t < s.dashUntil || t < s.busyUntil) return;
		s.dashUntil = t + DASH_CD;
		double yaw = Math.toRadians(p.getYRot());
		Vec3 fwd = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
		Vec3 right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
		Vec3 d = switch (a) {
			case DASH_BACK -> fwd.scale(-1);
			case DASH_LEFT -> right.scale(-1);
			case DASH_RIGHT -> right;
			default -> fwd;
		};
		p.setDeltaMovement(d.x * 1.5, 0.12, d.z * 1.5);
		p.hurtMarked = true;
		((ServerLevel) p.level()).sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + .2, p.getZ(), 10, .3, .1, .3, .02);
	}

	// ---- awakening + ultimates ----------------------------------------------------------
	private static void awaken(ServerPlayer p, PState s, int t) {
		if (s.awakened(t) || s.meter < 100f) return;
		s.awakenedUntil = t + AWAKEN_TICKS;
		s.busyUntil = t + 40;
		Arrays.fill(s.cdUntil, 0);
		p.addEffect(new MobEffectInstance(MobEffects.SPEED, AWAKEN_TICKS, 1, false, false));
		p.addEffect(new MobEffectInstance(MobEffects.STRENGTH, AWAKEN_TICKS, 1, false, false));
		p.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 40, 4, false, false));
		ServerPlayNetworking.send(p, new FxPayload(FxPayload.AWAKEN, 40));
		ServerLevel lv = (ServerLevel) p.level();
		lv.sendParticles(ParticleTypes.EXPLOSION_EMITTER, p.getX(), p.getY(), p.getZ(), 1, 0, 0, 0, 0);
		lv.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 1, p.getZ(), 60, .6, 1, .6, .25);
	}

	private static void ultMove(ServerPlayer p, PState s, int t, int slot) {
		switch (slot) {
			case 0 -> omni(p, s, t);
			case 1 -> seriousPunch(p, s, t);
			case 2 -> tableFlip(p, s, t);
			case 3 -> {
				s.counterUntil = t + 60;
				s.busyUntil = t + 20;
				ServerPlayNetworking.send(p, new FxPayload(FxPayload.DEATH_COUNTER, 30));
				((ServerLevel) p.level()).sendParticles(ParticleTypes.SOUL_FIRE_FLAME, p.getX(), p.getY() + 1, p.getZ(), 30, .4, .8, .4, .02);
			}
		}
	}

	private static void deathCounterStrike(ServerPlayer p, LivingEntity a) {
		ServerPlayNetworking.send(p, new FxPayload(FxPayload.COUNTER_HIT, 40));
		Vec3 d = a.position().subtract(p.position()).multiply(1, 0, 1);
		p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, a.position());
		hit(p, a, 25f, 0, 0);
		a.setDeltaMovement(d.normalize().scale(3.0).add(0, 0.9, 0));
		a.hurtMarked = true;
		ServerLevel lv = (ServerLevel) p.level();
		lv.sendParticles(ParticleTypes.EXPLOSION_EMITTER, a.getX(), a.getY() + 1, a.getZ(), 1, 0, 0, 0, 0);
		lv.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, a.getX(), a.getY() + 1, a.getZ(), 40, .5, .8, .5, .2);
	}

	private static void omni(ServerPlayer p, PState s, int t) {
		s.busyUntil = t + 70;
		ServerPlayNetworking.send(p, new FxPayload(FxPayload.OMNI, 70));
		ServerLevel lv = (ServerLevel) p.level();
		for (int i = 0; i < 16; i++) {
			final int n = i;
			later(p, 20 + i * 3, () -> {
				p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
				for (LivingEntity e : around(p, 5.5)) {
					hit(p, e, 2f, 0, 0);
					e.setDeltaMovement(e.getDeltaMovement().multiply(0.1, 0.1, 0.1).add(0, 0.05, 0));
					e.hurtMarked = true;
				}
				double ang = n * 2.4;
				lv.sendParticles(ParticleTypes.SWEEP_ATTACK, p.getX() + Math.cos(ang) * 2, p.getY() + 1 + (n % 3) * .4, p.getZ() + Math.sin(ang) * 2, 1, 0, 0, 0, 0);
				lv.sendParticles(ParticleTypes.CRIT, p.getX(), p.getY() + 1, p.getZ(), 10, 2.5, .8, 2.5, .3);
			});
		}
		later(p, 70, () -> {
			for (LivingEntity e : around(p, 5.5)) {
				Vec3 d = e.position().subtract(p.position()).multiply(1, 0, 1).normalize();
				hit(p, e, 5f, 0, 0);
				e.setDeltaMovement(d.x * 2, 0.6, d.z * 2); e.hurtMarked = true;
			}
			lv.sendParticles(ParticleTypes.EXPLOSION_EMITTER, p.getX(), p.getY() + 1, p.getZ(), 1, 0, 0, 0, 0);
		});
	}

	private static void seriousPunch(ServerPlayer p, PState s, int t) {
		s.busyUntil = t + 60;
		ServerPlayNetworking.send(p, new FxPayload(FxPayload.SERIOUS, 60));
		ServerLevel lv = (ServerLevel) p.level();
		later(p, 10, () -> lv.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getY() + 1, p.getZ(), 40, .5, .8, .5, .4));
		later(p, 35, () -> {
			Vec3 look = p.getLookAngle().multiply(1, 0, 1).normalize();
			p.setDeltaMovement(look.x * 1.8, 0.1, look.z * 1.8); p.hurtMarked = true;
			p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
			LivingEntity x = nearest(p, 6, 0.2);
			if (x != null) {
				hit(p, x, 40f, 0, 0);
				Vec3 d = x.position().subtract(p.position()).multiply(1, 0, 1).normalize();
				x.setDeltaMovement(d.x * 4, 0.9, d.z * 4); x.hurtMarked = true;
				lv.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x.getX(), x.getY() + 1, x.getZ(), 3, .5, .5, .5, 0);
				lv.sendParticles(ParticleTypes.CLOUD, x.getX(), x.getY() + .5, x.getZ(), 80, 2, .3, 2, .6);
			}
		});
	}

	private static void tableFlip(ServerPlayer p, PState s, int t) {
		s.busyUntil = t + 40;
		ServerPlayNetworking.send(p, new FxPayload(FxPayload.TABLE_FLIP, 40));
		ServerLevel lv = (ServerLevel) p.level();
		later(p, 15, () -> {
			for (LivingEntity e : around(p, 7)) {
				hit(p, e, 8f, 0, 0);
				Vec3 d = e.position().subtract(p.position()).multiply(1, 0, 1);
				d = d.lengthSqr() < 1e-3 ? new Vec3(0, 0, 0) : d.normalize();
				e.setDeltaMovement(d.x * 0.8, 1.5, d.z * 0.8); e.hurtMarked = true;
			}
			for (int i = 0; i < 32; i++) {
				double a = i / 32.0 * Math.PI * 2;
				lv.sendParticles(ParticleTypes.POOF, p.getX() + Math.cos(a) * 3, p.getY() + .2, p.getZ() + Math.sin(a) * 3, 4, .2, .5, .2, .3);
			}
			lv.sendParticles(ParticleTypes.EXPLOSION_EMITTER, p.getX(), p.getY(), p.getZ(), 1, 0, 0, 0, 0);
		});
	}

	// ---- helpers ------------------------------------------------------------------------
	private static void hit(ServerPlayer p, LivingEntity t, float dmg, double kbH, double kbV) {
		ServerLevel lv = (ServerLevel) p.level();
		t.invulnerableTime = 0;                                   // allow rapid multi-hits
		t.hurtServer(lv, lv.damageSources().playerAttack(p), dmg);
		if (kbH != 0 || kbV != 0) {
			Vec3 d = t.position().subtract(p.position()).multiply(1, 0, 1);
			d = d.lengthSqr() < 1e-4 ? p.getLookAngle().multiply(1, 0, 1) : d.normalize();
			t.setDeltaMovement(d.x * kbH, kbV, d.z * kbH);
			t.hurtMarked = true;
		}
	}

	private static void burst(ServerPlayer p, LivingEntity t, int n) {
		((ServerLevel) p.level()).sendParticles(ParticleTypes.CRIT, t.getX(), t.getY() + 1, t.getZ(), n, .3, .4, .3, .25);
	}

	private static void lunge(ServerPlayer p, double power) {
		Vec3 look = p.getLookAngle().multiply(1, 0, 1);
		if (look.lengthSqr() < 1e-4) return;
		look = look.normalize().scale(power);
		Vec3 v = p.getDeltaMovement();
		p.setDeltaMovement(v.x + look.x, v.y, v.z + look.z);
		p.hurtMarked = true;
	}

	/** Closest living entity in front of the player. minDot: 1 = dead ahead, 0 = anything in front half-plane. */
	private static LivingEntity nearest(ServerPlayer p, double range, double minDot) {
		Vec3 look = p.getLookAngle();
		LivingEntity best = null; double bestD = Double.MAX_VALUE;
		for (LivingEntity e : p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(range), x -> x != p && x.isAlive())) {
			Vec3 to = e.getBoundingBox().getCenter().subtract(p.getEyePosition());
			double dist = to.length();
			if (dist > range || dist < 1e-3) continue;
			if (to.normalize().dot(look) < minDot) continue;
			if (dist < bestD) { bestD = dist; best = e; }
		}
		return best;
	}

	private static List<LivingEntity> around(ServerPlayer p, double r) {
		return p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(r), x -> x != p && x.isAlive() && x.distanceTo(p) <= r);
	}
}
