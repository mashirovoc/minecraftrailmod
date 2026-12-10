package msr3.railmod.road;

import msr3.railmod.permission.RailPermissions;
import msr3.railmod.track.Vec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.UseOnContext;

/**
 * The bus key. Used on the ground it brings out a bus; aboard one it takes the wheel (W, S, A, D) or lets go.
 * Sneak and use on a parked bus removes it.
 */
public final class BusKeyItem extends RoadItem {
	private final java.util.Map<java.util.UUID, Integer> chosen = new java.util.HashMap<>();

	public BusKeyItem(Properties properties) {
		super(properties);
	}

	@Override
	protected boolean onUse(ServerPlayer player, RoadData data, Vec aim, UseOnContext clicked) {
		if (player.getVehicle() instanceof RoadCarEntity bus) {
			if (bus.isDriver(player)) {
				bus.letGo();
				message(player, "msr3railmod.road.drive_off");
			} else if (bus.takeOver(player)) {
				message(player, "msr3railmod.road.drive_on");
			} else {
				message(player, "msr3railmod.drive.taken");
			}
		} else if (player.isShiftKeyDown()) {
			// which bus the next one is
			var models = RoadPacks.busModels();
			if (!models.isEmpty()) {
				int next = (chosen.getOrDefault(player.getUUID(), -1) + 1) % models.size();
				chosen.put(player.getUUID(), next);
				message(player, "msr3railmod.road.bus_chosen", models.get(next), next + 1, models.size());
			}
		} else if (aim != null) {
			if (!RailPermissions.can(player, RailPermissions.TRACK_EDIT)) {
				return false;
			}
			RoadCarEntity bus = new RoadCarEntity(Roads.CAR, player.serverLevel());
			var models = RoadPacks.busModels();
			Integer pick = chosen.get(player.getUUID());
			bus.setVehicle(pick != null && pick < models.size() ? models.get(pick)
					: RoadPacks.pick(new java.util.Random(), true), true);
			bus.makeDrivable();
			bus.moveTo(aim.x(), aim.y(), aim.z(), player.getYRot(), 0);
			player.serverLevel().addFreshEntity(bus);
			message(player, "msr3railmod.road.bus_out");
		}
		return false;
	}
}
