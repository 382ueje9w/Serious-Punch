package com.punchmod.client.mixin;

import com.punchmod.client.PunchClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** While the combat system is active (third person), left click punches instead of vanilla attack/mine. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
	private void punchmod$startAttack(CallbackInfoReturnable<Boolean> cir) {
		if (PunchClient.active()) {
			PunchClient.onM1Pressed();
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
	private void punchmod$continueAttack(boolean down, CallbackInfo ci) {
		if (PunchClient.active()) ci.cancel();
	}
}
