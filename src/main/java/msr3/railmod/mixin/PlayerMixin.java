package msr3.railmod.mixin;

import msr3.railmod.vehicle.CarEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sneaking does not get off a moving train: that would drop the player on the track. */
@Mixin(Player.class)
abstract class PlayerMixin {
	@Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
	private void msr3$stayAboard(CallbackInfoReturnable<Boolean> result) {
		if (((Player) (Object) this).getVehicle() instanceof CarEntity car && car.speed() > 1) {
			result.setReturnValue(false);
		}
	}
}
