package msr3.railmod.item;

import msr3.railmod.net.MarkerSettingsPayload;
import msr3.railmod.net.MarkerSettingsPayload.Kind;
import msr3.railmod.sim.RoutePlanner;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.DirectionMarker;
import msr3.railmod.track.SpotMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;
import java.util.function.BiConsumer;

/** Places one kind of marker; sneak-click opens that kind's settings. */
public final class MarkerToolItem extends RailToolItem {
	/** Set by the client; the server never opens screens. */
	public static BiConsumer<Player, Kind> openSettings = (player, kind) -> {
	};

	private final Kind kind;

	public MarkerToolItem(Properties properties, Kind kind) {
		super(properties);
		this.kind = kind;
	}

	@Override
	protected void onClientUse(Player player) {
		if (player.isShiftKeyDown()) {
			openSettings.accept(player, kind);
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
		MarkerSettingsPayload settings = ToolSessions.marker(player, kind);
		boolean facingForward = network.curve(hit.segment()).tangent(hit.s())
				.dot(Vec.fromYaw(player.getYRot())) >= 0;
		// markers face one way, the way the player looks; for both directions place two
		MarkerDirection direction = facingForward ? MarkerDirection.FORWARD : MarkerDirection.BACKWARD;
		Marker marker = create(settings, hit, direction, facingForward, player.getUUID());
		if (marker == null) {
			message(player, "msr3railmod.tool.marker_invalid");
			return false;
		}
		// the marker is the front of the train: the platform or depot extends backwards
		int length = marker instanceof StationMarker s ? s.length() : marker instanceof DepotMarker d ? d.length() : 0;
		if (length > 0 && RoutePlanner.stopPoint(network, marker, facingForward, length) == null) {
			message(player, "msr3railmod.tool.no_room_behind", length);
			return false;
		}
		network.putMarker(marker);
		message(player, "msr3railmod.tool.marker_placed");
		return true;
	}

	private static Marker create(MarkerSettingsPayload settings, TrackNetwork.Hit hit, MarkerDirection direction,
			boolean facingForward, UUID creator) {
		UUID id = UUID.randomUUID();
		long now = System.currentTimeMillis();
		String name = settings.name().strip();
		return switch (settings.kind()) {
			case SPEED -> SpeedMarker.isValidSpeed(settings.kmh())
					? new SpeedMarker(id, hit.segment(), hit.s(), direction, settings.kmh(), creator, now, "")
					: null;
			case STATION, STABLING -> {
				if (name.isEmpty() || settings.length() < 20 || settings.length() > 400) {
					yield null;
				}
				DoorSide doors = switch (settings.doors()) {
					case 0 -> facingForward ? DoorSide.LEFT : DoorSide.RIGHT;
					case 1 -> facingForward ? DoorSide.RIGHT : DoorSide.LEFT;
					default -> DoorSide.BOTH;
				};
				yield new StationMarker(id, hit.segment(), hit.s(), direction, name, settings.platform().strip(),
						settings.length(), doors, creator, now, settings.kind() == Kind.STABLING);
			}
			// a signal always faces the way the player is looking
			case SIGNAL -> new SignalMarker(id, hit.segment(), hit.s(),
					facingForward ? MarkerDirection.FORWARD : MarkerDirection.BACKWARD, creator, now);
			// a spot is told apart by its name, which a signal block's conditions use
			case SPOT -> new SpotMarker(id, hit.segment(), hit.s(), direction,
					name.isEmpty() ? "spot" + Integer.toHexString(id.hashCode() & 0xFFF) : name, creator, now);
			// a direction marker also faces the way the player looks: that is the way trains may go
			case DIRECTION -> new DirectionMarker(id, hit.segment(), hit.s(),
					facingForward ? MarkerDirection.FORWARD : MarkerDirection.BACKWARD, creator, now);
			case DEPOT -> name.isEmpty() ? null
					: new DepotMarker(id, hit.segment(), hit.s(), direction, name, 8, creator, now,
							Math.max(20, Math.min(400, settings.length())));
		};
	}
}
