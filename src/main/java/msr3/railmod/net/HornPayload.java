package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: sound the horn of this car. */
public record HornPayload(int car) implements CustomPacketPayload {
	public static final Type<HornPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "horn"));
	public static final StreamCodec<RegistryFriendlyByteBuf, HornPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, HornPayload::car,
			HornPayload::new);

	@Override
	public Type<HornPayload> type() {
		return TYPE;
	}
}
