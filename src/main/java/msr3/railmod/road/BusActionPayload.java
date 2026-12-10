package msr3.railmod.road;

import msr3.railmod.RailMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** One edit made on the bus operation screen. */
public record BusActionPayload(CompoundTag data) implements CustomPacketPayload {
	public static final Type<BusActionPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "bus_action"));
	public static final StreamCodec<RegistryFriendlyByteBuf, BusActionPayload> CODEC = CustomPacketPayload.codec(
			(p, buf) -> buf.writeNbt(p.data), buf -> new BusActionPayload(buf.readNbt()));

	@Override
	public Type<BusActionPayload> type() {
		return TYPE;
	}
}
