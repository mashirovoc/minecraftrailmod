package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: the rail the track tool lays next. */
public record RailStylePayload(String style) implements CustomPacketPayload {
	public static final Type<RailStylePayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "rail_style"));
	public static final StreamCodec<RegistryFriendlyByteBuf, RailStylePayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.stringUtf8(64), RailStylePayload::style,
			RailStylePayload::new);

	@Override
	public Type<RailStylePayload> type() {
		return TYPE;
	}
}
