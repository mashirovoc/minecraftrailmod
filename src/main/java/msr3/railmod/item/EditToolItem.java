package msr3.railmod.item;

import msr3.railmod.RailMod;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.Marker;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackNode;
import msr3.railmod.track.TrackPlanner;
import msr3.railmod.track.Vec;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;

/** Sneak-click switches between delete, split and move. */
public final class EditToolItem extends RailToolItem {
	public EditToolItem(Properties properties) {
		super(properties);
	}

	@Override
	protected boolean onServerUse(ServerPlayer player, NetworkData data, Vec aim) throws TrackException {
		var session = ToolSessions.get(player);
		if (player.isShiftKeyDown()) {
			var modes = ToolSessions.EditMode.values();
			session.editMode = modes[(session.editMode.ordinal() + 1) % modes.length];
			session.movingNode = null;
			message(player, "msr3railmod.tool.edit_mode", Component.translatable(
					"msr3railmod.edit_mode." + session.editMode.name().toLowerCase(Locale.ROOT)));
			return false;
		}
		if (aim == null) {
			return false;
		}
		TrackNetwork network = data.network();
		switch (session.editMode) {
			case DELETE -> {
				Marker marker = network.nearestMarker(aim, 1);
				if (marker instanceof DepotMarker && hasFormations(data, marker)) {
					message(player, "msr3railmod.tool.depot_in_use");
					return false;
				}
				if (marker != null) {
					network.removeMarker(marker.id());
					message(player, "msr3railmod.tool.marker_removed");
					return true;
				}
				TrackNetwork.Hit hit = network.nearestSegment(aim, 1.5);
				if (hit != null) {
					if (network.markers().stream().anyMatch(m -> m.segment().equals(hit.segment())
							&& m instanceof DepotMarker && hasFormations(data, m))) {
						message(player, "msr3railmod.tool.depot_in_use");
						return false;
					}
					network.removeSegment(hit.segment());
					message(player, "msr3railmod.tool.track_removed");
					return true;
				}
			}
			case SPLIT -> {
				TrackNetwork.Hit hit = network.nearestSegment(aim, 1.5);
				if (hit != null) {
					network.split(hit.segment(), hit.s());
					message(player, "msr3railmod.tool.track_split");
					return true;
				}
			}
			case MOVE -> {
				if (session.movingNode == null) {
					TrackNode node = network.nearestNode(aim, TrackPlanner.NODE_SNAP);
					if (node != null) {
						session.movingNode = node.id();
						message(player, "msr3railmod.tool.node_picked");
						return false;
					}
				} else {
					var track = RailMod.config().track;
					Vec target = new Vec(Math.floor(aim.x()) + 0.5, aim.y(), Math.floor(aim.z()) + 0.5);
					var id = session.movingNode;
					session.movingNode = null;
					network.moveNode(id, target, new TrackLimits(track.minRadius, track.maxGradePermille));
					message(player, "msr3railmod.tool.node_moved");
					return true;
				}
			}
		}
		message(player, "msr3railmod.error.not_found");
		return false;
	}

	private static boolean hasFormations(NetworkData data, Marker depot) {
		return data.formations().values().stream().anyMatch(f -> f.depot().equals(depot.id()));
	}
}
