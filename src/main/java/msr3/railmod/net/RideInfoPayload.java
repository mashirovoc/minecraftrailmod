package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Server to a player riding a train: what the train is. Type and its colour, where it is bound, whether it stands at a
 * stop, the stops it has still to make (the one it stands at or runs to first), the platform of that one, and how many
 * seconds late it is.
 */
public record RideInfoPayload(String kind, int color, String destination, boolean standing, List<String> stops,
		String platform, int late)
		implements CustomPacketPayload {
	public static final Type<RideInfoPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "ride_info"));
	public static final StreamCodec<RegistryFriendlyByteBuf, RideInfoPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> {
				buf.writeUtf(payload.kind);
				buf.writeInt(payload.color);
				buf.writeUtf(payload.destination);
				buf.writeBoolean(payload.standing);
				buf.writeCollection(payload.stops, (b, name) -> b.writeUtf(name));
				buf.writeUtf(payload.platform);
				buf.writeVarInt(payload.late);
			},
			buf -> new RideInfoPayload(buf.readUtf(), buf.readInt(), buf.readUtf(), buf.readBoolean(),
					buf.readCollection(ArrayList::new, b -> b.readUtf()), buf.readUtf(), buf.readVarInt()));

	@Override
	public Type<RideInfoPayload> type() {
		return TYPE;
	}
}
