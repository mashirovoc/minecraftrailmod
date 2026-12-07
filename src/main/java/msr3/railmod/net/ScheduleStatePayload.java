package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: lines, services, calculated times and formations. */
public record ScheduleStatePayload(boolean open, CompoundTag state) implements CustomPacketPayload {
	public static final Type<ScheduleStatePayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "schedule_state"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ScheduleStatePayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, ScheduleStatePayload::open,
			ByteBufCodecs.TRUSTED_COMPOUND_TAG, ScheduleStatePayload::state,
			ScheduleStatePayload::new);

	@Override
	public Type<ScheduleStatePayload> type() {
		return TYPE;
	}
}
