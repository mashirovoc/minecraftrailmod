package msr3.railmod.road;

import msr3.railmod.track.Anchor;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackPlanner;
import msr3.railmod.track.Vec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.UseOnContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Draws a road: click the start, click the end; traffic runs that way. Sneak and use removes. */
public final class RoadToolItem extends RoadItem {
	private static final TrackLimits LIMITS = new TrackLimits(5, 200);
	private static final Map<UUID, Anchor> STARTS = new HashMap<>();

	public RoadToolItem(Properties properties) {
		super(properties);
	}

	@Override
	protected boolean onUse(ServerPlayer player, RoadData data, Vec aim, UseOnContext clicked) throws TrackException {
		if (player.isShiftKeyDown()) {
			if (STARTS.remove(player.getUUID()) != null) {
				message(player, "msr3railmod.tool.cancelled");
				return false;
			}
			var hit = aim == null ? null : data.lines().nearestSegment(aim, 2);
			if (hit == null) {
				return false;
			}
			data.lines().removeSegment(hit.segment());
			message(player, "msr3railmod.road.removed");
			return true;
		}
		if (aim == null) {
			return false;
		}
		Anchor anchor = TrackPlanner.anchor(data.lines(), aim, player.getYRot());
		Anchor start = STARTS.get(player.getUUID());
		if (start == null) {
			STARTS.put(player.getUUID(), anchor);
			message(player, "msr3railmod.road.start");
			return false;
		}
		data.lines().connect(start, anchor, LIMITS);
		STARTS.remove(player.getUUID());
		message(player, "msr3railmod.road.placed");
		return true;
	}
}
