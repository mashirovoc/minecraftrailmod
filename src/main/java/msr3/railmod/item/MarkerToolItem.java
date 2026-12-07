package msr3.railmod.item;

import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;
import java.util.function.Consumer;

/** Click places a speed limit marker; sneak-click opens the settings screen. */
public final class MarkerToolItem extends RailToolItem {
	/** Set by the client; the server never opens screens. */
	public static Consumer<Player> openSettings = player -> {
	};

	public MarkerToolItem(Properties properties) {
		super(properties);
	}

	@Override
	protected void onClientUse(Player player) {
		if (player.isShiftKeyDown()) {
			openSettings.accept(player);
		}
	}

	@Override
	protected boolean onServerUse(ServerPlayer player, NetworkData data, Vec aim) throws TrackException {
		if (player.isShiftKeyDown() || aim == null) {
			return false;
		}
		TrackNetwork network = data.network();
		TrackNetwork.Hit hit = network.nearestSegment(aim, 2);
		if (hit == null) {
			message(player, "msr3railmod.error.not_found");
			return false;
		}
		var session = ToolSessions.get(player);
		MarkerDirection direction = MarkerDirection.BOTH;
		if (session.oneWay) {
			double along = network.curve(hit.segment()).tangent(hit.s()).dot(Vec.fromYaw(player.getYRot()));
			direction = along >= 0 ? MarkerDirection.FORWARD : MarkerDirection.BACKWARD;
		}
		network.putMarker(new SpeedMarker(UUID.randomUUID(), hit.segment(), hit.s(), direction, session.kmh,
				player.getUUID(), System.currentTimeMillis(), ""));
		message(player, "msr3railmod.tool.marker_placed", session.kmh);
		return true;
	}
}
