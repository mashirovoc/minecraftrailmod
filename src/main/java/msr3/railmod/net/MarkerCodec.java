package msr3.railmod.net;

import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.RouteMarker;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.DirectionMarker;
import msr3.railmod.track.SpotMarker;
import msr3.railmod.track.StationMarker;
import net.minecraft.network.FriendlyByteBuf;

final class MarkerCodec {
	private MarkerCodec() {
	}

	static void write(FriendlyByteBuf buf, Marker marker) {
		buf.writeByte(switch (marker) {
			case SpeedMarker m -> 0;
			case StationMarker m -> 1;
			case DepotMarker m -> 2;
			case SignalMarker m -> 3;
			case RouteMarker m -> 4;
			case SpotMarker m -> 5;
			case DirectionMarker m -> 6;
		});
		buf.writeUUID(marker.id());
		buf.writeUUID(marker.segment());
		buf.writeDouble(marker.s());
		buf.writeEnum(marker.direction());
		buf.writeUUID(marker.creator());
		buf.writeLong(marker.createdAt());
		switch (marker) {
			case RouteMarker m -> {
			}
			case DirectionMarker m -> {
			}
			case SignalMarker m -> {
			}
			case SpotMarker m -> buf.writeUtf(m.name());
			case SpeedMarker m -> {
				buf.writeVarInt(m.kmh());
				buf.writeUtf(m.label());
			}
			case StationMarker m -> {
				buf.writeUtf(m.station());
				buf.writeUtf(m.platform());
				buf.writeVarInt(m.length());
				buf.writeEnum(m.doors());
				buf.writeBoolean(m.stabling());
			}
			case DepotMarker m -> {
				buf.writeUtf(m.name());
				buf.writeVarInt(m.capacity());
				buf.writeVarInt(m.length());
			}
		}
	}

	static Marker read(FriendlyByteBuf buf) {
		int type = buf.readByte();
		var id = buf.readUUID();
		var segment = buf.readUUID();
		double s = buf.readDouble();
		var direction = buf.readEnum(MarkerDirection.class);
		var creator = buf.readUUID();
		long createdAt = buf.readLong();
		return switch (type) {
			case 0 -> new SpeedMarker(id, segment, s, direction, buf.readVarInt(), creator, createdAt, buf.readUtf());
			case 1 -> new StationMarker(id, segment, s, direction, buf.readUtf(), buf.readUtf(), buf.readVarInt(),
					buf.readEnum(DoorSide.class), creator, createdAt, buf.readBoolean());
			case 2 -> new DepotMarker(id, segment, s, direction, buf.readUtf(), buf.readVarInt(), creator, createdAt,
					buf.readVarInt());
			case 3 -> new SignalMarker(id, segment, s, direction, creator, createdAt);
			case 4 -> new RouteMarker(id, segment, s, direction, creator, createdAt);
			case 6 -> new DirectionMarker(id, segment, s, direction, creator, createdAt);
			case 5 -> new SpotMarker(id, segment, s, direction, buf.readUtf(), creator, createdAt);
			default -> throw new IllegalArgumentException("Unknown marker type " + type);
		};
	}
}
