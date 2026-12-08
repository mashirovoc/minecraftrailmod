package msr3.railmod.vehicle;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: where the player now is in a car, or that they step out of a door. */
public record WalkPayload(int car, float x, float z, boolean seated, boolean leave) implements CustomPacketPayload {
	public static final Type<WalkPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "walk"));
	public static final StreamCodec<RegistryFriendlyByteBuf, WalkPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> {
				buf.writeVarInt(payload.car);
				buf.writeFloat(payload.x);
				buf.writeFloat(payload.z);
				buf.writeBoolean(payload.seated);
				buf.writeBoolean(payload.leave);
			},
			buf -> new WalkPayload(buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readBoolean(),
					buf.readBoolean()));

	@Override
	public Type<WalkPayload> type() {
		return TYPE;
	}
}
