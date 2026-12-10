package msr3.railmod.road;

import msr3.railmod.track.Vec;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.UseOnContext;

/** Opens the bus operation screen: buses at their depots, routes and departures. */
public final class BusToolItem extends RoadItem {
	public BusToolItem(Properties properties) {
		super(properties);
	}

	@Override
	protected boolean onUse(ServerPlayer player, RoadData data, Vec aim, UseOnContext clicked) {
		RoadTraffic.sync(player.serverLevel());
		ServerPlayNetworking.send(player, new BusScreenPayload());
		return false;
	}
}
