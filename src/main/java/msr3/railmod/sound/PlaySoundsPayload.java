package msr3.railmod.sound;

import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Server to client: a speaker plays these sounds, one after the other, on one of its channels; looped, they start
 * over until told otherwise. An empty list that is not looped stops the channel at once.
 */
public record PlaySoundsPayload(BlockPos pos, int channel, boolean loop, float volume, float range, List<String> sounds)
		implements CustomPacketPayload {
	/** Announcements. */
	public static final int VOICE = 0;
	/** The approach melody, which goes on until the train has stopped. */
	public static final int MELODY = 1;
	/** The warning for a passing train, which goes on until it has gone. */
	public static final int WARNING = 2;
	public static final Type<PlaySoundsPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "play_sounds"));
	public static final StreamCodec<RegistryFriendlyByteBuf, PlaySoundsPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> {
				buf.writeBlockPos(payload.pos);
				buf.writeVarInt(payload.channel);
				buf.writeBoolean(payload.loop);
				buf.writeFloat(payload.volume);
				buf.writeFloat(payload.range);
				buf.writeCollection(payload.sounds, (b, s) -> b.writeUtf(s, 64));
			},
			buf -> new PlaySoundsPayload(buf.readBlockPos(), buf.readVarInt(), buf.readBoolean(), buf.readFloat(), buf.readFloat(), buf.readCollection(ArrayList::new, b -> b.readUtf(64))));

	@Override
	public Type<PlaySoundsPayload> type() {
		return TYPE;
	}
}
