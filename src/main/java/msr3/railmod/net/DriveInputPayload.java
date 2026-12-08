package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client to server: a driving key was pressed (SPEC §11.3). */
public record DriveInputPayload(Action action) implements CustomPacketPayload {
	public enum Action {
		TOGGLE, POWER, BRAKE, EMERGENCY, DOOR_LEFT, DOOR_RIGHT, HORN
	}

	public static final Type<DriveInputPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "drive_input"));
	public static final StreamCodec<RegistryFriendlyByteBuf, DriveInputPayload> CODEC =
			CustomPacketPayload.codec((payload, buf) -> buf.writeEnum(payload.action),
					buf -> new DriveInputPayload(buf.readEnum(Action.class)));

	@Override
	public Type<DriveInputPayload> type() {
		return TYPE;
	}
}
