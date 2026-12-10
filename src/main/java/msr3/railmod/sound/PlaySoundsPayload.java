package msr3.railmod.sound;

import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Server to client: a speaker plays these sounds, one after the other. */
public record PlaySoundsPayload(BlockPos pos, List<String> sounds) implements CustomPacketPayload {
	public static final Type<PlaySoundsPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "play_sounds"));
	public static final StreamCodec<RegistryFriendlyByteBuf, PlaySoundsPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> {
				buf.writeBlockPos(payload.pos);
				buf.writeCollection(payload.sounds, (b, s) -> b.writeUtf(s, 64));
			},
			buf -> new PlaySoundsPayload(buf.readBlockPos(), buf.readCollection(ArrayList::new, b -> b.readUtf(64))));

	@Override
	public Type<PlaySoundsPayload> type() {
		return TYPE;
	}
}
