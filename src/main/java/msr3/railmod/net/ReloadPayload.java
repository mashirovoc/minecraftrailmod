package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: read your vehicle packs again (/rail reload). */
public record ReloadPayload() implements CustomPacketPayload {
	public static final Type<ReloadPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "reload"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ReloadPayload> CODEC =
			StreamCodec.unit(new ReloadPayload());

	@Override
	public Type<ReloadPayload> type() {
		return TYPE;
	}
}
