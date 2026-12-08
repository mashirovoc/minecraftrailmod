package msr3.railmod.fare;

import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Settings of a placed gate or machine, sent both ways: the server sends it to open the
 * screen, the client sends it back changed. mode is the gate mode, -1 for machines.
 */
public record LookPayload(BlockPos pos, String model, int mode) implements CustomPacketPayload {
	public static final Type<LookPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "look"));
	public static final StreamCodec<RegistryFriendlyByteBuf, LookPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> {
				buf.writeBlockPos(payload.pos);
				buf.writeUtf(payload.model, 64);
				buf.writeInt(payload.mode);
			},
			buf -> new LookPayload(buf.readBlockPos(), buf.readUtf(64), buf.readInt()));

	@Override
	public Type<LookPayload> type() {
		return TYPE;
	}
}
