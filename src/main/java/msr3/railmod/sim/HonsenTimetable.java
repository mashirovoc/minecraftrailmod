package msr3.railmod.sim;

import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.schedule.Departure;
import msr3.railmod.schedule.Line;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.Stop;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.vehicle.Formation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The trains of the main line demo (see HonsenLayout): four kinds, the same every cycle of a few minutes. The times
 * in the cycle were chosen by running candidates through and keeping the one whose trains came out least late.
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
		return route(true, shinagawa, NAMES[shinagawa] + "/1/mid", kawasaki, NAMES[kawasaki] + "/1/mid", stops);
	}

	private static String[] localUp(boolean atHeiwajima, boolean atKamata) {
		int shinagawa = HonsenLayout.SHINAGAWA;
		int kawasaki = HonsenLayout.KAWASAKI;
		Map<Integer, String> stops = new LinkedHashMap<>();
		for (int i = shinagawa + 1; i < kawasaki; i++) {
			boolean loop = i == 8 ? atHeiwajima : i == HonsenLayout.KAMATA && atKamata;
			stops.put(i, i == 8 || i == HonsenLayout.KAMATA ? loop ? "/4/mid" : "/3/mid" : "/2/mid");
		}
		return route(false, kawasaki, NAMES[kawasaki] + "/4/mid", shinagawa, NAMES[shinagawa] + "/2/mid", stops);
	}

	private static List<Kind> kinds() {
		int shinagawa = HonsenLayout.SHINAGAWA;
		int kamata = HonsenLayout.KAMATA;
		int kawasaki = HonsenLayout.KAWASAKI;
		String haneda = HonsenLayout.AIRPORT + "/1";

		String[] expressDown = concat(new String[] {NAMES[0] + "/1"}, route(true, shinagawa, NAMES[shinagawa] + "/1", kamata,
				NAMES[kamata] + "/1", Map.of(4, "/1", 6, "/1", 8, "/2")), new String[] {haneda});
		String[] expressUp = concat(new String[] {haneda}, route(false, kamata, NAMES[kamata] + "/4", shinagawa,
				NAMES[shinagawa] + "/2", Map.of(4, "/2", 6, "/2", 8, "/3")), new String[] {NAMES[0] + "/1"});

		String[] rapidDown = route(true, shinagawa, NAMES[shinagawa] + "/1", kawasaki, NAMES[kawasaki] + "/2",
				Map.of(kamata, "/2"));
		String[] rapidUp = route(false, kawasaki, NAMES[kawasaki] + "/3", shinagawa, NAMES[shinagawa] + "/2",
				Map.of(kamata, "/3"));

		String[] limitedDown = concat(new String[] {NAMES[0] + "/2"}, route(true, shinagawa, NAMES[shinagawa] + "/1", kawasaki,
				NAMES[kawasaki] + "/2", Map.of(4, "/1", 8, "/2", kamata, "/2")));
		String[] limitedUp = concat(route(false, kawasaki, NAMES[kawasaki] + "/3", shinagawa, NAMES[shinagawa] + "/2",
				Map.of(4, "/2", 8, "/3", kamata, "/3")), new String[] {NAMES[0] + "/2"});

		return List.of(
				new Kind("普通", "普通", 0x3A3F45, "depot/siding",
						localDown(false, false), localUp(false, false),
						locals()),
				new Kind("急行", "急行", 0x1E78C8, "depot", expressDown, expressUp,
						List.of(eight("keisei3151-"), eight("keisei3026-"), eight("hokuso7503-"), eight("hokuso9201-"))),
				new Kind("快特", "快特", 0x008C3A, "depot/siding", rapidDown, rapidUp,
						List.of(ShinmachiLayout.keikyu2100(), ShinmachiLayout.keikyu1000(8))),
				// until the four cars are coupled and divided on the way, the limited express is eight cars throughout
				new Kind("特急", "特急", 0xD7000F, "depot2", limitedDown, limitedUp,
						List.of(ShinmachiLayout.keikyu2100(), ShinmachiLayout.keikyu1000(8))));
	}

	/** Keikyu locals, 600, 1500 and 1000 in turn, but for one Keisei N800 and one 80000 of the Matsudo line. */
	private static List<List<String>> locals() {
		List<List<String>> fleets = new ArrayList<>();
		for (int i = 0; i < 24; i++) {
			fleets.add(i == 1 ? ShinmachiLayout.numbered("skeisei_N81", 1, 2, 3, 6, 7, 8)
					: i == 3 ? ShinmachiLayout.numbered("skeisei_8002", 1, 2, 3, 4, 5, 6)
					: i % 3 == 0 ? ShinmachiLayout.KEIKYU_600 : i % 3 == 1 ? ShinmachiLayout.KEIKYU_1500 : ShinmachiLayout.keikyu1000(6));
		}
		return fleets;
	}

	private static List<String> eight(String prefix) {
		return ShinmachiLayout.numbered(prefix, 1, 2, 3, 4, 5, 6, 7, 8);
	}

	private static String[] concat(String[]... parts) {
		return Arrays.stream(parts).flatMap(Arrays::stream).toArray(String[]::new);
	}

	/** Whether every car of the demo's trains is in the packs. */
	static boolean models() {
		return java.util.stream.Stream.concat(kinds().stream().flatMap(k -> k.fleets().stream()), SET_CARS.stream())
				.flatMap(List::stream)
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

	// --- the times ---

	/**
	 * One train of the cycle: its kind, when in the cycle it sets out each way, how long it stands at Samezu, Heiwajima
	 * and Kamata on the way down and on the way up (the local only; 0 runs on without waiting), and which siding it
	 * turns in at Shinagawa and at Kawasaki. Besides, this one train may be held longer at any stop it makes: 'holds' is
	 * {way (0 down, 1 up; 2 and 3 for more time allowed for the run to the station, down and up), station (its place in
	 * HonsenLayout.NAMES, or one past them for the airport), seconds} in turn. The express may be passed like the local,
	 * on the loops at Heiwajima and Kamata, where its wait is set.
	 */
	record Slot(int kind, int down, int up, int[] waits, int homeSiding, int farSiding, int[] holds) {
	}

	/** The length of the cycle and the trains in it. */
	record Plan(int every, List<Slot> slots) {
		/** As numbers: {length of the cycle}, then {kind, down, up, six waits, siding at home, siding far off, holds...}. */
		static Plan of(int[][] rows) {
			List<Slot> slots = new ArrayList<>();
			for (int i = 1; i < rows.length; i++) {
				int[] r = rows[i];
				slots.add(new Slot(r[0], r[1], r[2], Arrays.copyOfRange(r, 3, 9), r[9], r[10], Arrays.copyOfRange(r, 11, r.length)));
			}
			return new Plan(rows[0][0], slots);
		}

		@Override
		public String toString() {
			StringBuilder text = new StringBuilder("{\n\t\t\t{" + every + "},\n");
			for (Slot s : slots) {
				text.append("\t\t\t{").append(s.kind()).append(", ").append(s.down()).append(", ").append(s.up());
				for (int wait : s.waits()) {
					text.append(", ").append(wait);
				}
				text.append(", ").append(s.homeSiding()).append(", ").append(s.farSiding());
				for (int held : s.holds()) {
					text.append(", ").append(held);
				}
				text.append("},\n");
			}
			return text.append("\t}").toString();
		}
	}

	/**
	 * The times run: chosen beforehand by running many candidates through (HonsenTuneTest) and keeping the one whose
	 * trains came out the least late.
	 */
	static final int[][] TIMES = {
			{720},
			{0, 195, 655, 135, 105, 105, 45, 105, 75, 3, 2, 1, 9, 35, 1, 5, 20, 1, 4, 20, 0, 6, 75, 1, 3, 35, 1, 11, 10, 1, 6, 20, 1, 7, 75, 1, 5, 150, 0, 12, 20},
			{0, 700, 375, 45, 105, 75, 135, 135, 0, 3, 2, 1, 7, 35, 0, 5, 75, 0, 4, 10, 1, 9, 50, 1, 3, 200, 0, 13, 20, 0, 10, 35, 0, 8, 50},
			{1, 700, 405, 0, 0, 0, 0, 0, 0, 3, 1, 0, 8, 75, 0, 4, 75, 1, 8, 75, 1, 1, 20, 0, 11, 75, 1, 6, 20, 1, 11, 35},
			{2, 480, 75, 0, 0, 0, 0, 0, 0, 1, 1, 1, 11, 50, 0, 11, 150, 3, 1, 35},
			{3, 500, 325, 0, 0, 0, 0, 0, 0, 1, 1, 0, 4, 50, 1, 4, 35, 1, 1, 10, 0, 11, 200, 0, 1, 10},
	};

	/** Seconds to empty a train before it draws out to a siding, to fill it again after, and the least wait there. */
	private static final int EMPTYING = 30;
	private static final int BOARDING = 30;
	private static final int LEAST_WAIT = 20;
	private static final int LEAST_STAY = 40;

	/** An empty run from the platform a train ends in, into a siding and out to the one it starts again from. */
	private record Turn(List<Stop> stops, int in, int out) {
	}

	/** The run round at Shinagawa (home) or Kawasaki, for the kinds that end there; null for those that do not. */
	private static Turn turn(TrackNetwork network, Map<String, UUID> marks, TimetableCalculator.Settings settings, int kind,
			boolean home, int siding) {
		String[] route;
		if (home) {
			if (kind != 0 && kind != 2) {
				return null;
			}
			String mid = kind == 0 ? "/mid" : "";
			route = new String[] {NAMES[HonsenLayout.SHINAGAWA] + "/2" + mid, HonsenLayout.SHINAGAWA_SIDING + "/" + siding,
					NAMES[HonsenLayout.SHINAGAWA] + "/1" + mid};
		} else {
			if (kind == 1) {
				return null;
			}
			String kawasaki = NAMES[HonsenLayout.KAWASAKI];
			route = new String[] {kawasaki + (kind == 0 ? "/1/mid" : "/2"), HonsenLayout.SIDING + "/" + siding,
					kawasaki + (kind == 0 ? "/4/mid" : "/3")};
		}
		List<Stop> stops = stops(route, marks);
		allow(stops, entries(network, stops, kinds().get(kind).cars(), settings));
		var entries = entries(network, stops, kinds().get(kind).cars(), settings);
		return new Turn(stops, entries.get(1).arrive(), entries.get(2).arrive() - entries.get(1).depart());
	}

	private static List<TimetableCalculator.Entry> entries(TrackNetwork network, List<Stop> stops, int cars,
			TimetableCalculator.Settings settings) {
		var entries = TimetableCalculator.calculate(network, stops, cars * 18.0, settings);
		if (entries == null) {
			throw new IllegalStateException("a route of the demo cannot be run");
		}
		return entries;
	}

	/**
	 * Writes into each stop the time allowed for the run to it: the time of a clear run, with something over for the
	 * signals of a busy line (as a real timetable allows).
	 */
	private static void allow(List<Stop> stops, List<TimetableCalculator.Entry> clear) {
		for (int i = 1, next = 1; i < stops.size(); i++) {
			Stop stop = stops.get(i);
			if (!stop.pass()) {
				int allowed = (int) Math.ceil(clear.get(next++).runSeconds() * (1 + ALLOWANCE)) + ALLOWANCE_SECONDS;
				stops.set(i, new Stop(stop.platform(), false, stop.dwellSec(), allowed));
			}
		}
	}

	private static final double ALLOWANCE = 0.10;
	private static final int ALLOWANCE_SECONDS = 6;

	/** One way of a train: its stops with the waits it is to make, and how long it takes. */
	private record Way(List<Stop> stops, int takes) {
	}

	/** Whether a train that ends at Shinagawa turns back in its bay (3 in place of a siding). */
	private static boolean bay(Slot slot) {
		return (slot.kind() == 0 || slot.kind() == 2) && slot.homeSiding() == 3;
	}

	private static Way way(TrackNetwork network, Map<String, UUID> marks, TimetableCalculator.Settings settings, Slot slot,
			boolean down) {
		Kind kind = kinds().get(slot.kind());
		int[] waits = slot.waits();
		int from = down ? 0 : 3;
		String[] route = slot.kind() != 0 ? down ? kind.down() : kind.up()
				: down ? localDown(waits[1] > 0, waits[2] > 0) : localUp(waits[4] > 0, waits[5] > 0);
		if (bay(slot)) {
			// in and out of the third platform, a bay, instead of round by a siding
			route = route.clone();
			route[down ? 0 : route.length - 1] = NAMES[HonsenLayout.SHINAGAWA] + "/3";
		}
		List<Stop> stops = stops(route, marks);
		if (slot.kind() == 1) {
			// the express waits to be passed on the loop, where it has a wait there
			route = route.clone();
			for (int i = 1; i + 1 < route.length; i++) {
				for (int k = 1; k <= 2; k++) {
					String main = NAMES[k == 1 ? 8 : HonsenLayout.KAMATA] + (down ? "/2" : "/3");
					if (waits[from + k] > 0 && route[i].equals(main)) {
						route[i] = NAMES[k == 1 ? 8 : HonsenLayout.KAMATA] + (down ? "/1" : "/4");
					}
				}
			}
			stops = stops(route, marks);
		}
		if (slot.kind() <= 1) {
			int[] at = {HonsenLayout.SAMEZU, 8, HonsenLayout.KAMATA};
			for (int i = 1; i + 1 < route.length; i++) {
				for (int k = 0; k < at.length; k++) {
					if (waits[from + k] > 0 && route[i].startsWith(NAMES[at[k]] + "/")) {
						stops.set(i, new Stop(stops.get(i).platform(), false, waits[from + k], -1));
					}
				}
			}
		}
		// the time this train alone is held for, on top of what it stands anyway
		int[] holds = slot.holds();
		for (int i = 1; i + 1 < route.length; i++) {
			for (int k = 0; k < holds.length; k += 3) {
				String station = holds[k + 1] < NAMES.length ? NAMES[holds[k + 1]] : HonsenLayout.AIRPORT;
				if (holds[k] == (down ? 0 : 1) && holds[k + 2] > 0 && route[i].startsWith(station + "/")) {
					int stands = stops.get(i).dwellSec() < 0 ? settings.dwellSeconds() : stops.get(i).dwellSec();
					stops.set(i, new Stop(stops.get(i).platform(), false, stands + holds[k + 2], -1));
				}
			}
		}
		allow(stops, entries(network, stops, kind.cars(), settings));
		// and what this train alone is allowed besides for a run where it is held up by another in front
		for (int i = 1; i < route.length; i++) {
			for (int k = 0; k < holds.length; k += 3) {
				String station = holds[k + 1] < NAMES.length ? NAMES[holds[k + 1]] : HonsenLayout.AIRPORT;
				Stop stop = stops.get(i);
				if (holds[k] == (down ? 2 : 3) && !stop.pass() && route[i].startsWith(station + "/")) {
					stops.set(i, new Stop(stop.platform(), false, stop.dwellSec(), stop.runSec() + holds[k + 2]));
				}
			}
		}
		var entries = entries(network, stops, kind.cars(), settings);
		return new Way(stops, entries.get(entries.size() - 1).arrive());
	}

	/**
	 * Registers the lines, routes and trains if they are not there yet, and writes the departures from 'first' to 'end'
	 * (service-day seconds). Returns the interval between trains of a kind, seconds.
	 */
	public static int write(TrackNetwork network, Map<String, UUID> marks, Map<UUID, Formation> formations,
			Map<UUID, Line> lines, Map<UUID, Service> services, boolean models, int first, int end,
			TimetableCalculator.Settings settings) {
		int every = write(Plan.of(TIMES), network, marks, formations, lines, services, models, first, end, settings);
		sets(network, marks, formations, services, models, settings);
		return every;
	}

	/**
	 * The four cars that make the limited express twelve cars long between Shinagawa and Kamata. Down: out of the
	 * Shinagawa siding, on at Shinagawa behind the eight, off at Kamata for the airport. Up: from the airport, on at Kamata,
	 * off at Shinagawa into the siding. Each has a trip of its own, paired with the limited express\'s.
	 */
	private static void sets(TrackNetwork network, Map<String, UUID> marks, Map<UUID, Formation> formations,
			Map<UUID, Service> services, boolean models, TimetableCalculator.Settings settings) {
		String shinagawa = NAMES[HonsenLayout.SHINAGAWA];
		String kamata = NAMES[HonsenLayout.KAMATA];
		String siding = HonsenLayout.SHINAGAWA_SIDING + "/2";
		set(network, marks, formations, services, models, settings, "下り", "depot/set",
				new String[] {HonsenLayout.SHINAGAWA_SIDING + "/3", shinagawa + "/1", NAMES[4] + "/1", NAMES[8] + "/2", kamata + "/2",
						HonsenLayout.AIRPORT + "/1"}, 1, "特急 下り", "増結下り");
		set(network, marks, formations, services, models, settings, "上り", "depot/airport",
				new String[] {HonsenLayout.AIRPORT + "/2", kamata + "/3", NAMES[8] + "/3", NAMES[4] + "/2", shinagawa + "/2", siding}, 1, "特急 上り", "増結上り");
	}

	/** The four-car sets, two for each way: Keikyu 600, 1500 and 1000 aluminium. */
	private static final List<List<String>> SET_CARS = List.of(four("0600_mcp0", "0600_p1", "0600_p0"),
			four("1500_mcp0", "1500_p2", "1500_p0"), four("1000a_mc", "1000a_p2", "1000a_p0"),
			four("0600_mcp0", "0600_p1", "0600_p0"));

	/** Cab car, the car with the pantograph, a car without, cab car. */
	private static List<String> four(String cab, String pantograph, String plain) {
		return List.of("baru_keikyu_" + cab, "baru_keikyu_" + pantograph, "baru_keikyu_" + plain, "baru_keikyu_" + cab);
	}

	private static void set(TrackNetwork network, Map<String, UUID> marks, Map<UUID, Formation> formations,
			Map<UUID, Service> services, boolean models, TimetableCalculator.Settings settings, String way, String depot,
			String[] route, int joinAt, String main, String group) {
		Service train = services.values().stream().filter(s -> s.name().equals(main)).findFirst().orElse(null);
		if (train == null) {
			return;
		}
		List<Stop> stops = stops(route, marks);
		var mine = entries(network, stops, 4, settings);
		var theirs = entries(network, train.stops(), 8, settings);
		// when the train comes to where the set joins it: its stops that are made, to the one at that platform
		var join = (msr3.railmod.track.StationMarker) network.marker(stops.get(joinAt).platform());
		var made = train.stops().stream().filter(s -> !s.pass()).toList();
		int arrives = -1;
		for (int i = 0; i < made.size(); i++) {
			if (Coupling.samePlatform(network, made.get(i).platform(), join.id())) {
				arrives = theirs.get(i).arrive();
			}
		}
		if (arrives < 0) {
			return;
		}
		List<Formation> fleet = new ArrayList<>();
		for (int n = 1; n <= 2; n++) {
			String called = group + n;
			Formation old = formations.values().stream().filter(x -> x.name().equals(called)).findFirst().orElse(null);
			// never of the series of the eight in front of them (2100 and 1000 stainless)
			List<String> series = SET_CARS.get((way.equals("下り") ? 0 : 2) + n - 1);
			List<Formation.Car> cars = models ? cars(series) : Formation.arrange(4, "", "");
			Formation formation = new Formation(old == null ? UUID.randomUUID() : old.id(), called, cars, marks.get(depot), 0)
					.withLimit(ShinmachiLayout.TOP_SPEED);
			formations.put(formation.id(), formation);
			fleet.add(formation);
		}
		List<Departure> departures = new ArrayList<>();
		int n = 0;
		for (Departure other : train.departures()) {
			// timed to come in a little after the train has
			int time = other.time() + arrives + 15 - mine.get(joinAt).arrive();
			departures.add(new Departure(UUID.randomUUID(), time, fleet.get(n++ % fleet.size()).id(), List.of(),
					msr3.railmod.schedule.CarState.UNSET, other.id()));
		}
		put(services, train.line(), "特急", 0xD7000F, "増結4両 " + way, stops, departures, false);
	}

	private static List<Formation.Car> cars(List<String> names) {
		List<Formation.Car> cars = new ArrayList<>();
		for (int i = 0; i < names.size(); i++) {
			cars.add(new Formation.Car(names.get(i), i > 0 && i == names.size() - 1));
		}
		return cars;
	}

	static int write(Plan plan, TrackNetwork network, Map<String, UUID> marks, Map<UUID, Formation> formations,
			Map<UUID, Line> lines, Map<UUID, Service> services, boolean models, int first, int end,
			TimetableCalculator.Settings settings) {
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
		for (Slot slot : plan.slots()) {
			Kind kind = kinds.get(slot.kind());
			Way down = way(network, marks, settings, slot, true);
			Way up = way(network, marks, settings, slot, false);
			Turn home = bay(slot) ? null : turn(network, marks, settings, slot.kind(), true, slot.homeSiding());
			Turn far = turn(network, marks, settings, slot.kind(), false, slot.farSiding());
			// how long it stays at each end: the time till the next setting out the other way, and a whole cycle more if
			// that is too short for what has to be done there
			int stayFar = Math.floorMod(slot.up() - slot.down() - down.takes(), every);
			while (stayFar < (far == null ? LEAST_STAY : EMPTYING + far.in() + far.out() + BOARDING + LEAST_WAIT)) {
				stayFar += every;
			}
			int stayHome = Math.floorMod(slot.down() - slot.up() - up.takes(), every);
			while (stayHome < (home == null ? LEAST_STAY : EMPTYING + home.in() + home.out() + BOARDING + LEAST_WAIT)) {
				stayHome += every;
			}
			int count = (down.takes() + stayFar + up.takes() + stayHome) / every;

			int nth = made[slot.kind()];
			List<Formation> fleet = new ArrayList<>();
			for (int n = 0; n < count; n++) {
				String called = kind.key() + (made[slot.kind()] + 1);
				Formation old = formations.values().stream().filter(x -> x.name().equals(called)).findFirst().orElse(null);
				Formation formation = new Formation(old == null ? UUID.randomUUID() : old.id(), called,
						cars(kind, made[slot.kind()]++, models), marks.get(bay(slot) ? "depot/bay" : kind.depot()), 0).withLimit(ShinmachiLayout.TOP_SPEED);
				formations.put(formation.id(), formation);
				fleet.add(formation);
			}
			List<Departure> downs = new ArrayList<>();
			List<Departure> ups = new ArrayList<>();
			for (int n = 0; first + slot.down() + n * every < end; n++) {
				int time = first + slot.down() + n * every;
				UUID train = fleet.get(n % count).id();
				downs.add(new Departure(UUID.randomUUID(), time, train));
				ups.add(new Departure(UUID.randomUUID(), time + down.takes() + stayFar, train));
			}
			// trains that run the same way share a route; each train of the cycle has its own, as its waits are its own
			String suffix = nth == 0 ? "" : " " + (1 + (int) plan.slots().subList(0, plan.slots().indexOf(slot)).stream()
					.filter(s -> s.kind() == slot.kind()).count());
			put(services, line, kind.type(), kind.color(), kind.key() + " 下り" + suffix, down.stops(), downs, false);
			put(services, line, kind.type(), kind.color(), kind.key() + " 上り" + suffix, up.stops(), ups, false);
			if (home != null) {
				put(services, line, "回送", 0x6B6B6B, "回送 品川折返し " + kind.key() + suffix,
						waiting(home, stayHome), after(ups, up.takes()), true);
			}
			if (far != null) {
				put(services, line, "回送", 0x6B6B6B, "回送 川崎折返し " + kind.key() + suffix,
						waiting(far, stayFar), after(downs, down.takes()), true);
			}
		}
		return every;
	}

	/** The stops of an empty run with its wait in the siding: what of the stay is not taken by the rest. */
	private static List<Stop> waiting(Turn turn, int stay) {
		List<Stop> stops = new ArrayList<>(turn.stops());
		stops.set(1, new Stop(stops.get(1).platform(), false, stay - EMPTYING - turn.in() - turn.out() - BOARDING, -1));
		return stops;
	}

	private static List<Departure> after(List<Departure> arriving, int running) {
		return arriving.stream()
				.map(d -> new Departure(UUID.randomUUID(), d.time() + running + EMPTYING, d.formation())).toList();
	}

	private static void put(Map<UUID, Service> services, UUID line, String type, int color, String called, List<Stop> stops,
			List<Departure> departures, boolean empty) {
		// every stop that is made has its stay written into the route
		Service old = services.values().stream().filter(s -> s.name().equals(called)).findFirst().orElse(null);
		Service service = new Service(old == null ? UUID.randomUUID() : old.id(), old == null ? 1 : old.version() + 1, called,
				type, color, stops, departures, line, msr3.railmod.schedule.CarState.UNSET, empty);
		services.put(service.id(), service);
	}
}
