package msr3.railmod.station;

import msr3.railmod.RailMod;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/** Server to client: a platform door opened or shut. The client plays it, fading with distance. */
public record DoorSoundPayload(BlockPos pos, boolean open) implements CustomPacketPayload {
	public static final Type<DoorSoundPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "door_sound"));
	public static final StreamCodec<RegistryFriendlyByteBuf, DoorSoundPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> {
				buf.writeBlockPos(payload.pos);
				buf.writeBoolean(payload.open);
			},
			buf -> new DoorSoundPayload(buf.readBlockPos(), buf.readBoolean()));

	static void send(ServerLevel level, BlockPos pos, boolean open) {
		DoorSoundPayload payload = new DoorSoundPayload(pos.immutable(), open);
		PlayerLookup.tracking(level, pos).forEach(player -> ServerPlayNetworking.send(player, payload));
	}

	@Override
	public Type<DoorSoundPayload> type() {
		return TYPE;
	}
}
