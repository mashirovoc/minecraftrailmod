package msr3.railmod.track;

import io.netty.buffer.Unpooled;
import msr3.railmod.net.NetworkSyncPayload;
import msr3.railmod.net.ToolStatePayload;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PersistenceTest {
	private static NetworkData sample() throws TrackException {
		NetworkData data = new NetworkData();
		TrackSegment segment = data.network().connect(
				new Anchor(Anchor.Kind.FREE, new Vec(0, 64, 0), new Vec(1, 0, 0), null),
				new Anchor(Anchor.Kind.FREE, new Vec(100, 64, 100), new Vec(0, 0, 1), null),
				new TrackLimits(20, 60));
		data.network().putMarker(new SpeedMarker(UUID.randomUUID(), segment.id(), 30, MarkerDirection.FORWARD, 45,
				UUID.randomUUID(), 123, "label"));
		return data;
	}

	private static RegistryFriendlyByteBuf buffer() {
		return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
	}

	@Test
	void savedNetworkLoadsBack() throws TrackException {
		TrackNetwork before = sample().network();
		NetworkData data = sample();
		CompoundTag tag = data.save(new CompoundTag(), null);
		TrackNetwork after = NetworkData.load(tag, null).network();
		assertEquals(List.copyOf(data.network().nodes()), List.copyOf(after.nodes()));
		assertEquals(List.copyOf(data.network().segments()), List.copyOf(after.segments()));
		assertEquals(List.copyOf(data.network().markers()), List.copyOf(after.markers()));
		assertEquals(before.segments().size(), after.segments().size());
	}

	@Test
	void packetsSurviveARoundTrip() throws TrackException {
		TrackNetwork network = sample().network();
		NetworkSyncPayload sync = new NetworkSyncPayload(true, 20, 60, 1067, List.copyOf(network.nodes()),
				List.copyOf(network.segments()), List.copyOf(network.markers()));
		RegistryFriendlyByteBuf buf = buffer();
		NetworkSyncPayload.CODEC.encode(buf, sync);
		assertEquals(sync, NetworkSyncPayload.CODEC.decode(buf));

		for (UUID target : new UUID[] {null, UUID.randomUUID()}) {
			ToolStatePayload state = new ToolStatePayload(Optional.of(
					new Anchor(Anchor.Kind.NODE, new Vec(1, 2, 3), new Vec(0, 0, 1), target)));
			ToolStatePayload.CODEC.encode(buf, state);
			assertEquals(state, ToolStatePayload.CODEC.decode(buf));
		}
	}
}
