package msr3.railmod.net;

import msr3.railmod.RailMod;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.TrackNode;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * One batch of the dimension's track. The first batch has reset=true. Nodes are sent
 * before segments, and segments before markers.
 */
public record NetworkSyncPayload(boolean reset, double minRadius, double maxGrade, int gaugeMm,
		List<TrackNode> nodes, List<TrackSegment> segments, List<SpeedMarker> markers) implements CustomPacketPayload {
	public static final Type<NetworkSyncPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "network_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, NetworkSyncPayload> CODEC =
			CustomPacketPayload.codec(NetworkSyncPayload::write, NetworkSyncPayload::new);

	private NetworkSyncPayload(RegistryFriendlyByteBuf buf) {
		this(buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readVarInt(),
				buf.readList(b -> new TrackNode(b.readUUID(), readVec(b), readVec(b))),
				buf.readList(b -> new TrackSegment(b.readUUID(),
						b.readUUID(), b.readByte(), b.readDouble(),
						b.readUUID(), b.readByte(), b.readDouble())),
				buf.readList(b -> new SpeedMarker(b.readUUID(), b.readUUID(), b.readDouble(),
						b.readEnum(MarkerDirection.class), b.readVarInt(), b.readUUID(), b.readLong(), b.readUtf())));
	}

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeBoolean(reset);
		buf.writeDouble(minRadius);
		buf.writeDouble(maxGrade);
		buf.writeVarInt(gaugeMm);
		buf.writeCollection(nodes, (b, n) -> {
			b.writeUUID(n.id());
			writeVec(b, n.position());
			writeVec(b, n.direction());
		});
		buf.writeCollection(segments, (b, s) -> {
			b.writeUUID(s.id());
			b.writeUUID(s.a());
			b.writeByte(s.sideA());
			b.writeDouble(s.handleA());
			b.writeUUID(s.b());
			b.writeByte(s.sideB());
			b.writeDouble(s.handleB());
		});
		buf.writeCollection(markers, (b, m) -> {
			b.writeUUID(m.id());
			b.writeUUID(m.segment());
			b.writeDouble(m.s());
			b.writeEnum(m.direction());
			b.writeVarInt(m.kmh());
			b.writeUUID(m.creator());
			b.writeLong(m.createdAt());
			b.writeUtf(m.label());
		});
	}

	static void writeVec(FriendlyByteBuf buf, Vec v) {
		buf.writeDouble(v.x());
		buf.writeDouble(v.y());
		buf.writeDouble(v.z());
	}

	static Vec readVec(FriendlyByteBuf buf) {
		return new Vec(buf.readDouble(), buf.readDouble(), buf.readDouble());
	}

	@Override
	public Type<NetworkSyncPayload> type() {
		return TYPE;
	}
}
