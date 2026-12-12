package msr3.railmod.net;

import msr3.railmod.RailMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Client to server: a depot screen button. Unused ids are NONE. */
public record DepotActionPayload(Action action, UUID depot, UUID formation, String name, int cars,
		UUID from, UUID to, int trips, String units, int limit) implements CustomPacketPayload {
	public enum Action {
		/** SIGN sets the destination sign; its index travels in 'cars'. SET_DEPOT moves the formation to 'depot'. EDIT changes its name and cars. */
		REGISTER, DELETE, DISPATCH, RECALL, SIGN, SET_DEPOT, EDIT
	}

	public static final UUID NONE = new UUID(0, 0);

	/** Without a top speed of its own (REGISTER and EDIT carry one in 'limit', km/h, 0 for the cars' own). */
	public DepotActionPayload(Action action, UUID depot, UUID formation, String name, int cars,
			UUID from, UUID to, int trips, String units) {
		this(action, depot, formation, name, cars, from, to, trips, units, 0);
	}

	/** Head cars at both ends and middle cars between, as in Formation.arrange. */
	public DepotActionPayload(Action action, UUID depot, UUID formation, String name, int cars, UUID from, UUID to,
			int trips, String head, String middle) {
		this(action, depot, formation, name, cars, from, to, trips,
				msr3.railmod.vehicle.Formation.encode(msr3.railmod.vehicle.Formation.arrange(cars, head, middle)));
	}

	/** With the built-in car. */
	public DepotActionPayload(Action action, UUID depot, UUID formation, String name, int cars, UUID from, UUID to,
			int trips) {
		this(action, depot, formation, name, cars, from, to, trips, "");
	}

	public static final Type<DepotActionPayload> TYPE =
			new Type<>(ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "depot_action"));
	public static final StreamCodec<RegistryFriendlyByteBuf, DepotActionPayload> CODEC =
			CustomPacketPayload.codec(DepotActionPayload::write, DepotActionPayload::new);

	private DepotActionPayload(RegistryFriendlyByteBuf buf) {
		this(buf.readEnum(Action.class), buf.readUUID(), buf.readUUID(), buf.readUtf(32), buf.readVarInt(),
				buf.readUUID(), buf.readUUID(), buf.readVarInt(), buf.readUtf(2000), buf.readVarInt());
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
		buf.writeUtf(units, 2000);
		buf.writeVarInt(limit);
	}

	@Override
	public Type<DepotActionPayload> type() {
		return TYPE;
	}
}
