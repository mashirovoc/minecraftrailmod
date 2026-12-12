package msr3.railmod.sim;

import msr3.railmod.RailMod;
import msr3.railmod.net.DepotActionPayload;
import msr3.railmod.net.DepotStatePayload;
import msr3.railmod.permission.RailPermissions;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.StationMarker;
import msr3.railmod.vehicle.Formation;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Registration and manual dispatch of formations (SPEC §9). */
public final class DepotService {
	private DepotService() {
	}

	public static void open(ServerPlayer player) {
		if (allowed(player)) {
			send(player, true);
		}
	}

	public static void handle(ServerPlayer player, DepotActionPayload action) {
		if (!allowed(player)) {
			return;
		}
		ServerLevel level = player.serverLevel();
		String error = execute(level, action);
		player.displayClientMessage(Component.translatable(
				error == null ? "msr3railmod.depot.done" : "msr3railmod.depot.error." + error), false);
		send(player, false);
	}

	/** Performs the action; returns null or the key of what went wrong. */
	public static String execute(ServerLevel level, DepotActionPayload action) {
		NetworkData data = NetworkData.get(level);
		return switch (action.action()) {
			case REGISTER -> register(data, action);
			case DELETE -> {
				if (TrainManager.isOut(level, action.formation())) {
					yield "train_out";
				}
				if (data.formations().remove(action.formation()) != null) {
					data.setDirty();
				}
				yield null;
			}
			case DISPATCH -> dispatch(level, data, action);
			case SET_DEPOT -> setDepot(level, data, action.formation(), action.depot());
			case EDIT -> change(level, data, action);
			case SIGN -> {
				Formation formation = data.formations().get(action.formation());
				if (formation == null) {
					yield "no_formation";
				}
				data.formations().put(formation.id(), formation.withSign(Math.floorMod(action.cars(), 1000)));
				data.setDirty();
				yield null;
			}
			case RECALL -> {
				TrainManager.recall(level, action.formation());
				yield null;
			}
		};
	}

	/** Gives a formation that is not out another depot, one that is long enough for it and has room. */
	public static String setDepot(ServerLevel level, NetworkData data, UUID id, UUID depot) {
		Formation formation = data.formations().get(id);
		if (formation == null) {
			return "no_formation";
		}
		if (!(data.network().marker(depot) instanceof DepotMarker marker)) {
			return "no_depot";
		}
		if (TrainManager.isOut(level, id)) {
			return "train_out";
		}
		if (formation.length() > marker.length() + 0.5) {
			return "depot_short";
		}
		if (!formation.depot().equals(depot)
				&& data.formations().values().stream().filter(f -> f.depot().equals(depot)).count() >= marker.capacity()) {
			return "full";
		}
		TrainManager.recall(level, id);
		data.formations().put(id, new Formation(id, formation.name(), formation.units(), depot, formation.sign(), formation.limit()));
		data.setDirty();
		return null;
	}

	/** Changes the name and cars of a formation that is not out; its depot and destination sign stay. */
	private static String change(ServerLevel level, NetworkData data, DepotActionPayload action) {
		Formation formation = data.formations().get(action.formation());
		if (formation == null) {
			return "no_formation";
		}
		if (TrainManager.isOut(level, formation.id())) {
			return "train_out";
		}
		String name = action.name().strip();
		if (name.isEmpty() || name.length() > 32
				|| data.formations().values().stream().anyMatch(f -> !f.id().equals(formation.id()) && f.name().equals(name))) {
			return "name";
		}
		List<Formation.Car> units = Formation.decode(action.units());
		if (units.isEmpty() || units.size() > Formation.MAX_CARS) {
			return "cars";
		}
		if (units.stream().anyMatch(c -> !c.model().isEmpty() && !RtmPacks.vehicles().containsKey(c.model()))) {
			return "no_model";
		}
		Formation changed = new Formation(formation.id(), name, units, formation.depot(), formation.sign()).withLimit(action.limit());
		if (data.network().marker(formation.depot()) instanceof DepotMarker depot && changed.length() > depot.length() + 0.5) {
			return "depot_short";
		}
		TrainManager.recall(level, formation.id());
		data.formations().put(formation.id(), changed);
		data.setDirty();
		return null;
	}

	private static String register(NetworkData data, DepotActionPayload action) {
		if (!(data.network().marker(action.depot()) instanceof DepotMarker depot)) {
			return "no_depot";
		}
		String name = action.name().strip();
		if (name.isEmpty() || name.length() > 32
				|| data.formations().values().stream().anyMatch(f -> f.name().equals(name))) {
			return "name";
		}
		// an explicit car list, or that many built-in cars
		List<Formation.Car> units = action.units().isEmpty() ? Formation.arrange(action.cars(), "", "")
				: Formation.decode(action.units());
		if (units.isEmpty() || units.size() > Formation.MAX_CARS) {
			return "cars";
		}
		if (data.formations().values().stream().filter(f -> f.depot().equals(depot.id())).count() >= depot.capacity()) {
			return "full";
		}
		if (units.stream().anyMatch(c -> !c.model().isEmpty() && !RtmPacks.vehicles().containsKey(c.model()))) {
			return "no_model";
		}
		Formation formation = new Formation(UUID.randomUUID(), name, units, depot.id(), 0).withLimit(action.limit());
		if (formation.length() > depot.length() + 0.5) {
			return "depot_short";
		}
		data.formations().put(formation.id(), formation);
		data.setDirty();
		return null;
	}

	private static String dispatch(ServerLevel level, NetworkData data, DepotActionPayload action) {
		Formation formation = data.formations().get(action.formation());
		if (formation == null) {
			return "no_formation";
		}
		if (TrainManager.isOut(level, formation.id())) {
			return "train_out";
		}
		if (!(data.network().marker(action.from()) instanceof StationMarker from)
				|| !(data.network().marker(action.to()) instanceof StationMarker to)
				|| from.id().equals(to.id())) {
			return "stations";
		}
		if (data.network().marker(formation.depot()) instanceof DepotMarker depot
				&& formation.length() > depot.length() + 0.5) {
			return "depot_short";
		}
		if (from.length() < formation.length() || to.length() < formation.length()) {
			return "platform_short";
		}
		if (action.trips() < 1 || action.trips() > 50) {
			return "stations";
		}
		List<UUID> stops = new ArrayList<>();
		stops.add(from.id());
		for (int i = 0; i < action.trips(); i++) {
			stops.add(to.id());
			stops.add(from.id());
		}
		stops.add(formation.depot());
		List<Train.Call> calls = stops.stream().map(Train.Call::at).toList();


		Train.Settings settings = TrainManager.settings();
		if (Train.canRun(data.network(), formation, calls, settings)
				&& !TrainManager.canPlace(level, Train.dispatch(data.network(), formation, calls, settings))) {
			return "occupied";
		}
		if (!Train.canRun(data.network(), formation, calls, settings)) {
			return "no_route";
		}
		TrainManager.add(level, Train.dispatch(data.network(), formation, calls, settings));
		return null;
	}

	private static boolean allowed(ServerPlayer player) {
		boolean ok = RailPermissions.can(player, RailPermissions.DEPOT_MANAGE);
		if (!ok) {
			player.displayClientMessage(Component.translatable("msr3railmod.depot.error.no_permission"), false);
		}
		return ok;
	}

	private static void send(ServerPlayer player, boolean open) {
		ServerLevel level = player.serverLevel();
		List<DepotStatePayload.Entry> entries = NetworkData.get(level).formations().values().stream()
				.map(f -> new DepotStatePayload.Entry(f.id(), f.name(), f.cars(), f.depot(), f.head(), f.sign(),
						TrainManager.isOut(level, f.id()), Formation.encode(f.units()), f.limit(), f.packTop()))
				.toList();
		ServerPlayNetworking.send(player, new DepotStatePayload(open, entries));
	}
}
