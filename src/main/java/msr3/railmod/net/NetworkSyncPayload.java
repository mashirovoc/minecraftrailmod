package msr3.railmod.net;

import msr3.railmod.RailMod;
import msr3.railmod.track.Marker;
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
		List<TrackNode> nodes, List<TrackSegment> segments, List<Marker> markers) implements CustomPacketPayload {
	public static final Type<NetworkSyncPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "network_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, NetworkSyncPayload> CODEC =
			CustomPacketPayload.codec(NetworkSyncPayload::write, NetworkSyncPayload::new);

	private NetworkSyncPayload(RegistryFriendlyByteBuf buf) {
		this(buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readVarInt(),
				buf.readList(b -> new TrackNode(b.readUUID(), readVec(b), readVec(b))),
				buf.readList(b -> new TrackSegment(b.readUUID(),
						b.readUUID(), b.readByte(), b.readDouble(),
						b.readUUID(), b.readByte(), b.readDouble(), b.readUtf(64), b.readVarInt() - 1)),
				buf.readList(MarkerCodec::read));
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
			b.writeUtf(s.rail(), 64);
			b.writeVarInt(s.cant() + 1);
		});
		buf.writeCollection(markers, MarkerCodec::write);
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
