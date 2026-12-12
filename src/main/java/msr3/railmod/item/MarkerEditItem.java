package msr3.railmod.item;

import msr3.railmod.net.MarkerChangePayload;
import msr3.railmod.net.MarkerEditPayload;
import msr3.railmod.net.RailNetworking;
import msr3.railmod.permission.RailPermissions;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.SpotMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

/** Click a marker to change or delete it. Markers have their own tool, apart from the track. */
public final class MarkerEditItem extends RailToolItem {
	public MarkerEditItem(Properties properties) {
		super(properties);
	}

	@Override
	protected boolean onServerUse(ServerPlayer player, NetworkData data, Vec aim) {
		if (aim == null) {
			return false;
		}
		TrackNetwork network = data.network();
		Vec look = Vec.fromYaw(player.getYRot());
		Marker best = null;
		double bestScore = 2.5;
		for (Marker marker : network.markers()) {
			var curve = network.curve(marker.segment());
			double distance = curve.position(marker.s()).distance(aim);
			// of two markers at one spot (one per direction) take the one facing the same way
			boolean along = curve.tangent(marker.s()).dot(look) >= 0;
			double score = distance + (marker.direction() == MarkerDirection.BOTH
					|| (marker.direction() == MarkerDirection.FORWARD) == along ? 0 : 0.5);
			if (distance <= 2 && score < bestScore) {
				best = marker;
				bestScore = score;
			}
		}
		if (best == null) {
			message(player, "msr3railmod.tool.no_marker");
			return false;
		}
		ServerPlayNetworking.send(player, new MarkerEditPayload(best));
		return false;
	}

	/** What the editor screen sent back. */
	public static void apply(ServerPlayer player, MarkerChangePayload change) {
		if (!RailPermissions.can(player, RailPermissions.TRACK_EDIT)) {
			message(player, "msr3railmod.tool.no_permission");
			return;
		}
		NetworkData data = NetworkData.get(player.serverLevel());
		TrackNetwork network = data.network();
		Marker marker = network.marker(change.marker());
		if (marker == null) {
			return;
		}
		if (change.delete()) {
			if (marker instanceof DepotMarker
					&& data.formations().values().stream().anyMatch(f -> f.depot().equals(marker.id()))) {
				message(player, "msr3railmod.tool.depot_in_use");
				return;
			}
			network.removeMarker(marker.id());
			message(player, "msr3railmod.tool.marker_removed");
		} else {
			String name = change.name().strip();
			Marker changed = switch (marker) {
				case SpeedMarker m when SpeedMarker.isValidSpeed(change.kmh()) -> new SpeedMarker(m.id(), m.segment(),
						m.s(), m.direction(), change.kmh(), m.creator(), m.createdAt(), m.label());
				case StationMarker m when !name.isEmpty() && change.length() >= 20 && change.length() <= 400 ->
						new StationMarker(m.id(), m.segment(), m.s(), m.direction(), name, change.platform().strip(),
								change.length(), change.doors() >= 0 && change.doors() < msr3.railmod.track.DoorSide.values().length
										? msr3.railmod.track.DoorSide.values()[change.doors()] : m.doors(),
								m.creator(), m.createdAt(), m.stabling());
				case SpotMarker m when !name.isEmpty() -> new SpotMarker(m.id(), m.segment(), m.s(), m.direction(), name,
						m.creator(), m.createdAt());
				case DepotMarker m when !name.isEmpty() && change.length() >= 20 && change.length() <= 400 ->
						new DepotMarker(m.id(), m.segment(), m.s(), m.direction(), name, m.capacity(), m.creator(),
								m.createdAt(), change.length());
				default -> null;
			};
			if (changed == null) {
				message(player, "msr3railmod.tool.marker_invalid");
				return;
			}
			network.putMarker(changed);
			message(player, "msr3railmod.tool.marker_saved");
		}
		data.setDirty();
		RailNetworking.syncAll(player.serverLevel());
	}
}
