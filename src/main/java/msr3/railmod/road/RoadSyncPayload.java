package msr3.railmod.road;

import msr3.railmod.RailMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** All roads and their markers of the player's dimension. */
public record RoadSyncPayload(CompoundTag data) implements CustomPacketPayload {
	public static final Type<RoadSyncPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "roads"));
	public static final StreamCodec<RegistryFriendlyByteBuf, RoadSyncPayload> CODEC = CustomPacketPayload.codec(
			(p, buf) -> buf.writeNbt(p.data),
			buf -> new RoadSyncPayload((CompoundTag) buf.readNbt(NbtAccounter.unlimitedHeap())));

	@Override
	public Type<RoadSyncPayload> type() {
		return TYPE;
	}
}
