package msr3.railmod.client.mixin;

import msr3.railmod.vehicle.Walkable;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A rider who is not seated is drawn standing. */
@Mixin(PlayerRenderer.class)
abstract class PlayerRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/client/player/AbstractClientPlayer;"
			+ "Lnet/minecraft/client/renderer/entity/state/PlayerRenderState;F)V", at = @At("TAIL"))
	private void msr3$standOnTrains(AbstractClientPlayer player, PlayerRenderState state, float partialTick,
			CallbackInfo info) {
		if (player.getVehicle() instanceof msr3.railmod.lift.StandingRide) {
			state.isPassenger = false;
		}
		if (player.getVehicle() instanceof Walkable car && !car.isDriver(player) && !car.rider(player.getId()).seated()) {
			state.isPassenger = false;
		}
	}
}
