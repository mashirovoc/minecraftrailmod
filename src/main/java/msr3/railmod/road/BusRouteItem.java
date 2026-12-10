package msr3.railmod.road;

import msr3.railmod.track.Vec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.UseOnContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Makes bus routes: click stops in order, then sneak and use to finish. With nothing picked, sneak and use
 * changes how often buses come, or on a stop deletes the routes through it.
 */
public final class BusRouteItem extends RoadItem {
	private static final int[] INTERVALS = {60, 120, 300, 600};
	private static final Map<UUID, List<UUID>> DRAFTS = new HashMap<>();
	private static final Map<UUID, Integer> CHOSEN = new HashMap<>();

	public BusRouteItem(Properties properties) {
		super(properties);
	}

	@Override
	protected boolean onUse(ServerPlayer player, RoadData data, Vec aim, UseOnContext clicked) {
		RoadMarker stop = aim == null ? null : data.markers().values().stream()
				.filter(m -> m.kind() == RoadMarker.Kind.BUS_STOP && m.position().distance(aim) < 4)
				.min(java.util.Comparator.comparingDouble(m -> m.position().distance(aim))).orElse(null);
		List<UUID> draft = DRAFTS.getOrDefault(player.getUUID(), List.of());
		int interval = INTERVALS[CHOSEN.getOrDefault(player.getUUID(), 1)];
		if (player.isShiftKeyDown()) {
			if (draft.size() >= 2) {
				int number = 1;
				while (taken(data, "系統" + number)) {
					number++;
				}
				BusRoute route = new BusRoute(UUID.randomUUID(), "系統" + number, List.copyOf(draft), interval);
				data.routes().put(route.id(), route);
				DRAFTS.remove(player.getUUID());
				message(player, "msr3railmod.road.route_made", route.name(), draft.size(), interval);
				return true;
			}
			if (!draft.isEmpty()) {
				DRAFTS.remove(player.getUUID());
				message(player, "msr3railmod.tool.cancelled");
				return false;
			}
			if (stop != null && data.routes().values().removeIf(r -> r.stops().contains(stop.id()))) {
				message(player, "msr3railmod.road.removed");
				return true;
			}
			CHOSEN.put(player.getUUID(), (CHOSEN.getOrDefault(player.getUUID(), 1) + 1) % INTERVALS.length);
			message(player, "msr3railmod.road.value.bus", INTERVALS[CHOSEN.get(player.getUUID())]);
			return false;
		}
		if (stop == null) {
			message(player, "msr3railmod.road.no_stop");
			return false;
		}
		List<UUID> next = new ArrayList<>(draft);
		if (!next.isEmpty()) {
			RoadLayout layout = data.layout();
			var from = layout.marker(next.get(next.size() - 1));
			var to = layout.marker(stop.id());
			if (next.get(next.size() - 1).equals(stop.id()) || from == null || to == null || layout.way(
					new RoadLayout.Point(from.segment(), from.s()), new RoadLayout.Point(to.segment(), to.s())).isEmpty()) {
				message(player, "msr3railmod.road.no_way");
				return false;
			}
		}
		next.add(stop.id());
		DRAFTS.put(player.getUUID(), next);
		message(player, "msr3railmod.road.stop_added", next.size(), stop.name());
		return false;
	}

	private static boolean taken(RoadData data, String name) {
		return data.routes().values().stream().anyMatch(r -> r.name().equals(name));
	}
}
