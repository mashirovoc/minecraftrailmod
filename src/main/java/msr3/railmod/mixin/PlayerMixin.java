package msr3.railmod.mixin;

import msr3.railmod.vehicle.Walkable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Getting off a train takes holding sneak for a moment. While the train runs that is not enough, so that
 * nobody drops off by leaning on the key: sneak is tapped once first and then held.
 */
@Mixin(Player.class)
abstract class PlayerMixin {
	private static final int HOLD_TICKS = 16;
	/** A press no longer than this is a tap, and the hold must start within the next AFTER_TAP ticks. */
	private static final int TAP_TICKS = 10;
	private static final int AFTER_TAP = 30;
	@Unique
	private int msr3$hold;
	@Unique
	private int msr3$tapped;
	@Unique
	private boolean msr3$afterTap;

	@Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
	private void msr3$stayAboard(CallbackInfoReturnable<Boolean> result) {
		Player self = (Player) (Object) this;
		if (self.getVehicle() instanceof msr3.railmod.lift.StandingRide) {
			result.setReturnValue(false);
			return;
		}
		if (!(self.getVehicle() instanceof Walkable car) || car.isDriver(self)) {
			return;
		}
		result.setReturnValue(false);
		if (!self.isShiftKeyDown()) {
			if (msr3$hold > 0 && msr3$hold <= TAP_TICKS) {
				msr3$tapped = AFTER_TAP;
			} else if (msr3$tapped > 0) {
				msr3$tapped--;
			}
			msr3$hold = 0;
			return;
		}
		if (msr3$hold == 0) {
			msr3$afterTap = msr3$tapped > 0;
			msr3$tapped = 0;
		}
		msr3$hold++;
		if (car.speed() > 1 && !msr3$afterTap) {
			return;
		}
		if (msr3$hold >= HOLD_TICKS) {
			msr3$hold = 0;
			result.setReturnValue(true);
			return;
		}
		if (self instanceof ServerPlayer) {
			int filled = msr3$hold * 8 / HOLD_TICKS;
			self.displayClientMessage(Component.literal("降車  " + "■".repeat(filled) + "□".repeat(8 - filled)), true);
		}
	}
}
