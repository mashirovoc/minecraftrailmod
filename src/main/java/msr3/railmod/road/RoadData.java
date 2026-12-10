package msr3.railmod.road;

import msr3.railmod.RailMod;
import msr3.railmod.track.NetworkNbt;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The roads of one dimension, kept apart from the railway. A road is a one-way line: traffic runs the way it
 * was drawn (from a segment's a end to its b end).
 */
public final class RoadData extends SavedData {
	private static final SavedData.Factory<RoadData> FACTORY = new SavedData.Factory<>(RoadData::new, RoadData::load, null);

	private final TrackNetwork lines = new TrackNetwork();
	private final Map<UUID, RoadMarker> markers = new LinkedHashMap<>();
	private final Map<UUID, BusRoute> routes = new LinkedHashMap<>();
	private final Map<UUID, BusUnit> buses = new LinkedHashMap<>();
	private final Map<UUID, BusDeparture> departures = new LinkedHashMap<>();
	private long revision;
	private RoadLayout layout;

	public TrackNetwork lines() {
		return lines;
	}

	public Map<UUID, RoadMarker> markers() {
		return markers;
	}

	public Map<UUID, BusRoute> routes() {
		return routes;
	}

	public Map<UUID, BusUnit> buses() {
		return buses;
	}

	public Map<UUID, BusDeparture> departures() {
		return departures;
	}

	public long revision() {
		return revision;
	}

	/** Worked out again after every change. */
	public RoadLayout layout() {
		if (layout == null) {
			layout = new RoadLayout(lines, markers);
		}
		return layout;
	}

	@Override
	public void setDirty() {
		revision++;
		layout = null;
		super.setDirty();
	}

	public static RoadData get(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(FACTORY, RailMod.MOD_ID + "_roads");
	}

	private static RoadData load(CompoundTag tag, HolderLookup.Provider registries) {
		RoadData data = new RoadData();
		read(tag, data.lines, data.markers, data.routes);
		readBuses(tag, data.buses, data.departures);
		return data;
	}

	public static void read(CompoundTag tag, TrackNetwork lines, Map<UUID, RoadMarker> markers, Map<UUID, BusRoute> routes) {
		NetworkNbt.read(tag, lines, new LinkedHashMap<>());
		for (Tag entry : tag.getList("roadMarkers", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			RoadMarker marker = new RoadMarker(t.getUUID("id"), RoadMarker.Kind.valueOf(t.getString("kind")),
					new Vec(t.getDouble("x"), t.getDouble("y"), t.getDouble("z")),
					t.contains("value") ? t.getInt("value") : t.getInt("interval"), t.getString("name"));
			markers.put(marker.id(), marker);
		}
		for (Tag entry : tag.getList("busRoutes", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			List<UUID> stops = new ArrayList<>();
			for (Tag stop : t.getList("stops", Tag.TAG_COMPOUND)) {
				stops.add(((CompoundTag) stop).getUUID("id"));
			}
			BusRoute route = new BusRoute(t.getUUID("id"), t.getString("name"), List.copyOf(stops), t.getInt("interval"));
			routes.put(route.id(), route);
		}
	}

	public static void readBuses(CompoundTag tag, Map<UUID, BusUnit> buses, Map<UUID, BusDeparture> departures) {
		for (Tag entry : tag.getList("buses", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			BusUnit bus = new BusUnit(t.getUUID("id"), t.getString("name"), t.getString("vehicle"), t.getUUID("depot"));
			buses.put(bus.id(), bus);
		}
		for (Tag entry : tag.getList("busDepartures", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			BusDeparture departure = new BusDeparture(t.getUUID("id"), t.getInt("time"), t.getUUID("route"), t.getUUID("bus"));
			departures.put(departure.id(), departure);
		}
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		NetworkNbt.write(tag, lines, new LinkedHashMap<>());
		ListTag list = new ListTag();
		for (RoadMarker marker : markers.values()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", marker.id());
			t.putString("kind", marker.kind().name());
			t.putDouble("x", marker.position().x());
			t.putDouble("y", marker.position().y());
			t.putDouble("z", marker.position().z());
			t.putInt("value", marker.value());
			t.putString("name", marker.name());
			list.add(t);
		}
		tag.put("roadMarkers", list);
		ListTag routeList = new ListTag();
		for (BusRoute route : routes.values()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", route.id());
			t.putString("name", route.name());
			t.putInt("interval", route.interval());
			ListTag stops = new ListTag();
			for (UUID id : route.stops()) {
				CompoundTag stop = new CompoundTag();
				stop.putUUID("id", id);
				stops.add(stop);
			}
			t.put("stops", stops);
			routeList.add(t);
		}
		tag.put("busRoutes", routeList);
		ListTag busList = new ListTag();
		for (BusUnit bus : buses.values()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", bus.id());
			t.putString("name", bus.name());
			t.putString("vehicle", bus.vehicle());
			t.putUUID("depot", bus.depot());
			busList.add(t);
		}
		tag.put("buses", busList);
		ListTag departureList = new ListTag();
		for (BusDeparture departure : departures.values()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", departure.id());
			t.putInt("time", departure.time());
			t.putUUID("route", departure.route());
			t.putUUID("bus", departure.bus());
			departureList.add(t);
		}
		tag.put("busDepartures", departureList);
		return tag;
	}
}
