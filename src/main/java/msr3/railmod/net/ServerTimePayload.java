package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Clients display this clock, never their own PC time (SPEC §4). */
public record ServerTimePayload(long epochMillis, String zone) implements CustomPacketPayload {
	public static final Type<ServerTimePayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "server_time"));

	public static final StreamCodec<RegistryFriendlyByteBuf, ServerTimePayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, ServerTimePayload::epochMillis,
			ByteBufCodecs.STRING_UTF8, ServerTimePayload::zone,
			ServerTimePayload::new);

	@Override
	public Type<ServerTimePayload> type() {
		return TYPE;
	}
}
