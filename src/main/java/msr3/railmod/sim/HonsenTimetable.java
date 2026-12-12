package msr3.railmod.sim;

import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.schedule.Departure;
import msr3.railmod.schedule.Line;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.Stop;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.vehicle.Formation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The trains of the main line demo (see HonsenLayout): four kinds, each the same every few minutes. The times at which
 * each kind sets out are searched for, so that no two want one platform at once, none runs up on the one ahead between
 * stations, and the locals wait long enough where they can be passed.
 */
public final class HonsenTimetable {
	/** One kind of train. Stops are mark names of HonsenLayout; a leading "~" runs through. */
	private record Kind(String key, String type, int color, String depot, String[] down, String[] up, List<List<String>> fleets) {
		int cars() {
			return fleets.get(0).size();
		}
	}

	private static final String[] NAMES = HonsenLayout.NAMES;

	/** Every station from one to another, stopping where asked (mark suffix by station), running through the rest. */
	private static String[] route(boolean down, int from, String first, int to, String last, Map<Integer, String> stops) {
		List<String> list = new ArrayList<>(List.of(first));
		for (int i = from + (down ? 1 : -1); i != to; i += down ? 1 : -1) {
			String stop = stops.get(i);
			list.add(stop != null ? NAMES[i] + stop : "~" + NAMES[i] + (down ? "/down" : "/up"));
		}
		list.add(last);
		return list.toArray(String[]::new);
	}

	/** The local's way down: at Heiwajima and Kamata on the loop if it waits there to be passed, else on the line. */
	private static String[] localDown(boolean atHeiwajima, boolean atKamata) {
		int shinagawa = HonsenLayout.SHINAGAWA;
		int kawasaki = HonsenLayout.KAWASAKI;
		Map<Integer, String> stops = new LinkedHashMap<>();
		for (int i = shinagawa + 1; i < kawasaki; i++) {
			boolean loop = i == 8 ? atHeiwajima : i == HonsenLayout.KAMATA && atKamata;
			stops.put(i, i == 8 || i == HonsenLayout.KAMATA ? loop ? "/1/mid" : "/2/mid" : "/1/mid");
		}
		return route(true, shinagawa, NAMES[shinagawa] + "/3", kawasaki, NAMES[kawasaki] + "/1/turn", stops);
	}

	private static String[] localUp(boolean atHeiwajima, boolean atKamata) {
		int shinagawa = HonsenLayout.SHINAGAWA;
		int kawasaki = HonsenLayout.KAWASAKI;
		Map<Integer, String> stops = new LinkedHashMap<>();
		for (int i = shinagawa + 1; i < kawasaki; i++) {
			boolean loop = i == 8 ? atHeiwajima : i == HonsenLayout.KAMATA && atKamata;
			stops.put(i, i == 8 || i == HonsenLayout.KAMATA ? loop ? "/4/mid" : "/3/mid" : "/2/mid");
		}
		return route(false, kawasaki, NAMES[kawasaki] + "/1/turn", shinagawa, NAMES[shinagawa] + "/3", stops);
	}

	private static List<Kind> kinds() {
		int shinagawa = HonsenLayout.SHINAGAWA;
		int kamata = HonsenLayout.KAMATA;
		int kawasaki = HonsenLayout.KAWASAKI;
		String haneda = HonsenLayout.AIRPORT + "/1";

		String[] expressDown = concat(new String[] {NAMES[0] + "/1"}, route(true, shinagawa, NAMES[shinagawa] + "/1", kamata,
				NAMES[kamata] + "/2", Map.of(4, "/1", 8, "/2")), new String[] {haneda});
		String[] expressUp = concat(new String[] {haneda}, route(false, kamata, NAMES[kamata] + "/3", shinagawa,
				NAMES[shinagawa] + "/2", Map.of(4, "/2", 8, "/3")), new String[] {NAMES[0] + "/1"});

		String[] rapidDown = route(true, shinagawa, NAMES[shinagawa] + "/2/turn", kawasaki, NAMES[kawasaki] + "/2/turn",
				Map.of(kamata, "/2"));
		String[] rapidUp = route(false, kawasaki, NAMES[kawasaki] + "/2/turn", shinagawa, NAMES[shinagawa] + "/2/turn",
				Map.of(kamata, "/3"));

		String[] limitedDown = concat(new String[] {NAMES[0] + "/2"}, route(true, shinagawa, NAMES[shinagawa] + "/1", kawasaki,
				NAMES[kawasaki] + "/3/turn", Map.of(kamata, "/2")));
		String[] limitedUp = concat(route(false, kawasaki, NAMES[kawasaki] + "/3/turn", shinagawa, NAMES[shinagawa] + "/2",
				Map.of(kamata, "/3")), new String[] {NAMES[0] + "/2"});

		return List.of(
				new Kind("普通", "普通", 0x3A3F45, "depot/bay",
						localDown(false, false), localUp(false, false),
						List.of(ShinmachiLayout.KEIKYU_600, ShinmachiLayout.numbered("skeisei_N81", 1, 2, 3, 6, 7, 8),
								ShinmachiLayout.KEIKYU_1500, ShinmachiLayout.numbered("skeisei_8002", 1, 2, 3, 4, 5, 6))),
				new Kind("急行", "急行", 0x1E78C8, "depot", expressDown, expressUp,
						List.of(eight("keisei3151-"), eight("keisei3026-"), eight("keisei3052-"), eight("hokuso7503-"),
								eight("hokuso9201-"))),
				new Kind("快特", "快特", 0x008C3A, "depot/siding", rapidDown, rapidUp,
						List.of(eight("keisei3151-"), ShinmachiLayout.keikyu2100())),
				// until the four cars are coupled and divided on the way, the limited express is eight cars throughout
				new Kind("特急", "特急", 0xD7000F, "depot2", limitedDown, limitedUp,
						List.of(ShinmachiLayout.keikyu2100(), ShinmachiLayout.keikyu1000(8))));
	}

	private static List<String> eight(String prefix) {
		return ShinmachiLayout.numbered(prefix, 1, 2, 3, 4, 5, 6, 7, 8);
	}

	private static String[] concat(String[]... parts) {
		return Arrays.stream(parts).flatMap(Arrays::stream).toArray(String[]::new);
	}

	/** Whether every car of the demo's trains is in the packs. */
	static boolean models() {
		return kinds().stream().flatMap(k -> k.fleets().stream()).flatMap(List::stream)
				.allMatch(m -> RtmPacks.vehicles().containsKey(m));
	}

	private static List<Formation.Car> cars(Kind kind, int n, boolean models) {
		if (!models) {
			return Formation.arrange(kind.cars(), "", "");
		}
		List<String> names = kind.fleets().get(n % kind.fleets().size());
		List<Formation.Car> cars = new ArrayList<>();
		for (int i = 0; i < names.size(); i++) {
			cars.add(new Formation.Car(names.get(i), i > 0 && i == names.size() - 1));
		}
		return cars;
	}

	private static List<Stop> stops(String[] names, Map<String, UUID> marks) {
		List<Stop> list = new ArrayList<>();
		for (String name : names) {
			boolean pass = name.startsWith("~");
			UUID mark = marks.get(pass ? name.substring(1) : name);
			if (mark == null) {
				throw new IllegalStateException("no mark " + name);
			}
			list.add(new Stop(mark, pass, pass ? 0 : -1, -1));
		}
		return list;
	}

	// --- the search for times ---

	/** Seconds one train keeps behind another on the same track. */
	private static final int HEADWAY = 40;
	/** How finely times are searched, and the waits a local may make to be passed. */
	private static final int STEP = 10;
	/** How many places are tried for each train, how far apart, and how many in all before giving up a cycle. */
	private static final int TRIES = 24;
	private static final int APART = 30;
	private static final int BUDGET = 4000;
	private static final int[] WAITS = {0, 75, 120, 165, 225};
	/** The least stay at an end of the line. */
	private static final int TURN = 40;

	/** A stretch of time, in the repeating cycle, during which a track at a station is wanted. */
	private record Held(String track, int from, int length) {
	}

	/** A run from one station to the next: when it leaves in the cycle and how long it takes. */
	private record Run(String section, int leaves, int takes) {
	}

	/** A run of a route: at each of its places when it comes and goes, seconds from setting out. */
	private record Trip(int[] arrive, int[] depart, List<String> stations, List<String> tracks, List<Boolean> passes) {
		int duration() {
			return arrive[arrive.length - 1];
		}
	}

	private static Trip trip(TrackNetwork network, List<Stop> stops, double length, TimetableCalculator.Settings settings,
			int waitAtSamezu, int waitAt8, int waitAtKamata) {
		List<Stop> with = new ArrayList<>(stops);
		for (int i = 1; i + 1 < with.size(); i++) {
			Stop stop = with.get(i);
			StationMarkerName at = name(network, stop.platform());
			// at Samezu the locals have tracks of their own already: only the time they stand differs
			if (!stop.pass() && at.station().equals(NAMES[HonsenLayout.SAMEZU]) && waitAtSamezu > 0) {
				with.set(i, new Stop(stop.platform(), false, waitAtSamezu, -1));
			}
			if (!stop.pass() && at.station().equals(NAMES[8]) && waitAt8 > 0) {
				with.set(i, new Stop(stop.platform(), false, waitAt8, -1));
			}
			if (!stop.pass() && at.station().equals(NAMES[HonsenLayout.KAMATA]) && waitAtKamata > 0) {
				with.set(i, new Stop(stop.platform(), false, waitAtKamata, -1));
			}
		}
		var entries = TimetableCalculator.calculate(network, with, length, settings);
		if (entries == null || entries.size() != with.stream().filter(stop -> !stop.pass()).count()) {
			throw new IllegalStateException("a route of the demo cannot be run from " + name(network, with.get(0).platform()));
		}
		int n = with.size();
		int[] arrive = new int[n];
		int[] depart = new int[n];
		double[] x = new double[n];
		List<String> stations = new ArrayList<>();
		List<String> tracks = new ArrayList<>();
		List<Boolean> passes = new ArrayList<>();
		int next = 0;
		for (int i = 0; i < n; i++) {
			Stop stop = with.get(i);
			StationMarkerName at = name(network, stop.platform());
			stations.add(at.station());
			tracks.add(at.station() + "@" + at.z());
			passes.add(stop.pass());
			var marker = network.marker(stop.platform());
			x[i] = network.curve(marker.segment()).position(marker.s()).x();
			if (!stop.pass()) {
				arrive[i] = entries.get(next).arrive();
				depart[i] = entries.get(next).depart();
				next++;
			}
		}
		// the places run through: between the stops either side of them, by how far along they are
		for (int i = 1, from = 0; i < n; i++) {
			if (with.get(i).pass()) {
				continue;
			}
			for (int k = from + 1; k < i; k++) {
				double along = (x[k] - x[from]) / (x[i] - x[from]);
				arrive[k] = depart[k] = (int) Math.round(depart[from] + along * (arrive[i] - depart[from]));
			}
			from = i;
		}
		return new Trip(arrive, depart, stations, tracks, passes);
	}

	private record StationMarkerName(String station, long z) {
	}

	/** The station a mark belongs to and which of its tracks it is on (by where that lies across the line). */
	private static StationMarkerName name(TrackNetwork network, UUID mark) {
		var marker = network.marker(mark);
		var at = network.curve(marker.segment()).position(marker.s());
		if (marker instanceof StationMarker s) {
			return new StationMarkerName(s.station(), Math.round(at.z()));
		}
		int nearest = (int) Math.round((at.x() - first(network)) / HonsenLayout.SPACING);
		for (int i = Math.max(0, nearest - 2); i < Math.min(NAMES.length, nearest + 2); i++) {
			if (Math.abs(at.x() - first(network) - HonsenLayout.centre(i)) < 5) {
				return new StationMarkerName(NAMES[i], Math.round(at.z()));
			}
		}
		throw new IllegalStateException("a mark away from any station at " + at.x());
	}

	/** Where the line begins: the middle of Sengakuji. */
	private static double first(TrackNetwork network) {
		return network.markers().stream()
				.filter(m -> m instanceof StationMarker s && s.station().equals(NAMES[0]) && s.platform().equals("1"))
				.map(m -> network.curve(m.segment()).position(m.s()).x()).findFirst().orElseThrow();
	}

	/** One train of the cycle placed: its two ways, when each sets out, and the stays at the ends. */
	private record Placed(int kind, Trip down, Trip up, String[] downRoute, String[] upRoute, int downAt, int upAt, int stayFar,
			int stayHome) {
		int round() {
			return down.duration() + stayFar + up.duration() + stayHome;
		}
	}

	/** A way of running one direction: its route and the times it gives. */
	private record Way(String[] route, Trip trip) {
	}

	private static void occupy(Trip trip, int at, int every, List<Held> held, List<Run> runs) {
		int n = trip.arrive().length;
		for (int i = 0; i < n; i++) {
			// the ends are held for the whole stay, added by the caller
			if (i > 0 && i + 1 < n) {
				int from = at + trip.arrive()[i] - (trip.passes().get(i) ? 6 : 12);
				int length = trip.passes().get(i) ? 12 : trip.depart()[i] - trip.arrive()[i] + 22;
				held.add(new Held(trip.tracks().get(i), Math.floorMod(from, every), length));
			}
			if (i + 1 < n) {
				runs.add(new Run(trip.stations().get(i) + ">" + trip.stations().get(i + 1),
						Math.floorMod(at + trip.depart()[i], every), trip.arrive()[i + 1] - trip.depart()[i]));
			}
		}
	}

	private static boolean free(List<Held> mine, List<Run> its, List<Held> held, List<Run> runs, int every) {
		for (Held a : mine) {
			for (Held b : held) {
				if (a.track().equals(b.track())) {
					int apart = Math.floorMod(b.from() - a.from(), every);
					if (apart < a.length() || every - apart < b.length()) {
						return false;
					}
				}
			}
		}
		for (Run a : its) {
			for (Run b : runs) {
				if (a.section().equals(b.section())) {
					int leaving = Math.floorMod(b.leaves() - a.leaves(), every);
					int arriving = leaving + b.takes() - a.takes();
					if (leaving < HEADWAY || leaving > every - HEADWAY || arriving < HEADWAY || arriving > every - HEADWAY) {
						return false;
					}
				}
			}
		}
		return true;
	}

	/** A way of fitting one more train: where it goes and what it then takes up. */
	private record Fit(Placed placed, List<Held> held, List<Run> runs) {
	}

	/** A way back that is free of the other trains. */
	private record Open(int at, Way way, List<Held> held, List<Run> runs) {
	}

	/** Some of the ways one more train of this kind fits among those placed, well apart from one another in time. */
	private static List<Fit> fits(int kind, List<Way> downs, List<Way> ups, int every, List<Held> held, List<Run> runs,
			boolean first) {
		List<Fit> found = new ArrayList<>();
		List<Open> open = null;
		times:
		for (int downAt = 0; downAt < (first ? 1 : every) && found.size() < TRIES; downAt += STEP) {
			for (Way down : downs) {
				List<Held> mine = new ArrayList<>();
				List<Run> its = new ArrayList<>();
				occupy(down.trip(), downAt, every, mine, its);
				if (!free(mine, its, held, runs, every)) {
					continue;
				}
				if (open == null) {
					open = new ArrayList<>();
					for (int upAt = 0; upAt < every; upAt += STEP) {
						for (Way up : ups) {
							List<Held> back = new ArrayList<>();
							List<Run> legs = new ArrayList<>();
							occupy(up.trip(), upAt, every, back, legs);
							if (free(back, legs, held, runs, every)) {
								open.add(new Open(upAt, up, back, legs));
							}
						}
					}
				}
				for (Open candidate : open) {
						int upAt = candidate.at();
						Way up = candidate.way();
						int stayFar = Math.floorMod(upAt - downAt - down.trip().duration(), every);
						int stayHome = Math.floorMod(downAt - upAt - up.trip().duration(), every);
						if (stayFar < TURN || stayHome < TURN || stayFar > every - 45 || stayHome > every - 45) {
							continue;
						}
						List<Held> back = new ArrayList<>(candidate.held());
						List<Run> its2 = candidate.runs();
						int last = down.trip().tracks().size() - 1;
						back.add(new Held(down.trip().tracks().get(last),
								Math.floorMod(downAt + down.trip().duration() - 12, every), stayFar + 22));
						back.add(new Held(down.trip().tracks().get(0), Math.floorMod(downAt - stayHome - 12, every), stayHome + 22));
						if (!free(back, its2, held, runs, every)) {
							continue;
						}
						List<Held> all = new ArrayList<>(mine);
						all.addAll(back);
						List<Run> legs = new ArrayList<>(its);
						legs.addAll(its2);
						found.add(new Fit(new Placed(kind, down.trip(), up.trip(), down.route(), up.route(), downAt, upAt,
								stayFar, stayHome), all, legs));
						// the next is looked for some way further on
						downAt += first ? STEP : APART - STEP;
						continue times;
				}
			}
		}
		return found;
	}

	/** Places the trains of the cycle one after another, going back to try elsewhere when one will not go in. */
	private static boolean search(int[] cycle, int at, List<List<Way>> downs, List<List<Way>> ups, List<Held> held,
			List<Run> runs, List<Placed> placed, int[] budget) {
		if (at == cycle.length) {
			return true;
		}
		for (Fit fit : fits(cycle[at], downs.get(cycle[at]), ups.get(cycle[at]), cycle[0], held, runs, at == 1)) {
			if (--budget[0] < 0) {
				return false;
			}
			int heldBefore = held.size();
			int runsBefore = runs.size();
			held.addAll(fit.held());
			runs.addAll(fit.runs());
			placed.add(fit.placed());
			if (search(cycle, at + 1, downs, ups, held, runs, placed, budget)) {
				return true;
			}
			placed.remove(placed.size() - 1);
			held.subList(heldBefore, held.size()).clear();
			runs.subList(runsBefore, runs.size()).clear();
		}
		return false;
	}

	private record Plan(int every, List<Placed> placed) {
	}

	/** The ways each kind can be run: the locals with each choice of where to wait and how long. */
	private static List<Way> ways(TrackNetwork network, Map<String, UUID> marks, TimetableCalculator.Settings settings,
			int kind, boolean down) {
		Kind k = kinds().get(kind);
		List<Way> ways = new ArrayList<>();
		if (kind != 0) {
			String[] route = down ? k.down() : k.up();
			ways.add(new Way(route, trip(network, stops(route, marks), k.cars() * 18.0, settings, 0, 0, 0)));
			return ways;
		}
		for (int samezu : WAITS) {
			for (int heiwajima : WAITS) {
				for (int kamata : WAITS) {
					String[] route = down ? localDown(heiwajima > 0, kamata > 0) : localUp(heiwajima > 0, kamata > 0);
					ways.add(new Way(route, trip(network, stops(route, marks), 108, settings, samezu, heiwajima, kamata)));
				}
			}
		}
		// the shortest waits are tried first
		ways.sort(java.util.Comparator.comparingInt(w -> w.trip().duration()));
		return ways;
	}

	/**
	 * What to run: the trains of one cycle (0 local, 1 express, 2 rapid, 3 limited express) and how long the cycle is,
	 * densest first. The first that can be fitted together is run.
	 */
	private static final int[][] CYCLES = {
			{600, 2, 3, 1, 0, 0, 0},
			{600, 2, 3, 1, 0, 0},
			{600, 2, 3, 1, 0},
			{720, 2, 3, 1, 0, 0},
			{720, 2, 3, 1, 0},
			{900, 2, 3, 1, 0, 0, 0},
			{900, 2, 3, 1, 0, 0},
			{900, 2, 3, 1, 0},
	};

	private static Plan plan(TrackNetwork network, Map<String, UUID> marks, TimetableCalculator.Settings settings) {
		List<List<Way>> downs = new ArrayList<>();
		List<List<Way>> ups = new ArrayList<>();
		for (int kind = 0; kind < kinds().size(); kind++) {
			downs.add(ways(network, marks, settings, kind, true));
			ups.add(ways(network, marks, settings, kind, false));
		}
		for (int[] cycle : CYCLES) {
			int every = cycle[0];
			List<Held> held = new ArrayList<>();
			List<Run> runs = new ArrayList<>();
			List<Placed> placed = new ArrayList<>();
			if (search(cycle, 1, downs, ups, held, runs, placed, new int[] {BUDGET})) {
				return new Plan(every, placed);
			}
		}
		throw new IllegalStateException("no timetable fits the main line demo");
	}

	/**
	 * Registers the lines, routes and trains if they are not there yet, and writes the departures from 'first' to 'end'
	 * (service-day seconds). Returns the interval found between trains of a kind, seconds.
	 */
	public static int write(TrackNetwork network, Map<String, UUID> marks, Map<UUID, Formation> formations,
			Map<UUID, Line> lines, Map<UUID, Service> services, boolean models, int first, int end,
			TimetableCalculator.Settings settings) {
		Plan plan = plan(network, marks, settings);
		UUID line = lines.values().stream().filter(l -> l.name().equals("京急本線")).map(Line::id).findFirst().orElse(null);
		if (line == null) {
			Line main = new Line(UUID.randomUUID(), 1, "京急本線", "KK", 0xD7000F, List.of(NAMES));
			lines.put(main.id(), main);
			line = main.id();
		}
		if (lines.values().stream().noneMatch(l -> l.name().equals("京急空港線"))) {
			Line airport = new Line(UUID.randomUUID(), 1, "京急空港線", "KK", 0x1E78C8,
					List.of(NAMES[HonsenLayout.KAMATA], HonsenLayout.AIRPORT));
			lines.put(airport.id(), airport);
		}
		List<Kind> kinds = kinds();
		int every = plan.every();
		// the routes of an earlier writing that are not run any more are emptied
		services.replaceAll((id, service) -> service.withDepartures(List.of()));
		int[] made = new int[kinds.size()];
		Map<Integer, Integer> nth = new java.util.HashMap<>();
		for (Placed placed : plan.placed()) {
			Kind kind = kinds.get(placed.kind());
			UUID depot = marks.get(kind.depot());
			int count = Math.max(1, placed.round() / every);
			List<Formation> fleet = new ArrayList<>();
			for (int n = 0; n < count; n++) {
				String called = kind.key() + (made[placed.kind()] + 1);
				Formation old = formations.values().stream().filter(x -> x.name().equals(called)).findFirst().orElse(null);
				Formation formation = new Formation(old == null ? UUID.randomUUID() : old.id(), called,
						cars(kind, made[placed.kind()]++, models), depot, 0).withLimit(ShinmachiLayout.TOP_SPEED);
				formations.put(formation.id(), formation);
				fleet.add(formation);
			}
			List<Departure> downs = new ArrayList<>();
			List<Departure> ups = new ArrayList<>();
			for (int n = 0; first + placed.downAt() + n * every < end; n++) {
				int time = first + placed.downAt() + n * every;
				UUID train = fleet.get(n % count).id();
				downs.add(new Departure(UUID.randomUUID(), time, train));
				ups.add(new Departure(UUID.randomUUID(), time + placed.down().duration() + placed.stayFar(), train));
			}
			// trains of a kind that run the same way at the same pace share a route; one that waits otherwise has its own
			int which = nth.merge(placed.kind(), 1, Integer::sum);
			String suffix = which == 1 ? "" : " " + which;
			put(services, line, kind, " 下り" + suffix, stops(placed.downRoute(), marks), placed.down(), downs);
			put(services, line, kind, " 上り" + suffix, stops(placed.upRoute(), marks), placed.up(), ups);
		}
		return every;
	}

	private static void put(Map<UUID, Service> services, UUID line, Kind kind, String way, List<Stop> stops, Trip trip,
			List<Departure> departures) {
		String called = kind.key() + way;
		// the waits the search gave the locals
		List<Stop> timed = new ArrayList<>(stops);
		for (int i = 1; i + 1 < timed.size(); i++) {
			if (!timed.get(i).pass()) {
				int stay = trip.depart()[i] - trip.arrive()[i];
				timed.set(i, new Stop(timed.get(i).platform(), false, stay, -1));
			}
		}
		Service old = services.values().stream().filter(s -> s.name().equals(called)).findFirst().orElse(null);
		Service service = new Service(old == null ? UUID.randomUUID() : old.id(), old == null ? 1 : old.version() + 1, called,
				kind.type(), kind.color(), timed, departures, line, msr3.railmod.schedule.CarState.UNSET);
		services.put(service.id(), service);
	}
}
