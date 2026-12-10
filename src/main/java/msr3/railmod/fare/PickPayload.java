package msr3.railmod.fare;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Choosing the model of a block before placing it. To the client: open the list for this kind of block, with
 * the present choice. To the server: the choice for the item in hand.
 */
public record PickPayload(int kind, String choice) implements CustomPacketPayload {
	public static final Type<PickPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "pick"));
	public static final StreamCodec<RegistryFriendlyByteBuf, PickPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> {
				buf.writeVarInt(payload.kind);
				buf.writeUtf(payload.choice, 64);
			},
			buf -> new PickPayload(buf.readVarInt(), buf.readUtf(64)));

	@Override
	public Type<PickPayload> type() {
		return TYPE;
	}
}
