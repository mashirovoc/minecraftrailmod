package msr3.railmod.road;

import msr3.railmod.RailMod;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.UUID;

/** The level crossings that are closed now. */
public record RoadStatePayload(List<UUID> closed) implements CustomPacketPayload {
	public static final Type<RoadStatePayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "road_state"));
	public static final StreamCodec<RegistryFriendlyByteBuf, RoadStatePayload> CODEC = StreamCodec.composite(
			UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list(4096)), RoadStatePayload::closed, RoadStatePayload::new);

	@Override
	public Type<RoadStatePayload> type() {
		return TYPE;
	}
}
