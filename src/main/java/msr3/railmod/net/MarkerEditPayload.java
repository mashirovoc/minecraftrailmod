package msr3.railmod.net;

import msr3.railmod.RailMod;
import msr3.railmod.track.Marker;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: open the editor of this marker. */
public record MarkerEditPayload(Marker marker) implements CustomPacketPayload {
	public static final Type<MarkerEditPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "marker_edit"));
	public static final StreamCodec<RegistryFriendlyByteBuf, MarkerEditPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> MarkerCodec.write(buf, payload.marker),
			buf -> new MarkerEditPayload(MarkerCodec.read(buf)));

	@Override
	public Type<MarkerEditPayload> type() {
		return TYPE;
	}
}
