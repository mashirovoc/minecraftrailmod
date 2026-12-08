package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server to client: the aspect every signal shows. */
public record SignalPayload(Map<UUID, Integer> aspects) implements CustomPacketPayload {
	public static final Type<SignalPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "signals"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SignalPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> buf.writeMap(payload.aspects, (b, id) -> b.writeUUID(id), (b, a) -> b.writeVarInt(a)),
			buf -> new SignalPayload(buf.readMap(HashMap::new, b -> b.readUUID(), b -> b.readVarInt())));

	@Override
	public Type<SignalPayload> type() {
		return TYPE;
	}
}
