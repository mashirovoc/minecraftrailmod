package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Client to server: save or delete a marker. Fields not used by its kind are ignored. */
/** doors: the side of a station's doors, as the DoorSide ordinal; -1 for no change. */
public record MarkerChangePayload(UUID marker, boolean delete, String name, String platform, int length, int kmh,
		int doors) implements CustomPacketPayload {
	public static final Type<MarkerChangePayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "marker_change"));
	public static final StreamCodec<RegistryFriendlyByteBuf, MarkerChangePayload> CODEC =
			CustomPacketPayload.codec(MarkerChangePayload::write, MarkerChangePayload::new);

	private MarkerChangePayload(RegistryFriendlyByteBuf buf) {
		this(buf.readUUID(), buf.readBoolean(), buf.readUtf(32), buf.readUtf(8), buf.readVarInt(), buf.readVarInt(),
				buf.readVarInt());
	}

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeUUID(marker);
		buf.writeBoolean(delete);
		buf.writeUtf(name, 32);
		buf.writeUtf(platform, 8);
		buf.writeVarInt(length);
		buf.writeVarInt(kmh);
		buf.writeVarInt(doors);
	}

	@Override
	public Type<MarkerChangePayload> type() {
		return TYPE;
	}
}
