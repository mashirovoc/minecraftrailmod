package msr3.railmod.road;

import msr3.railmod.track.Vec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.UseOnContext;

/**
 * The bus key. Aboard a bus it takes the wheel or lets go: W and S for speed, A or D for the side to take at a fork; the bus
 * stays on the road. It brings no bus out: that is done at the
 * depot, on the bus operation screen. Sneak and use on a parked bus removes it.
 */
public final class BusKeyItem extends RoadItem {
	public BusKeyItem(Properties properties) {
		super(properties);
	}

	@Override
	protected boolean onUse(ServerPlayer player, RoadData data, Vec aim, UseOnContext clicked) {
		if (!(player.getVehicle() instanceof RoadCarEntity bus)) {
			message(player, "msr3railmod.road.board_first");
		} else if (bus.isDriver(player)) {
			bus.letGo();
			message(player, "msr3railmod.road.drive_off");
		} else if (bus.takeOver(player)) {
			message(player, "msr3railmod.road.drive_on");
		} else {
			message(player, "msr3railmod.drive.taken");
		}
		return false;
	}
}
