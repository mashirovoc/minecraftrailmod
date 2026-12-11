package msr3.railmod.lift;

import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** The floor screen, both ways: the floors to show, or what was chosen on it. pos is the floor block stood on. */
public record LiftPayload(BlockPos pos, CompoundTag data) implements CustomPacketPayload {
	public static final Type<LiftPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "lift"));
	public static final StreamCodec<RegistryFriendlyByteBuf, LiftPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> {
				buf.writeBlockPos(payload.pos);
				buf.writeNbt(payload.data);
			},
			buf -> new LiftPayload(buf.readBlockPos(), buf.readNbt()));

	@Override
	public Type<LiftPayload> type() {
		return TYPE;
	}
}
