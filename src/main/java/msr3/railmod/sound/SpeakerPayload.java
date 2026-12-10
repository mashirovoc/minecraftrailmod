package msr3.railmod.sound;

import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** A speaker's settings: to the client to show them (with the platforms there are), to the server to keep them. */
public record SpeakerPayload(BlockPos pos, CompoundTag data) implements CustomPacketPayload {
	public static final Type<SpeakerPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "speaker"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SpeakerPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> {
				buf.writeBlockPos(payload.pos);
				buf.writeNbt(payload.data);
			},
			buf -> new SpeakerPayload(buf.readBlockPos(), buf.readNbt()));

	@Override
	public Type<SpeakerPayload> type() {
		return TYPE;
	}
}
