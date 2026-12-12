package msr3.railmod.sim;

import msr3.railmod.schedule.Duty;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import msr3.railmod.RailMod;
import msr3.railmod.net.RailNetworking;
import msr3.railmod.net.ScheduleStatePayload;
import msr3.railmod.permission.RailPermissions;
import msr3.railmod.schedule.Departure;
import msr3.railmod.schedule.Line;
import msr3.railmod.schedule.ScheduleNbt;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.Timetable;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.NetworkData;
import msr3.railmod.RailMod;
import msr3.railmod.track.RouteMarker;
import msr3.railmod.vehicle.Formation;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Server side of the line, service and timetable editor. Edits carry the version they
 * were based on; a stale one is refused instead of overwriting (SPEC §15).
 */
public final class ScheduleEditor {
	private static final int MAX_ITEMS = 100;

	private ScheduleEditor() {
	}

	public static void open(ServerPlayer player) {
		if (allowed(player)) {
			send(player, true, "");
		}
	}

	public static void handle(ServerPlayer player, CompoundTag edit) {
		if (!allowed(player)) {
			return;
		}
		String error = execute(player.serverLevel(), edit, player.getUUID());
		send(player, false, error == null ? "msr3railmod.schedule.done" : "msr3railmod.schedule.error." + error);
	}

	/** Performs one editor operation; returns null or the key of what went wrong. */
	public static String execute(ServerLevel level, CompoundTag edit, UUID creator) {
		NetworkData data = NetworkData.get(level);
		String error;
		try {
			error = apply(data, edit, creator);
		} catch (RuntimeException e) {
			error = "invalid";
		}
		if (error == null) {
			data.setDirty();
			// route points are track markers: the client map needs them
			RailNetworking.syncAll(level);
		}
		return error;
	}

	private static String apply(NetworkData data, CompoundTag edit, UUID creator) {
		switch (edit.getString("op")) {
			case "putLine" -> {
				Line line = ScheduleNbt.readLine(edit.getCompound("line"));
				Line old = data.lines().get(line.id());
				if (old != null && old.version() != line.version()) {
					return "conflict";
				}
				if (line.name().isBlank() || line.name().length() > 32 || line.symbol().length() > 4
						|| line.stations().size() > MAX_ITEMS || old == null && data.lines().size() >= MAX_ITEMS) {
					return "invalid";
				}
				data.lines().put(line.id(), new Line(line.id(), line.version() + 1, line.name(), line.symbol(),
						line.color(), line.stations()));
			}
			case "putService" -> {
				Service service = ScheduleNbt.readService(edit.getCompound("service"));
				Service old = data.services().get(service.id());
				if (old != null && old.version() != service.version()) {
					return "conflict";
				}
				if (service.name().isBlank() || service.name().length() > 32 || service.type().length() > 16
						|| service.stops().size() > Service.MAX_STOPS
						|| old == null && data.services().size() >= MAX_ITEMS) {
					return "invalid";
				}
				if (!service.stops().isEmpty() && (service.stops().get(0).pass()
						|| service.stops().get(service.stops().size() - 1).pass())) {
					return "pass_end";
				}
				addRoutePoints(data, edit.getList("vias", Tag.TAG_COMPOUND), creator);
				// departures are only changed by the timetable operations
				data.services().put(service.id(), new Service(service.id(), service.version() + 1, service.name(),
						service.type(), service.typeColor(), service.stops(),
						old == null ? List.of() : old.departures(), old == null ? Service.NO_LINE : old.line(),
						// the in-game screen does not send these: they stay as they were
						old != null && !edit.getCompound("service").contains("state") ? old.state() : service.state(),
						old != null && !edit.getCompound("service").contains("deadhead") && !edit.getCompound("service").contains("state")
								? old.deadhead() : service.deadhead()));
				if (old != null) {
					// a changed route must not leave a train unable to get home
					String broken = check(data, old, data.services().get(service.id()));
					if (broken != null) {
						data.services().put(old.id(), old);
						dropUnusedRoutePoints(data);
						return broken;
					}
				}
				dropUnusedRoutePoints(data);
			}
			case "assignLine" -> {
				Service found = data.services().get(edit.getUUID("id"));
				UUID line = edit.getUUID("line");
				if (found == null || !line.equals(Service.NO_LINE) && !data.lines().containsKey(line)) {
					return "invalid";
				}
				data.services().put(found.id(), found.withLine(line));
			}
			case "deleteLine" -> data.lines().remove(edit.getUUID("id"));
			case "deleteService" -> {
				data.services().remove(edit.getUUID("id"));
				dropUnusedRoutePoints(data);
			}
			case "addDepartures", "copyDepartures", "deleteDeparture", "assignDeparture", "coupleDeparture" -> {
				return timetable(data, edit);
			}
			default -> {
				return "invalid";
			}
		}
		return null;
	}

	private static void addRoutePoints(NetworkData data, ListTag points, UUID creator) {
		for (int i = 0; i < Math.min(points.size(), Service.MAX_STOPS); i++) {
			CompoundTag point = points.getCompound(i);
			UUID id = point.getUUID("id");
			UUID segment = point.getUUID("segment");
			if (data.network().marker(id) == null && data.network().segment(segment) != null) {
				double s = Math.max(0, Math.min(data.network().curve(segment).length(), point.getDouble("s")));
				data.network().putMarker(new RouteMarker(id, segment, s, MarkerDirection.BOTH, creator,
						System.currentTimeMillis()));
			}
		}
	}

	private static void dropUnusedRoutePoints(NetworkData data) {
		Set<UUID> used = new HashSet<>();
		data.services().values().forEach(s -> s.stops().forEach(stop -> used.add(stop.platform())));
		for (var marker : List.copyOf(data.network().markers())) {
			if (marker instanceof RouteMarker && !used.contains(marker.id())) {
				data.network().removeMarker(marker.id());
			}
		}
	}

	/**
	 * Whether a departure of this route may run coupled with 'with': none at all, or one of another route and
	 * formation that shares one end with it and is not itself carried by a third.
	 */
	private static boolean couples(NetworkData data, Service service, UUID departure, UUID with) {
		Departure mine = service.departures().stream().filter(d -> d.id().equals(departure)).findFirst().orElse(null);
		if (mine == null) {
			return false;
		}
		if (with.equals(Departure.UNASSIGNED)) {
			return true;
		}
		for (Service other : data.services().values()) {
			for (Departure d : other.departures()) {
				if (d.id().equals(with)) {
					return !other.id().equals(service.id()) && !d.formation().equals(mine.formation())
							&& d.with().equals(Departure.UNASSIGNED)
							&& Coupling.shared(data.network(), other.stops(), service.stops()) != null;
				}
			}
		}
		return false;
	}

	private static String timetable(NetworkData data, CompoundTag edit) {
		Service service = data.services().get(edit.getUUID("id"));
		if (service == null) {
			return "no_service";
		}
		if (edit.getString("op").equals("deleteDeparture")) {
			UUID departure = edit.getUUID("departure");
			return put(data, service, service.withDepartures(
					service.departures().stream().filter(d -> !d.id().equals(departure)).toList()));
		}
		if (edit.getString("op").equals("coupleDeparture")) {
			UUID departure = edit.getUUID("departure");
			UUID with = edit.getUUID("with");
			if (!couples(data, service, departure, with)) {
				return "couple";
			}
			ScheduleRunner.forget(departure);
			ScheduleRunner.forget(with);
			return put(data, service, service.withDepartures(service.departures().stream()
					.map(d -> d.id().equals(departure)
							? new Departure(d.id(), d.time(), d.formation(), d.times(), d.state(), with) : d).toList()));
		}
		UUID formation = edit.getUUID("formation");
		if (!formation.equals(Departure.UNASSIGNED) && !data.formations().containsKey(formation)) {
			return "no_formation";
		}
		if (edit.getString("op").equals("assignDeparture")) {
			UUID departure = edit.getUUID("departure");
			ScheduleRunner.forget(departure);
			return put(data, service, service.withDepartures(service.departures().stream()
					.map(d -> d.id().equals(departure) ? new Departure(d.id(), d.time(), formation, d.times(), d.state(), d.with()) : d).toList()));
		}
		List<Departure> added;
		if (edit.getString("op").equals("copyDepartures")) {
			Service source = data.services().get(edit.getUUID("source"));
			if (source == null) {
				return "no_service";
			}
			added = Timetable.shifted(source.departures(), edit.getInt("offset"), formation);
		} else {
			int from = edit.getInt("from");
			int to = edit.getInt("to");
			int interval = edit.getInt("interval");
			if (from < 0 || to >= 48 * 3600 || to < from || from != to && interval < 60) {
				return "time";
			}
			added = Timetable.repeat(from, to, Math.max(60, interval), formation);
		}
		added.forEach(d -> ScheduleRunner.forget(d.id()));
		return put(data, service, service.withDepartures(Timetable.merge(service.departures(), added)));
	}

	/** Stores a service's new timetable unless it would leave a train that cannot get back to its depot. */
	private static String put(NetworkData data, Service old, Service next) {
		data.services().put(next.id(), next);
		String broken = check(data, old, next);
		if (broken != null) {
			data.services().put(old.id(), old);
		} else {
			follow(data);
		}
		return broken;
	}

	/**
	 * A set's trip paired with a train's keeps to that train: one that runs with it from the start is at its time; one
	 * that comes to join it leaves its siding so as to be at the joining station a minute after the train arrives.
	 * So the times of such a trip are not set by hand: they follow whatever the train's are.
	 */
	public static void follow(NetworkData data) {
		for (Service service : List.copyOf(data.services().values())) {
			List<Departure> next = new ArrayList<>(service.departures());
			boolean changed = false;
			for (int i = 0; i < next.size(); i++) {
				Departure d = next.get(i);
				Departure primary = d.with().equals(Departure.UNASSIGNED) ? null : data.services().values().stream()
						.flatMap(s -> s.departures().stream()).filter(x -> x.id().equals(d.with())).findFirst().orElse(null);
				Service main = primary == null ? null : data.services().values().stream()
						.filter(s -> s.departures().contains(primary)).findFirst().orElse(null);
				var how = main == null ? null : Coupling.shared(data.network(), main.stops(), service.stops());
				if (how == null) {
					continue;
				}
				int time = primary.time();
				if (!how.split()) {
					var mine = data.formations().get(d.formation());
					var theirs = data.formations().get(primary.formation());
					if (mine == null || theirs == null) {
						continue;
					}
					var settings = ScheduleRunner.calculation();
					var runs = TimetableCalculator.calculate(data.network(), service.stops(), mine.length(), mine.spec(), settings);
					var train = TimetableCalculator.calculate(data.network(), main.stops(), theirs.length(), theirs.spec(), settings);
					long stops = main.stops().stream().filter(s -> !s.pass()).count();
					long its = service.stops().stream().filter(s -> !s.pass()).count();
					if (runs == null || train == null || stops - how.count() >= train.size() || its - how.count() >= runs.size()) {
						continue;
					}
					time += train.get((int) (stops - how.count())).arrive() + 60 - runs.get((int) (its - how.count())).arrive();
				}
				if (time != d.time()) {
					next.set(i, new Departure(d.id(), time, d.formation(), d.times(), d.state(), d.with()));
					changed = true;
				}
			}
			if (changed) {
				next.sort(java.util.Comparator.comparingInt(Departure::time));
				data.services().put(service.id(), service.withDepartures(next));
			}
		}
	}

	/**
	 * Whether a change from 'old' to 'next' (already stored) breaks a duty: a formation that could run its day
	 * and come home before must still be able to. One that already could not may be edited, to be put right.
	 */
	private static String check(NetworkData data, Service old, Service next) {
		Set<UUID> touched = new HashSet<>();
		old.departures().forEach(d -> touched.add(d.formation()));
		next.departures().forEach(d -> touched.add(d.formation()));
		touched.remove(Departure.UNASSIGNED);
		for (UUID formation : touched) {
			if (!comesHome(data, formation)) {
				data.services().put(old.id(), old);
				boolean before = comesHome(data, formation);
				data.services().put(next.id(), next);
				if (before) {
					return "no_return";
				}
			}
		}
		return null;
	}

	/** Whether every duty of the formation has a route from its depot, through its trips and back to it. */
	private static boolean comesHome(NetworkData data, UUID id) {
		var formation = data.formations().get(id);
		if (formation == null) {
			return true;
		}
		Map<UUID, List<TimetableCalculator.Entry>> plans = new HashMap<>();
		Map<UUID, Departure> departures = new HashMap<>();
		List<Duty.Trip> trips = new ArrayList<>();
		for (Service service : data.services().values()) {
			for (Departure departure : service.departures()) {
				if (!departure.formation().equals(id)) {
					continue;
				}
				var entries = plans.computeIfAbsent(service.id(), k -> TimetableCalculator.calculate(data.network(),
						service.stops(), formation.length(), formation.spec(), ScheduleRunner.calculation()));
				if (entries == null) {
					return false;
				}
				departures.put(departure.id(), departure);
				trips.add(new Duty.Trip(departure.id(), service.id(), departure.time(),
						departure.time() + DutyPlanner.duration(entries, departure.times())));
			}
		}
		for (List<Duty.Trip> block : Duty.blocks(trips, RailMod.config().schedule.stayOutMin * 60)) {
			List<DutyPlanner.Leg> legs = block.stream().map(t -> new DutyPlanner.Leg(t.time(), plans.get(t.service()),
					departures.get(t.departure()).times())).toList();
			if (!Train.canRun(data.network(), formation,
					DutyPlanner.calls(legs, formation.depot(), RailMod.config().schedule.minTurnaroundSec), TrainManager.settings())) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Sets departures of a route as a whole, from the timetable grid: changed ones by id, new ones with new ids.
	 * Departures not named stay. Returns null or what is wrong.
	 */
	public static String setDepartures(ServerLevel level, UUID id, List<Departure> changed) {
		NetworkData data = NetworkData.get(level);
		Service service = data.services().get(id);
		if (service == null) {
			return "no_service";
		}
		Map<UUID, Departure> all = new java.util.LinkedHashMap<>();
		service.departures().forEach(d -> all.put(d.id(), d));
		for (Departure d : changed) {
			if (d.time() < 0 || d.time() >= 48 * 3600 || d.times().size() > Service.MAX_STOPS
					|| d.times().stream().anyMatch(t -> t < -1 || t >= 48 * 3600) || !d.state().valid()) {
				return "time";
			}
			if (!d.formation().equals(Departure.UNASSIGNED) && !data.formations().containsKey(d.formation())) {
				return "no_formation";
			}
			// the sheet does not know about coupling: keep what the departure had
			var had = all.get(d.id());
			all.put(d.id(), had == null ? d
					: new Departure(d.id(), d.time(), d.formation(), d.times(), d.state(), had.with()));
		}
		if (all.size() > Service.MAX_DEPARTURES) {
			return "invalid";
		}
		String error = put(data, service,
				service.withDepartures(all.values().stream().sorted(java.util.Comparator.comparingInt(Departure::time)).toList()));
		if (error == null) {
			changed.forEach(d -> ScheduleRunner.forget(d.id()));
			data.setDirty();
			RailNetworking.syncAll(level);
		}
		return error;
	}

	private static boolean allowed(ServerPlayer player) {
		boolean ok = RailPermissions.can(player, RailPermissions.SCHEDULE_EDIT);
		if (!ok) {
			player.displayClientMessage(Component.translatable("msr3railmod.schedule.error.no_permission"), true);
		}
		return ok;
	}

	private static void send(ServerPlayer player, boolean open, String message) {
		NetworkData data = NetworkData.get(player.serverLevel());
		CompoundTag state = new CompoundTag();
		state.putString("message", message);
		state.putInt("dayStart", LocalTime.parse(RailMod.config().serviceDayStart).toSecondOfDay());
		state.putInt("minTurnaround", RailMod.config().schedule.minTurnaroundSec);
		state.putInt("stayOut", RailMod.config().schedule.stayOutMin * 60);
		ListTag lines = new ListTag();
		data.lines().values().forEach(line -> lines.add(ScheduleNbt.write(line)));
		state.put("lines", lines);

		ListTag services = new ListTag();
		for (Service service : data.services().values()) {
			CompoundTag tag = ScheduleNbt.write(service);
			// times are for the formation that runs it, or the shortest registered one
			Formation reference = service.departures().stream()
					.map(d -> data.formations().get(d.formation()))
					.filter(f -> f != null)

					.findFirst()
					.orElse(data.formations().values().stream()
							.min(java.util.Comparator.comparingDouble(Formation::length)).orElse(null));
			var entries = TimetableCalculator.calculate(data.network(), service.stops(),
					reference == null ? 20 : reference.length(),
					reference == null ? msr3.railmod.vehicle.VehicleSpec.BUILT_IN : reference.spec(),
					ScheduleRunner.calculation());
			if (entries != null) {
				ListTag times = new ListTag();
				for (var entry : entries) {
					CompoundTag t = new CompoundTag();
					t.putUUID("platform", entry.platform());
					t.putInt("arrive", entry.arrive());
					t.putInt("depart", entry.depart());
					t.putDouble("run", entry.runSeconds());
					t.putDouble("max", entry.maxSpeed() * 3.6);
					times.add(t);
				}
				tag.put("times", times);
			}
			services.add(tag);
		}
		state.put("services", services);

		ListTag formations = new ListTag();
		for (Formation formation : data.formations().values()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", formation.id());
			t.putString("name", formation.name());
			t.putInt("cars", formation.cars());
			formations.add(t);
		}
		state.put("formations", formations);
		ServerPlayNetworking.send(player, new ScheduleStatePayload(open, state));
	}
}
