package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: what the marker tool will place next. */
public record MarkerSettingsPayload(int kmh, boolean oneWay) implements CustomPacketPayload {
	public static final Type<MarkerSettingsPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "marker_settings"));
	public static final StreamCodec<RegistryFriendlyByteBuf, MarkerSettingsPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, MarkerSettingsPayload::kmh,
			ByteBufCodecs.BOOL, MarkerSettingsPayload::oneWay,
			MarkerSettingsPayload::new);

	@Override
	public Type<MarkerSettingsPayload> type() {
		return TYPE;
	}
}
