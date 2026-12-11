package msr3.railmod.fare;

import msr3.railmod.RailMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Settings of a placed block, sent both ways: the server sends it to open the screen, the
 * client sends it back changed. kind is 0 gate, 1 vending or exchange machine, 2 platform
 * door, 3 signal, 4 station sign, 5 departure board; mode is the gate mode (else -1);
 * link is the marker tied to (nil for none).
 */
public record LookPayload(BlockPos pos, int kind, String model, int mode, UUID link, String kana, String romaji,
		List<UUID> more) implements CustomPacketPayload {
	public static final UUID NONE = new UUID(0, 0);
	/** The most platforms a departure board can show. */
	public static final int MAX_LINKS = 8;
	public static final int GATE = 0;
	public static final int MACHINE = 1;
	public static final int DOOR = 2;
	public static final int SIGNAL = 3;
	public static final int SIGN = 4;
	public static final int BOARD = 5;

	public static final Type<LookPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "look"));
	public static final StreamCodec<RegistryFriendlyByteBuf, LookPayload> CODEC = CustomPacketPayload.codec(
			(payload, buf) -> {
				buf.writeBlockPos(payload.pos);
				buf.writeVarInt(payload.kind);
				buf.writeUtf(payload.model, 64);
				buf.writeInt(payload.mode);
				buf.writeUUID(payload.link);
				buf.writeUtf(payload.kana, 40);
				buf.writeUtf(payload.romaji, 40);
				buf.writeVarInt(Math.min(MAX_LINKS, payload.more.size()));
				payload.more.stream().limit(MAX_LINKS).forEach(id -> buf.writeUUID(id));
			},
			buf -> new LookPayload(buf.readBlockPos(), buf.readVarInt(), buf.readUtf(64), buf.readInt(), buf.readUUID(),
					buf.readUtf(40), buf.readUtf(40), links(buf)));

	private static List<UUID> links(RegistryFriendlyByteBuf buf) {
		int count = buf.readVarInt();
		if (count < 0 || count > MAX_LINKS) {
			throw new IllegalArgumentException("too many links");
		}
		List<UUID> links = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			links.add(buf.readUUID());
		}
		return links;
	}

	@Override
	public Type<LookPayload> type() {
		return TYPE;
	}
}
