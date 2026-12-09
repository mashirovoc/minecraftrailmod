package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client to server: what the marker tool will place next. 'doors' is as seen by the
 * player placing it: 0 left, 1 right, 2 both.
 */
public record MarkerSettingsPayload(Kind kind, int kmh, boolean oneWay, String name, String platform, int length,
		int doors) implements CustomPacketPayload {
	public enum Kind {
		SPEED, STATION, STABLING, DEPOT, SIGNAL, SPOT, DIRECTION
	}

	public MarkerSettingsPayload as(Kind other) {
		return new MarkerSettingsPayload(other, kmh, oneWay, name, platform, length, doors);
	}

	public static final MarkerSettingsPayload DEFAULT =
			new MarkerSettingsPayload(Kind.SPEED, 60, false, "", "1", 100, 2);

	public static final Type<MarkerSettingsPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "marker_settings"));
	public static final StreamCodec<RegistryFriendlyByteBuf, MarkerSettingsPayload> CODEC =
			CustomPacketPayload.codec(MarkerSettingsPayload::write, MarkerSettingsPayload::new);

	private MarkerSettingsPayload(RegistryFriendlyByteBuf buf) {
		this(buf.readEnum(Kind.class), buf.readVarInt(), buf.readBoolean(), buf.readUtf(32), buf.readUtf(8),
				buf.readVarInt(), buf.readVarInt());
	}

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeEnum(kind);
		buf.writeVarInt(kmh);
		buf.writeBoolean(oneWay);
		buf.writeUtf(name, 32);
		buf.writeUtf(platform, 8);
		buf.writeVarInt(length);
		buf.writeVarInt(doors);
	}

	@Override
	public Type<MarkerSettingsPayload> type() {
		return TYPE;
	}
}
