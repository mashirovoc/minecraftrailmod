package msr3.railmod.road;

import msr3.railmod.track.Vec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.UseOnContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Puts a marker on a road; sneak and use takes it away, or for spawn markers changes how often cars come. */
public final class RoadMarkerItem extends RoadItem {
	private static final int[] INTERVALS = {5, 10, 20, 60};
	private static final Map<UUID, Integer> CHOSEN = new HashMap<>();
	private final RoadMarker.Kind kind;

	public RoadMarkerItem(Properties properties, RoadMarker.Kind kind) {
		super(properties);
		this.kind = kind;
	}

	@Override
	protected boolean onUse(ServerPlayer player, RoadData data, Vec aim, UseOnContext clicked) {
		var hit = aim == null ? null : data.lines().nearestSegment(aim, 2);
		Vec at = hit == null ? null : data.lines().curve(hit.segment()).position(hit.s());
		if (player.isShiftKeyDown()) {
			if (at != null && data.markers().values().removeIf(m -> m.kind() == kind && m.position().distance(at) < 3)) {
				message(player, "msr3railmod.road.removed");
				return true;
			}
			if (kind == RoadMarker.Kind.SPAWN) {
				int next = (CHOSEN.getOrDefault(player.getUUID(), 1) + 1) % INTERVALS.length;
				CHOSEN.put(player.getUUID(), next);
				message(player, "msr3railmod.road.interval", INTERVALS[next]);
			}
			return false;
		}
		if (at == null) {
			message(player, "msr3railmod.error.not_found");
			return false;
		}
		RoadMarker marker = new RoadMarker(UUID.randomUUID(), kind, at,
				INTERVALS[CHOSEN.getOrDefault(player.getUUID(), 1)]);
		data.markers().put(marker.id(), marker);
		message(player, "msr3railmod.road.marker");
		return true;
	}
}
