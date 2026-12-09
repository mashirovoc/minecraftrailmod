package msr3.railmod.mixin;

import msr3.railmod.vehicle.CarEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Getting off a train takes holding sneak for a moment, and only when it is standing. */
@Mixin(Player.class)
abstract class PlayerMixin {
	private static final int HOLD_TICKS = 16;
	@Unique
	private int msr3$hold;

	@Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
	private void msr3$stayAboard(CallbackInfoReturnable<Boolean> result) {
		Player self = (Player) (Object) this;
		if (!(self.getVehicle() instanceof CarEntity car) || car.isDriver(self)) {
			return;
		}
		if (!self.isShiftKeyDown() || car.speed() > 1) {
			msr3$hold = 0;
			result.setReturnValue(false);
			return;
		}
		msr3$hold++;
		if (msr3$hold >= HOLD_TICKS) {
			msr3$hold = 0;
			result.setReturnValue(true);
			return;
		}
		if (self instanceof ServerPlayer) {
			int filled = msr3$hold * 8 / HOLD_TICKS;
			self.displayClientMessage(Component.literal("降車  " + "■".repeat(filled) + "□".repeat(8 - filled)), true);
		}
		result.setReturnValue(false);
	}
}
