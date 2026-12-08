package msr3.railmod.fare;

import msr3.railmod.RailMod;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/** Server to client: a gate opened or refused. The client plays it, fading with distance. */
public record GateSoundPayload(BlockPos pos, boolean refused) implements CustomPacketPayload {
	public static final Type<GateSoundPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "gate_sound"));
	public static final StreamCodec<RegistryFriendlyByteBuf, GateSoundPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> {
				buf.writeBlockPos(payload.pos);
				buf.writeBoolean(payload.refused);
			},
			buf -> new GateSoundPayload(buf.readBlockPos(), buf.readBoolean()));

	static void send(ServerLevel level, BlockPos pos, boolean refused) {
		GateSoundPayload payload = new GateSoundPayload(pos.immutable(), refused);
		PlayerLookup.tracking(level, pos).forEach(player -> ServerPlayNetworking.send(player, payload));
	}

	@Override
	public Type<GateSoundPayload> type() {
		return TYPE;
	}
}
