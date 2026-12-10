package msr3.railmod.road;

import msr3.railmod.permission.RailPermissions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Applies the bus operation screen's edits. Nothing a client sends is trusted. */
final class BusEditor {
	private BusEditor() {
	}

	static void handle(ServerPlayer player, CompoundTag edit) {
		if (!RailPermissions.can(player, RailPermissions.SCHEDULE_EDIT)) {
			player.displayClientMessage(Component.translatable("msr3railmod.tool.no_permission"), true);
			return;
		}
		RoadData data = RoadData.get(player.serverLevel());
		String op = edit.getString("op");
		String error = op.equals("bus_out") ? RoadTraffic.bringOut(player.serverLevel(), data, edit.getUUID("id"))
				: op.equals("bus_in") ? RoadTraffic.takeIn(player.serverLevel(), edit.getUUID("id")) : apply(data, edit);
		if (error != null) {
			player.displayClientMessage(Component.translatable("msr3railmod.bus.error." + error), true);
			return;
		}
		data.setDirty();
		RoadTraffic.sync(player.serverLevel());
	}

	/** Null when done, else what is wrong. */
	static String apply(RoadData data, CompoundTag edit) {
		UUID id = edit.hasUUID("id") ? edit.getUUID("id") : null;
		switch (edit.getString("op")) {
			case "bus_add" -> {
				UUID depot = edit.getUUID("depot");
				RoadMarker marker = data.markers().get(depot);
				if (marker == null || marker.kind() != RoadMarker.Kind.BUS_DEPOT || data.buses().size() >= 100) {
					return "no_depot";
				}
				int number = 1;
				while (taken(data, number + "号車")) {
					number++;
				}
				BusUnit bus = new BusUnit(UUID.randomUUID(), number + "号車", vehicle(edit.getString("vehicle")), depot);
				data.buses().put(bus.id(), bus);
			}
			case "bus_model" -> {
				BusUnit bus = data.buses().get(id);
				if (bus == null) {
					return "gone";
				}
				data.buses().put(id, new BusUnit(id, bus.name(), vehicle(edit.getString("vehicle")), bus.depot()));
			}
			case "bus_delete" -> {
				data.buses().remove(id);
				data.departures().values().removeIf(d -> d.bus().equals(id));
			}
			case "route_name", "route_interval", "route_up", "route_drop" -> {
				BusRoute route = data.routes().get(id);
				if (route == null) {
					return "gone";
				}
				String name = route.name();
				int interval = route.interval();
				List<UUID> stops = new ArrayList<>(route.stops());
				int at = edit.getInt("index");
				switch (edit.getString("op")) {
					case "route_name" -> {
						name = edit.getString("name").strip();
						if (name.isEmpty() || name.length() > 20) {
							return "name";
						}
					}
					case "route_interval" -> interval = Math.max(60, Math.min(7200, edit.getInt("interval")));
					case "route_up" -> {
						if (at <= 0 || at >= stops.size()) {
							return null;
						}
						java.util.Collections.swap(stops, at, at - 1);
					}
					default -> {
						if (stops.size() <= 2 || at < 0 || at >= stops.size()) {
							return "two_stops";
						}
						stops.remove(at);
					}
				}
				BusRoute next = new BusRoute(id, name, List.copyOf(stops), interval);
				if (!stops.equals(route.stops())) {
					// every departure using it must still be drivable
					for (BusDeparture d : data.departures().values()) {
						if (d.route().equals(id) && check(data, next, d.bus()) != null) {
							return "no_way";
						}
					}
				}
				data.routes().put(id, next);
			}
			case "route_delete" -> {
				data.routes().remove(id);
				data.departures().values().removeIf(d -> d.route().equals(id));
			}
			case "departure_add" -> {
				BusRoute route = data.routes().get(edit.getUUID("route"));
				UUID bus = edit.getUUID("bus");
				if (route == null || !data.buses().containsKey(bus)) {
					return "gone";
				}
				String problem = check(data, route, bus);
				if (problem != null) {
					return problem;
				}
				int from = edit.getInt("from");
				if (from < 0 || from >= 86400) {
					return "time";
				}
				// one departure, or one every interval of the route up to 'to'
				int to = edit.contains("to") ? edit.getInt("to") : from;
				for (int time : BusTimes.every(from, Math.floorMod(to, 86400), route.interval())) {
					boolean there = data.departures().values().stream().anyMatch(d -> d.time() == time && d.bus().equals(bus));
					if (!there && data.departures().size() < BusTimes.MAX) {
						BusDeparture departure = new BusDeparture(UUID.randomUUID(), time, route.id(), bus);
						data.departures().put(departure.id(), departure);
					}
				}
			}
			case "departure_delete" -> data.departures().remove(id);
			default -> {
				return "gone";
			}
		}
		return null;
	}

	/** A bus must be able to leave its depot, call at every stop and get back. */
	private static String check(RoadData data, BusRoute route, UUID bus) {
		BusUnit unit = data.buses().get(bus);
		if (unit == null) {
			return "gone";
		}
		return RoadSim.path(data.layout(), unit.depot(), route) == null ? "no_way" : null;
	}

	private static String vehicle(String id) {
		return RoadPacks.vehicles().containsKey(id) ? id : "";
	}

	private static boolean taken(RoadData data, String name) {
		return data.buses().values().stream().anyMatch(b -> b.name().equals(name));
	}
}
