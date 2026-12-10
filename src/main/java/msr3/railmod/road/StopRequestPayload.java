package msr3.railmod.road;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** A rider presses the button to get off at the next stop. */
public record StopRequestPayload() implements CustomPacketPayload {
	public static final Type<StopRequestPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "stop_request"));
	public static final StreamCodec<RegistryFriendlyByteBuf, StopRequestPayload> CODEC =
			StreamCodec.unit(new StopRequestPayload());

	@Override
	public Type<StopRequestPayload> type() {
		return TYPE;
	}
}
