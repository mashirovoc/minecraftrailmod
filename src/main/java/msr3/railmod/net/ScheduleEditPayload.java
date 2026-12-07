package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: one editor operation. The server validates everything in it. */
public record ScheduleEditPayload(CompoundTag edit) implements CustomPacketPayload {
	public static final Type<ScheduleEditPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "schedule_edit"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ScheduleEditPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.COMPOUND_TAG, ScheduleEditPayload::edit,
			ScheduleEditPayload::new);

	@Override
	public Type<ScheduleEditPayload> type() {
		return TYPE;
	}
}
