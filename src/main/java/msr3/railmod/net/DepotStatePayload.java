package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.UUID;

/** Server to client: the registered formations, for the depot screen. */
public record DepotStatePayload(boolean open, List<Entry> formations) implements CustomPacketPayload {
	public record Entry(UUID id, String name, int cars, UUID depot, String head, int sign, boolean out, String units, int limit, int top) {
	}

	public static final Type<DepotStatePayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "depot_state"));
	public static final StreamCodec<RegistryFriendlyByteBuf, DepotStatePayload> CODEC =
			CustomPacketPayload.codec(DepotStatePayload::write, DepotStatePayload::new);

	private DepotStatePayload(RegistryFriendlyByteBuf buf) {
		this(buf.readBoolean(), buf.readList(b -> new Entry(b.readUUID(), b.readUtf(), b.readVarInt(), b.readUUID(),
				b.readUtf(), b.readVarInt(),
				b.readBoolean(), b.readUtf(2000), b.readVarInt(), b.readVarInt())));
	}

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeBoolean(open);
		buf.writeCollection(formations, (b, e) -> {
			b.writeUUID(e.id());
			b.writeUtf(e.name());
			b.writeVarInt(e.cars());
			b.writeUUID(e.depot());
			b.writeUtf(e.head());
			b.writeVarInt(e.sign());
			b.writeBoolean(e.out());
			b.writeUtf(e.units(), 2000);
			b.writeVarInt(e.limit());
			b.writeVarInt(e.top());
		});
	}

	@Override
	public Type<DepotStatePayload> type() {
		return TYPE;
	}
}
