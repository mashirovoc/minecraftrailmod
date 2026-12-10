package msr3.railmod.road;

import msr3.railmod.track.Vec;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.UseOnContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Puts a marker on a road; sneak and use takes it away, or with nothing there changes what the next one says
 * (how often cars come, the speed, the signal group).
 */
public final class RoadMarkerItem extends RoadItem {
	private final Map<UUID, Integer> chosen = new HashMap<>();
	private final RoadMarker.Kind kind;
	private final int[] values;
	private final int first;

	public RoadMarkerItem(Properties properties, RoadMarker.Kind kind, int first, int... values) {
		super(properties);
		this.kind = kind;
		this.first = first;
		this.values = values;
	}

	private int value(ServerPlayer player) {
		return values.length == 0 ? 0 : values[chosen.getOrDefault(player.getUUID(), first)];
	}

	/** Puts the crossing on this road and on any lane beside it, so one click does both ways. */
	private boolean placeCrossing(ServerPlayer player, RoadData data, msr3.railmod.track.TrackNetwork.Hit road) {
		var rails = msr3.railmod.track.NetworkData.get(player.serverLevel()).network();
		var roads = data.lines();
		Crossings.Site site = Crossings.find(rails, roads.curve(road.segment()), road.s());
		if (site == null) {
			message(player, "msr3railmod.road.no_rail");
			return false;
		}
		add(data, site);
		for (var segment : roads.segments()) {
			if (segment.id().equals(road.segment())) {
				continue;
			}
			var curve = roads.curve(segment.id());
			double s = curve.closest(site.centre());
			if (curve.position(s).distance(site.centre()) < 12) {
				Crossings.Site beside = Crossings.find(rails, curve, s);
				if (beside != null && beside.centre().distance(site.centre()) < 12) {
					add(data, beside);
				}
			}
		}
		message(player, "msr3railmod.road.marker");
		return true;
	}

	private static void add(RoadData data, Crossings.Site site) {
		data.markers().values().removeIf(m -> m.kind() == RoadMarker.Kind.CROSSING && m.position().distance(site.centre()) < 3);
		RoadMarker marker = new RoadMarker(UUID.randomUUID(), RoadMarker.Kind.CROSSING, site.centre(),
				(int) Math.round(site.half() * 10), "");
		data.markers().put(marker.id(), marker);
	}

	@Override
	protected boolean onUse(ServerPlayer player, RoadData data, Vec aim, UseOnContext clicked) {
		var hit = aim == null ? null : data.lines().nearestSegment(aim, 2);
		Vec found = hit == null ? null : data.lines().curve(hit.segment()).position(hit.s());
		Vec at = found;
		if (player.isShiftKeyDown()) {
			if (aim != null && data.markers().values().removeIf(m -> m.kind() == kind && Math.hypot(m.position().x() - aim.x(),
					m.position().z() - aim.z()) < (kind == RoadMarker.Kind.CROSSING ? m.value() / 10.0 + 9 : 4))) {
				// routes cannot call at a stop that is gone
				data.routes().values().removeIf(r -> r.stops().stream().anyMatch(id -> !data.markers().containsKey(id)));
				data.buses().values().removeIf(b -> !data.markers().containsKey(b.depot()));
				data.departures().values().removeIf(d -> !data.buses().containsKey(d.bus()) || !data.routes().containsKey(d.route()));
				message(player, "msr3railmod.road.removed");
				return true;
			}
			if (values.length > 0) {
				chosen.put(player.getUUID(), (chosen.getOrDefault(player.getUUID(), first) + 1) % values.length);
				message(player, "msr3railmod.road.value." + kind.name().toLowerCase(java.util.Locale.ROOT), value(player));
			}
			return false;
		}
		if (at == null) {
			message(player, "msr3railmod.error.not_found");
			return false;
		}
		if (kind == RoadMarker.Kind.CROSSING) {
			return placeCrossing(player, data, hit);
		}
		String name = "";
		if (kind == RoadMarker.Kind.BUS_STOP || kind == RoadMarker.Kind.BUS_DEPOT) {
			// an item renamed on an anvil names the stop
			var custom = player.getMainHandItem().get(DataComponents.CUSTOM_NAME);
			name = custom != null ? custom.getString()
					: (kind == RoadMarker.Kind.BUS_STOP ? "バス停" : "車庫") + (1 + data.markers().values().stream().filter(m -> m.kind() == kind).count());
		}
		RoadMarker marker = new RoadMarker(UUID.randomUUID(), kind, at, value(player), name);
		data.markers().put(marker.id(), marker);
		message(player, "msr3railmod.road.marker");
		return true;
	}
}
