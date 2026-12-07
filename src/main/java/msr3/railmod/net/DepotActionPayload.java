package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Client to server: a depot screen button. Unused ids are NONE. */
public record DepotActionPayload(Action action, UUID depot, UUID formation, String name, int cars,
		UUID from, UUID to, int trips) implements CustomPacketPayload {
	public enum Action {
		REGISTER, DELETE, DISPATCH, RECALL
	}

	public static final UUID NONE = new UUID(0, 0);

	public static final Type<DepotActionPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "depot_action"));
	public static final StreamCodec<RegistryFriendlyByteBuf, DepotActionPayload> CODEC =
			CustomPacketPayload.codec(DepotActionPayload::write, DepotActionPayload::new);

	private DepotActionPayload(RegistryFriendlyByteBuf buf) {
		this(buf.readEnum(Action.class), buf.readUUID(), buf.readUUID(), buf.readUtf(32), buf.readVarInt(),
				buf.readUUID(), buf.readUUID(), buf.readVarInt());
	}

	private void write(RegistryFriendlyByteBuf buf) {
		buf.writeEnum(action);
		buf.writeUUID(depot);
		buf.writeUUID(formation);
		buf.writeUtf(name, 32);
		buf.writeVarInt(cars);
		buf.writeUUID(from);
		buf.writeUUID(to);
		buf.writeVarInt(trips);
	}

	@Override
	public Type<DepotActionPayload> type() {
		return TYPE;
	}
}
