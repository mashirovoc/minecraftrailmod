package msr3.railmod.road;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Opens the bus operation screen; what it shows comes with the roads. */
public record BusScreenPayload() implements CustomPacketPayload {
	public static final Type<BusScreenPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "bus_screen"));
	public static final StreamCodec<RegistryFriendlyByteBuf, BusScreenPayload> CODEC =
			StreamCodec.unit(new BusScreenPayload());

	@Override
	public Type<BusScreenPayload> type() {
		return TYPE;
	}
}
