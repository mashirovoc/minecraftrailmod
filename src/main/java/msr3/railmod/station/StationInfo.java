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
	public static CompoundTag sign(ServerLevel level, UUID link, net.minecraft.core.Direction facing) {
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
			if (onTheLeft(data, station, tag.getString("next"), tag.getString("prev"), facing)) {
				swap(tag, "prev", "next");
				swap(tag, "prevNumber", "nextNumber");
			}
			break;
		}
		return tag;
	}

	/** Where a station lies, by the platform of it nearest to 'from'; null if it has none. */
	private static Vec place(NetworkData data, String station, Vec from) {
		var network = data.network();
		return network.markers().stream()
				.filter(m -> m instanceof StationMarker s && s.station().equals(station) && network.curve(s.segment()) != null)
				.map(m -> network.curve(m.segment()).position(m.s()))
				.min(Comparator.comparingDouble(p -> p.distance(from))).orElse(null);
	}

	/**
	 * Whether, to someone reading a sign that faces 'facing', the next station lies to the left (a sign shows it at
	 * the right unless told otherwise).
	 */
	private static boolean onTheLeft(NetworkData data, StationMarker here, String next, String prev,
			net.minecraft.core.Direction facing) {
		var curve = data.network().curve(here.segment());
		if (curve == null) {
			return false;
		}
		Vec at = curve.position(here.s());
		Vec ahead = next.isEmpty() ? null : place(data, next, at);
		Vec behind = prev.isEmpty() ? null : place(data, prev, at);
		if (ahead == null && behind == null) {
			return false;
		}
		Vec way = (ahead == null ? at : ahead).sub(behind == null ? at : behind);
		// the reader looks against the way the sign faces: their right is (facing.z, -facing.x)
		return way.x() * facing.getStepZ() - way.z() * facing.getStepX() < 0;
	}

	private static void swap(CompoundTag tag, String a, String b) {
		String first = tag.getString(a);
		tag.putString(a, tag.getString(b));
		tag.putString(b, first);
	}

	/**
	 * For route maps, line signs and direction signs: one of the lines through the station (picked by 'variant'),
	 * its stations, and where trains from this platform go.
	 */
	public static CompoundTag guide(ServerLevel level, UUID link, int variant) {
		CompoundTag tag = new CompoundTag();
		NetworkData data = NetworkData.get(level);
		if (link == null || !(data.network().marker(link) instanceof StationMarker platform)) {
			return tag;
		}
		tag.putString("station", platform.station());
		tag.putString("platform", platform.platform());
		tag.putInt("variant", variant);
		List<Line> through = data.lines().values().stream().filter(l -> l.stations().contains(platform.station()))
				.sorted(Comparator.comparing(Line::name)).toList();
		if (!through.isEmpty()) {
			Line line = through.get(variant % through.size());
			tag.putString("line", line.name());
			tag.putString("symbol", line.symbol());
			tag.putInt("color", line.color());
			tag.putInt("index", line.stations().indexOf(platform.station()));
			ListTag stations = new ListTag();
			for (String name : line.stations()) {
				stations.add(net.minecraft.nbt.StringTag.valueOf(name));
			}
			tag.put("stations", stations);
		}
		// where the trains leaving this platform end up
		var towards = new java.util.LinkedHashSet<String>();
		for (Service service : data.services().values()) {
			List<Stop> stops = service.stops().stream().filter(s -> !s.pass()).toList();
			for (int i = 0; i + 1 < stops.size() && !service.deadhead(); i++) {
				// a siding or depot is not a place to go to
				String last = destination(data, stops);
				if (samePlatform(data, stops.get(i).platform(), platform) && !last.isEmpty()
						&& !last.equals(platform.station())) {
					towards.add(last);
				}
			}
		}
		if (towards.isEmpty() && !through.isEmpty()) {
			// nothing starts from here in the timetable: name the line's two ends
			var ends = through.get(variant % through.size()).stations();
			for (String end : new String[] {ends.get(0), ends.get(ends.size() - 1)}) {
				if (!end.equals(platform.station())) {
					towards.add(end);
				}
			}
		}
		tag.putString("towards", String.join("・", towards.stream().limit(3).toList()));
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

	/** Seconds before the doors shut that a board asks people not to run for them. */
	private static final double RUSHING = 20;

	/** The next departures from one or more platforms: rows of platform, type, colour, destination and time. */
	public static CompoundTag board(ServerLevel level, List<UUID> links) {
		CompoundTag tag = new CompoundTag();
		NetworkData data = NetworkData.get(level);
		Map<String, StationMarker> platforms = new java.util.LinkedHashMap<>();
		for (UUID link : links) {
			if (data.network().marker(link) instanceof StationMarker s) {
				platforms.putIfAbsent(s.station() + "/" + s.platform(), s);
			}
		}
		if (platforms.isEmpty()) {
			return tag;
		}
		tag.putString("station", platforms.values().iterator().next().station());
		tag.putString("platform", String.join("・", platforms.values().stream().map(StationMarker::platform).toList()));
		tag.putBoolean("several", platforms.size() > 1);
		double now = TrainManager.clock().at(Instant.now()).seconds();

		record Row(int time, String platform, Service service, String destination, int cars, int delay) {
		}
		List<Row> rows = new ArrayList<>();
		for (StationMarker platform : platforms.values()) {
			for (Service service : data.services().values()) {
				if (service.deadhead()) {
					continue;
				}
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
				String destination = destination(data, stops);
				// (a trip that only runs into a siding from here is not one to board)
				if (destination.equals(platform.station())) {
					continue;
				}
				int offset = entries.get(at).depart();
				for (var departure : service.departures()) {
					int time = departure.time() + offset;
					var out = TrainManager.train(level, departure.formation());
					// a late train stays on the board until it has left, however long ago its time was
					boolean awaited = time < now - 20 && time > now - 3600 && out != null
							&& out.yetToLeave(id -> data.network().marker(id) instanceof StationMarker m
									&& samePlatform(data, id, platform), TrainManager.now() + (time - now));
					if ((time >= now - 20 || awaited) && time < now + 6 * 3600) {
						// where it runs coupled, it is shown with the train it is part of
						if (inside(data, service, departure, at)) {
							continue;
						}
						String to = destination;
						int extra = 0;
						for (Service other : data.services().values()) {
							for (var half : other.departures()) {
								if (!half.with().equals(departure.id()) || !rides(data, service, other, at)) {
									continue;
								}
								var second = data.formations().get(half.formation());
								extra += second == null ? 0 : second.cars();
								String end = destination(data, other.stops());
								if (!end.isEmpty() && !end.equals(destination) && !to.contains(end)) {
									to += "・" + end;
								}
							}
						}
						var formation = data.formations().get(departure.formation());
						int delay = out == null ? 0 : (int) Math.round(out.delay() / 60);
						if (awaited) {
							delay = Math.max(delay, (int) Math.max(1, Math.round((now - time) / 60)));
						}
						rows.add(new Row(time, platform.platform(), service, to,
								(formation == null ? 0 : formation.cars()) + extra, delay));
					}
				}
			}
		}
		rows.sort(Comparator.comparingInt(Row::time));
		ListTag list = new ListTag();
		for (Row row : rows.subList(0, Math.min(ROWS, rows.size()))) {
			CompoundTag t = new CompoundTag();
			t.putString("platform", row.platform());
			t.putString("type", row.service().type());
			t.putInt("color", row.service().typeColor());
			t.putString("dest", row.destination());
			int seconds = row.time() % 86400;
			t.putString("time", String.format(Locale.ROOT, "%d:%02d", seconds / 3600, seconds / 60 % 60));
			t.putInt("minutes", (int) Math.max(0, Math.ceil((row.time() - now) / 60)));
			t.putInt("cars", row.cars());
			t.putInt("delay", row.delay());
			list.add(t);
		}
		tag.put("rows", list);
		int coming = 0;
		boolean closing = false;
		double epoch = TrainManager.now();
		for (StationMarker platform : platforms.values()) {
			int here = coming(level, data, platform);
			coming = coming == 0 ? here : coming;
			for (Train train : TrainManager.trains(level)) {
				closing |= !train.shunting() && samePlatform(data, train.currentStop(), platform) && train.closesIn(epoch) <= RUSHING;
			}
		}
		tag.putInt("coming", coming);
		tag.putBoolean("closing", closing);
		return tag;
	}

	/** Whether a set paired with this route's train is with it as it leaves its stop 'at': before it parts, or after it joins. */
	private static boolean rides(NetworkData data, Service primary, Service set, int at) {
		var shared = msr3.railmod.sim.Coupling.shared(data.network(), primary.stops(), set.stops());
		if (shared == null) {
			var middle = msr3.railmod.sim.Coupling.middle(data.network(), primary.stops(), set.stops());
			return middle != null && at >= indexOf(data, primary.stops(), middle.joinStation(), middle.joinPlatform())
					&& at < indexOf(data, primary.stops(), middle.splitStation(), middle.splitPlatform());
		}
		long stops = primary.stops().stream().filter(s -> !s.pass()).count();
		return shared.split() ? at < shared.count() - 1 : at >= stops - shared.count();
	}

	/** The place of a platform among the stops made, or -1. */
	private static int indexOf(NetworkData data, List<Stop> all, String station, String platform) {
		List<Stop> stops = all.stream().filter(s -> !s.pass()).toList();
		for (int i = 0; i < stops.size(); i++) {
			if (data.network().marker(stops.get(i).platform()) instanceof StationMarker s && s.station().equals(station)
					&& s.platform().equals(platform)) {
				return i;
			}
		}
		return -1;
	}

	/** Where a route is said to go: the last station it stops at, sidings and depots left out; "" if there is none. */
	private static String destination(NetworkData data, List<Stop> stops) {
		for (int i = stops.size() - 1; i >= 0; i--) {
			if (!stops.get(i).pass() && data.network().marker(stops.get(i).platform()) instanceof StationMarker s && !s.stabling()) {
				return s.station();
			}
		}
		return "";
	}

	/** The place of the platform among the service's stops, or -1. */
	private static int at(NetworkData data, Service service, StationMarker platform) {
		List<Stop> stops = service.stops().stream().filter(s -> !s.pass()).toList();
		for (int i = stops.size() - 1; i >= 0; i--) {
			if (samePlatform(data, stops.get(i).platform(), platform)) {
				return i;
			}
		}
		return -1;
	}

	/** Whether at its stop 'at' this departure runs as a part of the one it is coupled with. */
	private static boolean inside(NetworkData data, Service service, msr3.railmod.schedule.Departure departure, int at) {
		if (at < 0) {
			return false;
		}
		for (Service other : data.services().values()) {
			if (other.departures().stream().anyMatch(d -> d.id().equals(departure.with()))) {
				var shared = msr3.railmod.sim.Coupling.shared(data.network(), other.stops(), service.stops());
				var middle = shared != null ? null : msr3.railmod.sim.Coupling.middle(data.network(), other.stops(), service.stops());
				if (middle != null) {
					return at >= indexOf(data, service.stops(), middle.joinStation(), middle.joinPlatform())
							&& at < indexOf(data, service.stops(), middle.splitStation(), middle.splitPlatform());
				}
				long stops = service.stops().stream().filter(s -> !s.pass()).count();
				return shared != null && (shared.split() ? at < shared.count() : at >= stops - shared.count());
			}
		}
		return false;
	}

	/** Seconds ahead a board starts saying that a train is coming. */
	private static final double COMING = 30;

	/** 1 when a train about to stop at the platform is close, 2 when one about to run through it is, else 0. */
	private static int coming(ServerLevel level, NetworkData data, StationMarker platform) {
		var network = data.network();
		double now = TrainManager.now();
		for (Train train : TrainManager.trains(level)) {
			// a set being moved is warned of only on its way in
			if (train.shunting() && !samePlatform(data, train.currentStop(), platform)
					|| train.phase() != Train.Phase.RUNNING || train.speed() < 0.5) {
				continue;
			}
			if (samePlatform(data, train.currentStop(), platform)) {
				if (train.distanceToStop() / train.speed() < COMING) {
					return 1;
				}
				continue;
			}
			if (train.leaving(network, platform)) {
				continue;
			}
			for (var marker : network.markers()) {
				if (marker instanceof StationMarker s && s.station().equals(platform.station())
						&& s.platform().equals(platform.platform())) {
					var probe = train.probe(network, s, now);
					if (probe.occupied() || probe.arrives() < COMING) {
						return 2;
					}
				}
			}
		}
		return 0;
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
