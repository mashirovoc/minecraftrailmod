package msr3.railmod.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import msr3.railmod.RailMod;
import msr3.railmod.net.DepotActionPayload;
import msr3.railmod.net.RailNetworking;
import msr3.railmod.permission.Role;
import msr3.railmod.permission.Roles;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.schedule.CarState;
import msr3.railmod.schedule.Departure;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.ServiceTime;
import msr3.railmod.schedule.Stop;
import msr3.railmod.sim.DepotService;
import msr3.railmod.sim.RoutePlanner;
import msr3.railmod.sim.RoutePoint;
import msr3.railmod.sim.ScheduleEditor;
import msr3.railmod.sim.TimetableCalculator;
import msr3.railmod.sim.Train;
import msr3.railmod.sim.TrainManager;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.Marker;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.RouteMarker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.SpotMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.Formation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the web pages show and change. Runs on the server thread. Overworld only. */
final class WebData {
	private WebData() {
	}

	/** Passenger information: no depots, stabling tracks, signals or route points. */
	static JsonObject passengerMap(MinecraftServer server) {
		ServerLevel level = server.overworld();
		NetworkData data = NetworkData.get(level);
		TrackNetwork network = data.network();
		ServiceTime clock = TrainManager.clock();
		double now = clock.at(Instant.now()).seconds();
		JsonObject root = new JsonObject();
		root.addProperty("now", (int) now);
		root.add("track", track(network));

		Map<String, List<StationMarker>> stations = new LinkedHashMap<>();
		for (Marker marker : network.markers()) {
			if (marker instanceof StationMarker s && !s.stabling()) {
				stations.computeIfAbsent(s.station(), k -> new ArrayList<>()).add(s);
			}
		}
		Map<String, List<JsonObject>> boards = new LinkedHashMap<>();
		JsonArray lines = new JsonArray();
		for (Service service : data.services().values()) {
			var entries = TimetableCalculator.calculate(network, service.stops(), 20, settings());
			if (entries == null) {
				continue;
			}
			List<String> names = new ArrayList<>();
			for (var entry : entries) {
				if (network.marker(entry.platform()) instanceof StationMarker s && !s.stabling()) {
					names.add(s.station());
				}
			}
			if (names.size() < 2) {
				continue;
			}
			JsonObject line = new JsonObject();
			line.addProperty("name", service.name());
			line.addProperty("type", service.type());
			line.addProperty("color", color(service.typeColor()));
			JsonArray stops = new JsonArray();
			names.forEach(stops::add);
			line.add("stations", stops);
			line.add("path", path(network, service.stops()));
			// routes of one line are shown as one: under the line's name and colour
			var group = data.lines().get(service.line());
			line.addProperty("group", group == null ? service.id().toString() : group.id().toString());
			line.addProperty("groupName", group == null ? service.name() : group.name());
			line.addProperty("groupColor", color(group == null ? service.typeColor() : group.color()));
			line.addProperty("lined", group != null);
			line.addProperty("symbol", group == null ? "" : group.symbol());
			lines.add(line);

			String destination = names.get(names.size() - 1);
			for (Departure departure : service.departures()) {
				int start = clock.normalize(departure.time());
				for (int i = 0; i + 1 < entries.size(); i++) {
					int time = start + entries.get(i).depart();
					if (time >= now - 30 && network.marker(entries.get(i).platform()) instanceof StationMarker s
							&& !s.stabling()) {
						JsonObject row = new JsonObject();
						row.addProperty("time", time);
						row.addProperty("line", service.name());
						row.addProperty("type", service.type());
						row.addProperty("color", color(service.typeColor()));
						row.addProperty("destination", destination);
						row.addProperty("platform", s.platform());
						boards.computeIfAbsent(s.station(), k -> new ArrayList<>()).add(row);
					}
				}
			}
		}
		root.add("lines", lines);

		JsonArray list = new JsonArray();
		stations.forEach((name, platforms) -> {
			JsonObject station = new JsonObject();
			station.addProperty("name", name);
			double x = 0;
			double z = 0;
			for (StationMarker platform : platforms) {
				Vec p = position(network, platform);
				x += p.x();
				z += p.z();
			}
			station.addProperty("x", x / platforms.size());
			station.addProperty("z", z / platforms.size());
			JsonArray board = new JsonArray();
			boards.getOrDefault(name, List.of()).stream()
					.sorted(Comparator.comparingInt(row -> row.get("time").getAsInt()))
					.limit(8).forEach(board::add);
			station.add("departures", board);
			list.add(station);
		});
		root.add("stations", list);
		root.add("trains", trains(level, network));
		return root;
	}

	private static JsonArray trains(ServerLevel level, TrackNetwork network) {
		JsonArray trains = new JsonArray();
		for (Train train : TrainManager.trains(level)) {
			Vec p = train.carPose(0)[0];
			JsonObject object = new JsonObject();
			object.addProperty("name", train.formation().name());
			object.addProperty("x", p.x());
			object.addProperty("z", p.z());
			object.addProperty("speed", Math.round(train.speed() * 3.6));
			object.addProperty("delay", Math.round(train.delay()));
			object.addProperty("stopped", train.speed() == 0);
			object.addProperty("next", network.marker(train.currentStop()) instanceof StationMarker s && !s.stabling()
					? s.station() : "");
			trains.add(object);
		}
		return trains;
	}

	private static TimetableCalculator.Settings settings() {
		var config = RailMod.config();
		return new TimetableCalculator.Settings(config.schedule.defaultDwellSec, config.schedule.margin,
				config.sim.lateralAccel);
	}

	private static String color(int rgb) {
		return String.format("#%06x", rgb & 0xFFFFFF);
	}

	private static Vec position(TrackNetwork network, Marker marker) {
		return network.curve(marker.segment()).position(marker.s());
	}

	private static JsonArray point(Vec p) {
		JsonArray a = new JsonArray();
		a.add(Math.round(p.x() * 10) / 10.0);
		a.add(Math.round(p.z() * 10) / 10.0);
		return a;
	}

	private static JsonArray track(TrackNetwork network) {
		JsonArray track = new JsonArray();
		for (TrackSegment segment : network.segments()) {
			TrackCurve curve = network.curve(segment.id());
			int pieces = Math.max(1, (int) (curve.length() / 8));
			JsonObject object = new JsonObject();
			object.addProperty("id", segment.id().toString());
			JsonArray points = new JsonArray();
			for (int i = 0; i <= pieces; i++) {
				points.add(point(curve.position(curve.length() * i / pieces)));
			}
			object.addProperty("length", curve.length());
			object.add("points", points);
			track.add(object);
		}
		return track;
	}

	/** The track from entry to entry, as the trains would run it. */
	private static JsonArray path(TrackNetwork network, List<Stop> stops) {
		JsonArray path = new JsonArray();
		RoutePoint here = null;
		for (int i = 1; i < stops.size(); i++) {
			Marker from = network.marker(stops.get(i - 1).platform());
			Marker to = network.marker(stops.get(i).platform());
			if (from == null || to == null) {
				continue;
			}
			List<RoutePoint> starts = here == null ? List.of(new RoutePoint(from.segment(), from.s(), true),
					new RoutePoint(from.segment(), from.s(), false))
					: stops.get(i - 1).pass() ? List.of(here) : List.of(here, here.reversed());
			msr3.railmod.sim.Route best = null;
			for (RoutePoint start : starts) {
				var route = RoutePlanner.plan(network, start, to, 0);
				if (route != null && (best == null || route.length() < best.length())) {
					best = route;
					if (here != null) {
						break;
					}
				}
			}
			if (best == null) {
				here = null;
				continue;
			}
			int pieces = Math.max(1, (int) (best.length() / 8));
			for (int p = 0; p <= pieces; p++) {
				path.add(point(best.position(best.length() * p / pieces)));
			}
			here = best.point(best.length());
		}
		return path;
	}

	/** Everything the editing pages need; builders get the map and markers, admins the rest. */
	static JsonObject editor(MinecraftServer server, Role role) {
		ServerLevel level = server.overworld();
		NetworkData data = NetworkData.get(level);
		TrackNetwork network = data.network();
		JsonObject root = new JsonObject();
		root.add("track", track(network));
		root.add("trains", trains(level, network));
		root.add("signalBlocks", signalBlocks(level));
		JsonArray markers = new JsonArray();
		for (Marker marker : network.markers()) {
			Vec p = position(network, marker);
			JsonObject object = new JsonObject();
			object.addProperty("id", marker.id().toString());
			object.addProperty("x", p.x());
			object.addProperty("z", p.z());
			switch (marker) {
				case StationMarker m -> {
					object.addProperty("kind", m.stabling() ? "stabling" : "station");
					object.addProperty("station", m.station());
					object.addProperty("platform", m.platform());
					object.addProperty("length", m.length());
					object.addProperty("doors", m.doors().name());
				}
				case DepotMarker m -> {
					object.addProperty("kind", "depot");
					object.addProperty("name", m.name());
					object.addProperty("length", m.length());
				}
				case SpeedMarker m -> {
					object.addProperty("kind", "speed");
					object.addProperty("kmh", m.kmh());
				}
				case SignalMarker m -> {
					object.addProperty("kind", "signal");
					object.addProperty("aspect", TrainManager.aspect(level, m.id()));
					object.addProperty("forward", m.direction() != MarkerDirection.BACKWARD);
				}
				case SpotMarker m -> {
					object.addProperty("kind", "spot");
					object.addProperty("name", m.name());
				}
				case RouteMarker m -> object.addProperty("kind", "route");
				case msr3.railmod.track.DirectionMarker m -> {
					object.addProperty("kind", "direction");
					object.addProperty("forward", m.direction() != MarkerDirection.BACKWARD);
				}
			}
			markers.add(object);
		}
		root.add("markers", markers);
		if (!role.atLeast(Role.ADMIN)) {
			return root;
		}

		ServiceTime clock = TrainManager.clock();
		root.addProperty("now", (int) clock.at(Instant.now()).seconds());
		root.addProperty("dayStart", java.time.LocalTime.parse(RailMod.config().serviceDayStart).toSecondOfDay());
		root.addProperty("minTurnaround", RailMod.config().schedule.minTurnaroundSec);
		root.addProperty("stayOut", RailMod.config().schedule.stayOutMin * 60);

		JsonArray services = new JsonArray();
		for (Service service : data.services().values()) {
			JsonObject object = new JsonObject();
			object.addProperty("id", service.id().toString());
			object.addProperty("version", service.version());
			object.addProperty("name", service.name());
			object.addProperty("type", service.type());
			object.addProperty("color", color(service.typeColor()));
			JsonArray stops = new JsonArray();
			for (Stop stop : service.stops()) {
				JsonObject s = new JsonObject();
				s.addProperty("platform", stop.platform().toString());
				s.addProperty("pass", stop.pass());
				s.addProperty("dwell", stop.dwellSec());
				s.addProperty("run", stop.runSec());
				stops.add(s);
			}
			object.add("stops", stops);
			JsonArray departures = new JsonArray();
			for (Departure departure : service.departures()) {
				JsonObject d = new JsonObject();
				d.addProperty("id", departure.id().toString());
				d.addProperty("time", clock.normalize(departure.time()));
				d.addProperty("formation", departure.formation().toString());
				d.addProperty("with", departure.with().toString());
				JsonArray set = new JsonArray();
				departure.times().forEach(set::add);
				d.add("times", set);
				d.add("state", state(departure.state()));
				departures.add(d);
			}
			object.add("departures", departures);
			object.addProperty("line", service.line().toString());
			object.add("state", state(service.state()));
			Formation reference = data.formations().values().stream()
					.min(Comparator.comparingDouble(Formation::length)).orElse(null);
			var entries = TimetableCalculator.calculate(network, service.stops(),
					reference == null ? 20 : reference.length(), settings());
			if (entries != null) {
				JsonArray times = new JsonArray();
				JsonArray leaves = new JsonArray();
				entries.forEach(e -> times.add(e.arrive()));
				entries.forEach(e -> leaves.add(e.depart()));
				object.add("times", times);
				object.add("leaves", leaves);
				object.add("path", path(network, service.stops()));
			}
			services.add(object);
		}
		root.add("services", services);
		JsonArray groups = new JsonArray();
		for (var line : data.lines().values()) {
			JsonObject object = new JsonObject();
			object.addProperty("id", line.id().toString());
			object.addProperty("version", line.version());
			object.addProperty("name", line.name());
			object.addProperty("symbol", line.symbol());
			object.addProperty("color", color(line.color()));
			groups.add(object);
		}
		root.add("lines", groups);

		JsonArray formations = new JsonArray();
		for (Formation formation : data.formations().values()) {
			JsonObject object = new JsonObject();
			object.addProperty("id", formation.id().toString());
			object.addProperty("name", formation.name());
			object.addProperty("depot", formation.depot().toString());
			object.addProperty("sign", formation.sign());
			object.addProperty("out", TrainManager.isOut(level, formation.id()));
			object.addProperty("length", formation.length());
			JsonArray units = new JsonArray();
			formation.units().forEach(u -> {
				JsonObject car = new JsonObject();
				car.addProperty("model", u.model());
				car.addProperty("reversed", u.reversed());
				units.add(car);
			});
			object.add("units", units);
			formations.add(object);
		}
		root.add("formations", formations);

		JsonArray vehicles = new JsonArray();
		RtmPacks.vehicles().values().forEach(v -> {
			JsonObject object = new JsonObject();
			object.addProperty("id", v.id());
			object.addProperty("length", v.spec().carLength());
			object.addProperty("maxSpeed", Math.round(v.spec().maxSpeed() * 3.6));
			object.addProperty("seats", v.seats().size());
			JsonArray signs = new JsonArray();
			v.rollsign().names().forEach(signs::add);
			object.add("signs", signs);
			vehicles.add(object);
		});
		root.add("vehicles", vehicles);

		JsonArray players = new JsonArray();
		for (var player : server.getPlayerList().getPlayers()) {
			JsonObject object = new JsonObject();
			object.addProperty("id", player.getUUID().toString());
			object.addProperty("name", player.getGameProfile().getName());
			object.addProperty("role", Roles.of(server, player.getGameProfile()).name());
			players.add(object);
		}
		root.add("players", players);
		return root;
	}

	private static JsonArray signalBlocks(ServerLevel level) {
		JsonArray blocks = new JsonArray();
		for (var entity : msr3.railmod.signal.SignalBlocks.all(level)) {
			JsonObject object = new JsonObject();
			object.addProperty("x", entity.getBlockPos().getX());
			object.addProperty("y", entity.getBlockPos().getY());
			object.addProperty("z", entity.getBlockPos().getZ());
			object.addProperty("power", entity.power());
			JsonArray links = new JsonArray();
			for (var link : entity.links()) {
				JsonObject l = new JsonObject();
				Object[] what = msr3.railmod.signal.SignalBlocks.describe(level, link);
				l.addProperty("alias", link.alias());
				l.addProperty("kind", (Integer) what[0]);
				l.addProperty("label", (String) what[1]);
				var reading = entity.readings().get(link.alias());
				if (reading != null) {
					l.addProperty("occupied", reading.occupied());
					l.addProperty("passes", Math.round(reading.passes()));
					l.addProperty("departs", Math.round(reading.departs()));
					l.addProperty("aspect", reading.aspect());
				}
				links.add(l);
			}
			object.add("links", links);
			JsonArray rules = new JsonArray();
			for (int i = 0; i < entity.rules().size(); i++) {
				var rule = entity.rules().get(i);
				JsonObject r = new JsonObject();
				r.addProperty("expr", rule.expr());
				r.addProperty("cap", rule.cap());
				r.addProperty("power", rule.power());
				r.addProperty("error", i < entity.errors().size() ? entity.errors().get(i) : "");
				rules.add(r);
			}
			object.add("rules", rules);
			blocks.add(object);
		}
		return blocks;
	}

	/** A signal block's rules and link names from the web page. */
	private static String signalBlock(ServerLevel level, JsonObject edit) {
		net.minecraft.core.BlockPos pos = new net.minecraft.core.BlockPos(edit.get("x").getAsInt(), edit.get("y").getAsInt(),
				edit.get("z").getAsInt());
		if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof msr3.railmod.signal.SignalControlEntity entity)) {
			return "not_found";
		}
		var aliases = new ArrayList<String>();
		for (JsonElement a : edit.getAsJsonArray("aliases")) {
			aliases.add(a.getAsString());
		}
		var rules = new ArrayList<msr3.railmod.signal.SignalControlEntity.Rule>();
		for (JsonElement r : edit.getAsJsonArray("rules")) {
			JsonObject o = r.getAsJsonObject();
			rules.add(new msr3.railmod.signal.SignalControlEntity.Rule(o.get("expr").getAsString(),
					o.get("cap").getAsInt(), o.get("power").getAsInt()));
		}
		if (aliases.size() > msr3.railmod.signal.SignalControlEntity.MAX_LINKS
				|| rules.size() > msr3.railmod.signal.SignalControlEntity.MAX_RULES) {
			return "invalid";
		}
		msr3.railmod.signal.SignalBlocks.apply(level, entity, aliases, rules);
		return null;
	}

	static Role needed(String op) {
		return op.equals("deleteMarker") || op.equals("renameStation") || op.equals("setMarker") ? Role.BUILDER : Role.ADMIN;
	}

	/** Returns null, or the key of what went wrong. */
	static String edit(MinecraftServer server, JsonObject edit, UUID user) {
		ServerLevel level = server.overworld();
		NetworkData data = NetworkData.get(level);
		String op = edit.get("op").getAsString();
		try {
			return switch (op) {
				case "putService", "deleteService", "addDepartures", "copyDepartures", "deleteDeparture",
						"assignDeparture", "coupleDeparture" -> ScheduleEditor.execute(level, tag(edit), user);
				case "register", "deleteFormation", "dispatch", "recall", "sign" -> depot(level, edit);
				case "setDepot" -> setDepot(level, data, uuid(edit, "formation"), uuid(edit, "depot"));
				case "putLine" -> putLine(data, edit);
				case "deleteLine" -> deleteLine(data, uuid(edit, "id"));
				case "assignLine" -> assignLine(data, uuid(edit, "id"), uuid(edit, "line"));
				case "setDepartures" -> setDepartures(level, edit);
				case "signalBlock" -> signalBlock(level, edit);
				case "deleteMarker" -> deleteMarker(level, data, uuid(edit, "id"));
				case "renameStation" -> renameStation(level, data, uuid(edit, "id"), edit);
				case "setMarker" -> setMarker(level, data, uuid(edit, "id"), edit);
				case "setRole" -> {
					Roles.setBuilder(server, uuid(edit, "player"), edit.get("builder").getAsBoolean());
					yield null;
				}
				default -> "invalid";
			};
		} catch (RuntimeException e) {
			return "invalid";
		}
	}

	private static String putLine(NetworkData data, JsonObject edit) {
		UUID id = uuid(edit, "id");
		var old = data.lines().get(id);
		String name = edit.get("name").getAsString().strip();
		String symbol = edit.get("symbol").getAsString().strip();
		String color = edit.get("color").getAsString();
		if (old != null && old.version() != edit.get("version").getAsInt()) {
			return "conflict";
		}
		if (name.isEmpty() || name.length() > 32 || symbol.length() > 4 || !color.matches("#[0-9a-fA-F]{6}")
				|| old == null && data.lines().size() >= 100) {
			return "invalid";
		}
		data.lines().put(id, new msr3.railmod.schedule.Line(id, old == null ? 1 : old.version() + 1, name, symbol,
				Integer.parseInt(color.substring(1), 16), old == null ? List.of() : old.stations()));
		data.setDirty();
		return null;
	}

	private static String deleteLine(NetworkData data, UUID id) {
		data.lines().remove(id);
		data.services().replaceAll((k, s) -> s.line().equals(id) ? s.withLine(Service.NO_LINE) : s);
		data.setDirty();
		return null;
	}

	private static String assignLine(NetworkData data, UUID service, UUID line) {
		Service found = data.services().get(service);
		if (found == null || !line.equals(Service.NO_LINE) && !data.lines().containsKey(line)) {
			return "not_found";
		}
		data.services().put(service, found.withLine(line));
		data.setDirty();
		return null;
	}

	private static JsonArray state(CarState state) {
		JsonArray array = new JsonArray();
		for (int value : state.toArray()) {
			array.add(value);
		}
		return array;
	}

	/** The "state" of a web object: [lights, pantograph, sign], -1 where it leaves it open. */
	private static CarState state(JsonObject object) {
		if (!object.has("state")) {
			return CarState.UNSET;
		}
		JsonArray a = object.getAsJsonArray("state");
		CarState state = new CarState(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
		return state.valid() ? state : CarState.UNSET;
	}

	private static String setDepartures(ServerLevel level, JsonObject edit) {
		var changed = new ArrayList<Departure>();
		for (JsonElement element : edit.getAsJsonArray("departures")) {
			JsonObject d = element.getAsJsonObject();
			var times = new ArrayList<Integer>();
			for (JsonElement t : d.getAsJsonArray("times")) {
				times.add(t.getAsInt());
			}
			changed.add(new Departure(uuid(d, "id"), d.get("time").getAsInt(), uuid(d, "formation"), List.copyOf(times), state(d)));
			if (changed.size() > Service.MAX_DEPARTURES) {
				return "invalid";
			}
		}
		return msr3.railmod.sim.ScheduleEditor.setDepartures(level, uuid(edit, "id"), changed);
	}

	private static UUID uuid(JsonObject object, String key) {
		return object.has(key) && !object.get(key).isJsonNull() ? UUID.fromString(object.get(key).getAsString())
				: DepotActionPayload.NONE;
	}

	/** Gives a formation that is not out another depot, one that is long enough for it. */
	private static String setDepot(ServerLevel level, NetworkData data, UUID id, UUID depot) {
		Formation formation = data.formations().get(id);
		if (formation == null || !(data.network().marker(depot) instanceof DepotMarker marker)) {
			return "not_found";
		}
		if (msr3.railmod.sim.TrainManager.isOut(level, id)) {
			return "train_out";
		}
		if (formation.length() > marker.length() + 0.5) {
			return "depot_short";
		}
		if (!formation.depot().equals(depot) && data.formations().values().stream()
				.filter(f -> f.depot().equals(depot)).count() >= marker.capacity()) {
			return "full";
		}
		msr3.railmod.sim.TrainManager.recall(level, id);
		data.formations().put(id, new Formation(id, formation.name(), formation.units(), depot, formation.sign()));
		data.setDirty();
		return null;
	}

	private static String depot(ServerLevel level, JsonObject edit) {
		var action = switch (edit.get("op").getAsString()) {
			case "register" -> DepotActionPayload.Action.REGISTER;
			case "deleteFormation" -> DepotActionPayload.Action.DELETE;
			case "dispatch" -> DepotActionPayload.Action.DISPATCH;
			case "recall" -> DepotActionPayload.Action.RECALL;
			default -> DepotActionPayload.Action.SIGN;
		};
		StringBuilder units = new StringBuilder();
		if (edit.has("units")) {
			List<Formation.Car> cars = new ArrayList<>();
			for (JsonElement element : edit.getAsJsonArray("units")) {
				JsonObject car = element.getAsJsonObject();
				cars.add(new Formation.Car(car.get("model").getAsString(), car.get("reversed").getAsBoolean()));
			}
			units.append(Formation.encode(cars));
		}
		return DepotService.execute(level, new DepotActionPayload(action, uuid(edit, "depot"), uuid(edit, "formation"),
				edit.has("name") ? edit.get("name").getAsString() : "",
				edit.has("sign") ? edit.get("sign").getAsInt() : 0,
				uuid(edit, "from"), uuid(edit, "to"), edit.has("trips") ? edit.get("trips").getAsInt() : 1,
				units.toString()));
	}

	private static String deleteMarker(ServerLevel level, NetworkData data, UUID id) {
		Marker marker = data.network().marker(id);
		if (marker == null) {
			return "not_found";
		}
		if (marker instanceof DepotMarker && data.formations().values().stream().anyMatch(f -> f.depot().equals(id))) {
			return "depot_in_use";
		}
		data.network().removeMarker(id);
		data.setDirty();
		RailNetworking.syncAll(level);
		return null;
	}

	/** What the game's marker editor changes of the other markers: a speed limit, a depot's or a spot's name, a depot's length. */
	private static String setMarker(ServerLevel level, NetworkData data, UUID id, JsonObject edit) {
		Marker marker = data.network().marker(id);
		String name = edit.has("name") ? edit.get("name").getAsString().strip() : "";
		int length = edit.has("length") ? edit.get("length").getAsInt() : 0;
		Marker changed = switch (marker) {
			case msr3.railmod.track.SpeedMarker m when edit.has("kmh") && msr3.railmod.track.SpeedMarker.isValidSpeed(edit.get("kmh").getAsInt()) ->
					new msr3.railmod.track.SpeedMarker(m.id(), m.segment(), m.s(), m.direction(), edit.get("kmh").getAsInt(), m.creator(),
							m.createdAt(), m.label());
			case DepotMarker m when !name.isEmpty() && name.length() <= 32 && length >= 20 && length <= 400
					&& data.formations().values().stream().filter(f -> f.depot().equals(m.id())).allMatch(f -> f.length() <= length + 0.5) ->
					new DepotMarker(m.id(), m.segment(), m.s(), m.direction(), name, m.capacity(), m.creator(), m.createdAt(), length);
			case msr3.railmod.track.SpotMarker m when !name.isEmpty() && name.length() <= 32 ->
					new msr3.railmod.track.SpotMarker(m.id(), m.segment(), m.s(), m.direction(), name, m.creator(), m.createdAt());
			case null, default -> null;
		};
		if (changed == null) {
			return "invalid";
		}
		data.network().putMarker(changed);
		data.setDirty();
		RailNetworking.syncAll(level);
		return null;
	}

	private static String renameStation(ServerLevel level, NetworkData data, UUID id, JsonObject edit) {
		if (!(data.network().marker(id) instanceof StationMarker s)) {
			return "not_found";
		}
		String station = edit.get("station").getAsString().strip();
		String platform = edit.get("platform").getAsString().strip();
		int length = edit.get("length").getAsInt();
		if (station.isEmpty() || station.length() > 32 || platform.length() > 8 || length < 20 || length > 400) {
			return "invalid";
		}
		msr3.railmod.track.DoorSide doors = s.doors();
		if (edit.has("doors")) {
			try {
				doors = msr3.railmod.track.DoorSide.valueOf(edit.get("doors").getAsString());
			} catch (IllegalArgumentException e) {
				return "invalid";
			}
		}
		data.network().putMarker(new StationMarker(s.id(), s.segment(), s.s(), s.direction(), station, platform, length,
				doors, s.creator(), s.createdAt(), s.stabling()));
		data.setDirty();
		RailNetworking.syncAll(level);
		return null;
	}

	/** The editor's JSON in the NBT form the schedule operations take. */
	private static CompoundTag tag(JsonObject edit) {
		CompoundTag tag = new CompoundTag();
		tag.putString("op", edit.get("op").getAsString());
		for (String key : new String[] {"id", "formation", "departure", "with", "source"}) {
			if (edit.has(key)) {
				tag.putUUID(key, UUID.fromString(edit.get(key).getAsString()));
			}
		}
		for (String key : new String[] {"from", "to", "interval", "offset"}) {
			if (edit.has(key)) {
				tag.putInt(key, edit.get(key).getAsInt());
			}
		}
		if (edit.has("service")) {
			JsonObject service = edit.getAsJsonObject("service");
			CompoundTag t = new CompoundTag();
			t.putUUID("id", UUID.fromString(service.get("id").getAsString()));
			t.putInt("version", service.get("version").getAsInt());
			t.putString("name", service.get("name").getAsString());
			t.putString("type", service.get("type").getAsString());
			t.putInt("typeColor", Integer.parseInt(service.get("color").getAsString().substring(1), 16));
			ListTag stops = new ListTag();
			for (JsonElement element : service.getAsJsonArray("stops")) {
				JsonObject stop = element.getAsJsonObject();
				CompoundTag s = new CompoundTag();
				s.putUUID("platform", UUID.fromString(stop.get("platform").getAsString()));
				s.putBoolean("pass", stop.get("pass").getAsBoolean());
				s.putInt("dwell", stop.get("dwell").getAsInt());
				s.putInt("run", stop.get("run").getAsInt());
				stops.add(s);
			}
			t.put("stops", stops);
			t.put("departures", new ListTag());
			if (service.has("state")) {
				t.putIntArray("state", state(service).toArray());
			}
			tag.put("service", t);
		}
		ListTag vias = new ListTag();
		if (edit.has("vias")) {
			for (JsonElement element : edit.getAsJsonArray("vias")) {
				JsonObject via = element.getAsJsonObject();
				CompoundTag v = new CompoundTag();
				v.putUUID("id", UUID.fromString(via.get("id").getAsString()));
				v.putUUID("segment", UUID.fromString(via.get("segment").getAsString()));
				v.putDouble("s", via.get("s").getAsDouble());
				vias.add(v);
			}
		}
		tag.put("vias", vias);
		return tag;
	}
}
