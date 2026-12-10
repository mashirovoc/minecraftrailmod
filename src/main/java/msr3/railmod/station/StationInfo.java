package msr3.railmod.station;

import msr3.railmod.schedule.Line;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.Stop;
import msr3.railmod.sim.ScheduleRunner;
import msr3.railmod.sim.TimetableCalculator;
import msr3.railmod.sim.Train;
import msr3.railmod.sim.TrainManager;
import msr3.railmod.track.Marker;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.Vec;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** What station signs, boards and platform doors show, worked out from the network on the server. */
public final class StationInfo {
	/** Rows on a departure board. */
	public static final int ROWS = 4;

	private record Cache(long revision, Map<UUID, List<TimetableCalculator.Entry>> entries) {
	}

	private static final Map<ResourceKey<Level>, Cache> CACHE = new HashMap<>();

	private StationInfo() {
	}

	/** The station or signal marker nearest to a block, within 'within' metres; null if none. */
	public static UUID nearest(ServerLevel level, BlockPos pos, boolean signal, double within) {
		var network = NetworkData.get(level).network();
		Vec at = new Vec(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
		Marker best = null;
		double bestDistance = within;
		for (Marker marker : network.markers()) {
			boolean fits = signal ? marker instanceof SignalMarker : marker instanceof StationMarker s && !s.stabling();
			if (!fits || network.curve(marker.segment()) == null) {
				continue;
			}
			double distance = network.curve(marker.segment()).position(marker.s()).distance(at);
			if (distance < bestDistance) {
				best = marker;
				bestDistance = distance;
			}
		}
		return best == null ? null : best.id();
	}

	/** Name board: station, line symbol and number, neighbours. Empty if the marker is gone. */
	public static CompoundTag sign(ServerLevel level, UUID link) {
		CompoundTag tag = new CompoundTag();
		NetworkData data = NetworkData.get(level);
		if (link == null || !(data.network().marker(link) instanceof StationMarker station)) {
			return tag;
		}
		tag.putString("name", station.station());
		tag.putString("platform", station.platform());
		for (Line line : data.lines().values()) {
			int index = line.stations().indexOf(station.station());
			if (index < 0) {
				continue;
			}
			tag.putString("symbol", line.symbol());
			tag.putString("number", String.format(Locale.ROOT, "%02d", index + 1));
			tag.putInt("color", line.color());
			if (index > 0) {
				tag.putString("prev", line.stations().get(index - 1));
				tag.putString("prevNumber", String.format(Locale.ROOT, "%02d", index));
			}
			if (index + 1 < line.stations().size()) {
				tag.putString("next", line.stations().get(index + 1));
				tag.putString("nextNumber", String.format(Locale.ROOT, "%02d", index + 2));
			}
			break;
		}
		return tag;
	}

	private static List<TimetableCalculator.Entry> entries(ServerLevel level, NetworkData data, Service service) {
		Cache cache = CACHE.get(level.dimension());
		if (cache == null || cache.revision() != data.revision()) {
			cache = new Cache(data.revision(), new HashMap<>());
			CACHE.put(level.dimension(), cache);
		}
		return cache.entries().computeIfAbsent(service.id(), id -> {
			double length = data.formations().values().stream().mapToDouble(f -> f.length()).min().orElse(80);
			return TimetableCalculator.calculate(data.network(), service.stops(), length, ScheduleRunner.calculation());
		});
	}

	/** The next departures from a platform: rows of type, colour, destination and time. */
	public static CompoundTag board(ServerLevel level, UUID link) {
		CompoundTag tag = new CompoundTag();
		NetworkData data = NetworkData.get(level);
		if (link == null || !(data.network().marker(link) instanceof StationMarker platform)) {
			return tag;
		}
		tag.putString("station", platform.station());
		tag.putString("platform", platform.platform());
		double now = TrainManager.clock().at(Instant.now()).seconds();

		record Row(int time, Service service, String destination) {
		}
		List<Row> rows = new ArrayList<>();
		for (Service service : data.services().values()) {
			List<Stop> stops = service.stops().stream().filter(s -> !s.pass()).toList();
			int at = -1;
			for (int i = 0; i < stops.size(); i++) {
				if (samePlatform(data, stops.get(i).platform(), platform)) {
					at = i;
				}
			}
			if (at < 0 || at == stops.size() - 1) {
				continue;
			}
			var entries = entries(level, data, service);
			if (entries == null || entries.size() != stops.size()) {
				continue;
			}
			String destination = data.network().marker(stops.get(stops.size() - 1).platform()) instanceof StationMarker last
					? last.station() : "";
			int offset = entries.get(at).depart();
			for (var departure : service.departures()) {
				int time = departure.time() + offset;
				if (time >= now - 20 && time < now + 6 * 3600) {
					rows.add(new Row(time, service, destination));
				}
			}
		}
		rows.sort(Comparator.comparingInt(Row::time));
		ListTag list = new ListTag();
		for (Row row : rows.subList(0, Math.min(ROWS, rows.size()))) {
			CompoundTag t = new CompoundTag();
			t.putString("type", row.service().type());
			t.putInt("color", row.service().typeColor());
			t.putString("dest", row.destination());
			int seconds = row.time() % 86400;
			t.putString("time", String.format(Locale.ROOT, "%d:%02d", seconds / 3600, seconds / 60 % 60));
			t.putInt("minutes", (int) Math.max(0, Math.ceil((row.time() - now) / 60)));
			list.add(t);
		}
		tag.put("rows", list);
		return tag;
	}

	/**
	 * Whether a stop is at this platform: the same station and platform number. A platform may have several stop
	 * markers (for trains of different lengths, or each way), and they are all one platform to its boards and doors.
	 */
	private static boolean samePlatform(NetworkData data, UUID stop, StationMarker platform) {
		return data.network().marker(stop) instanceof StationMarker s && s.station().equals(platform.station())
				&& s.platform().equals(platform.platform());
	}

	/** Whether a train stands at the platform with its doors open. */
	public static boolean doorsOpen(ServerLevel level, UUID link) {
		if (link == null) {
			return false;
		}
		NetworkData data = NetworkData.get(level);
		var network = data.network();
		if (!(network.marker(link) instanceof StationMarker platform)) {
			return false;
		}
		for (Train train : TrainManager.trains(level)) {
			if (train.phase() == Train.Phase.DOORS_OPEN && samePlatform(data, train.currentStop(), platform)
					&& (train.doorsOpen(network, true) || train.doorsOpen(network, false))) {
				return true;
			}
		}
		return false;
	}
}
