package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server to the driver: what the HUD shows. Speeds in km/h, aspect -1 when there is no
 * signal ahead, departure as service-day seconds or -1.
 */
public record DriveStatePayload(boolean manual, int notch, float speed, float limit, int aspect,
		float signalDistance, int ats, boolean atc, String station, float toStop, int departure, int delay)
		implements CustomPacketPayload {
	public static final DriveStatePayload OFF =
			new DriveStatePayload(false, 0, 0, 0, -1, 0, 0, false, "", 0, -1, 0);

	public static final Type<DriveStatePayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "drive_state"));
	public static final StreamCodec<RegistryFriendlyByteBuf, DriveStatePayload> CODEC =
			CustomPacketPayload.codec(DriveStatePayload::write, DriveStatePayload::new);

	private DriveStatePayload(RegistryFriendlyByteBuf buf) {
		this(buf.readBoolean(), buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readVarInt(), buf.readFloat(),
				buf.readVarInt(), buf.readBoolean(), buf.readUtf(), buf.readFloat(), buf.readVarInt(), buf.readVarInt());
	}

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeBoolean(manual);
		buf.writeVarInt(notch);
		buf.writeFloat(speed);
		buf.writeFloat(limit);
		buf.writeVarInt(aspect);
		buf.writeFloat(signalDistance);
		buf.writeVarInt(ats);
		buf.writeBoolean(atc);
		buf.writeUtf(station);
		buf.writeFloat(toStop);
		buf.writeVarInt(departure);
		buf.writeVarInt(delay);
	}

	@Override
	public Type<DriveStatePayload> type() {
		return TYPE;
	}
}
