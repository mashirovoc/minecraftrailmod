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

	@Override
	protected boolean onUse(ServerPlayer player, RoadData data, Vec aim, UseOnContext clicked) {
		var hit = aim == null ? null : data.lines().nearestSegment(aim, 2);
		Vec at = hit == null ? null : data.lines().curve(hit.segment()).position(hit.s());
		if (player.isShiftKeyDown()) {
			if (at != null && data.markers().values().removeIf(m -> m.kind() == kind && m.position().distance(at) < 3)) {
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
