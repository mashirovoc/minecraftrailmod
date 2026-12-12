package msr3.railmod.sim;

import msr3.railmod.schedule.Departure;
import msr3.railmod.schedule.Line;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.Stop;
import msr3.railmod.track.Anchor;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DirectionMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.RouteMarker;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.Formation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Keikyu main line demo from Shinagawa to Yokohama.
 *
 * <p>Shinagawa and Yokohama are terminals with an island between two tracks. Aomono-Yokocho and
 * Kanagawa-Shinmachi have two islands and four tracks: locals wait on the outer ones. Stabling sidings lie
 * between Shinmachi and Yokohama. Locals (6 cars) stop everywhere; the limited express (8+4 cars) passes
 * Aomono-Yokocho, overtaking a local there; the rapid limited express (8 cars) also passes Shinmachi,
 * overtaking there. Down trains run east on z = 0, up trains west on z = 16.
 */
public final class ShinmachiLayout {
	public static final int EVERY = 720;
	/** Seconds a local waits at each four-track station, in which an express goes by. */
	private static final int WAIT = 120;
	/** From a four-track station's middle to where its loops leave the mains. */
	private static final int THROAT = 230;
	/** The length of a loop's turnout: about a number 12, good for 45 km/h. */
	private static final int TURNOUT = 86;
	/** Where the front of a six-car train stops to stand in the middle of a platform. */
	private static final int MIDDLE = 54;
	/** Half a platform: long enough for twelve cars. */
	private static final int HALF = 120;
	public static final String[] NAMES = {"品川", "青物横丁", "神奈川新町", "横浜"};
	public static final String[] READINGS = {"しながわ", "あおものよこちょう", "かながわしんまち", "よこはま"};
	public static final String[] ROMAJI = {"Shinagawa", "Aomono-yokocho", "Kanagawa-shimmachi", "Yokohama"};
	public static final int[] CENTRE = {0, 1000, 2100, 3500};
	private static final int SHINAGAWA = 0;
	private static final int AOMONO = 1;
	private static final int SHINMACHI = 2;
	private static final int YOKOHAMA = 3;

	/** The islands to pave: two between the tracks at the ends, one each side at the four-track stations. */
	public static final List<KeikyuLayout.Platform> PLATFORMS = platforms();

	private static List<KeikyuLayout.Platform> platforms() {
		List<KeikyuLayout.Platform> list = new ArrayList<>();
		for (int i = 0; i < NAMES.length; i++) {
			int c = CENTRE[i];
			if (i == AOMONO || i == SHINMACHI) {
				list.add(new KeikyuLayout.Platform(NAMES[i], c - HALF, c + HALF, -6, -2));
				list.add(new KeikyuLayout.Platform(NAMES[i], c - HALF, c + HALF, 18, 22));
			} else {
				list.add(new KeikyuLayout.Platform(NAMES[i], c - HALF, c + HALF, 2, 14));
			}
		}
		return List.copyOf(list);
	}

	/** The top speed of every train of the demo, km/h (a car's own is lower if the pack says so). */
	public static final int TOP_SPEED = 120;

	/**
	 * A service group: the cars of each train it runs, one after the other in turn (the last car turned round), in one
	 * or two sets coupled. Cars follow the number order of the real trains, so that pantographs sit where they do on
	 * the real one.
	 */
	public record Group(String key, String type, int color, int[] sets, List<List<String>> fleets) {
		public int cars() {
			return java.util.Arrays.stream(sets).sum();
		}

		/** The cars of the n-th train, or built-in cars. */
		public List<Formation.Car> units(int n, boolean models) {
			if (!models) {
				return Formation.arrange(cars(), "", "");
			}
			List<String> names = fleets.get(n % fleets.size());
			List<Formation.Car> units = new ArrayList<>();
			for (int i = 0; i < names.size(); i++) {
				units.add(new Formation.Car(names.get(i), i > 0 && i == names.size() - 1));
			}
			return units;
		}

		public List<Formation.Car> units(boolean models) {
			return units(0, models);
		}

		/** Every model the group uses. */
		public java.util.Set<String> models() {
			java.util.Set<String> all = new java.util.LinkedHashSet<>();
			fleets.forEach(all::addAll);
			return all;
		}
	}

	/** Keikyu 2100: the cab car at both ends, the cars with a pantograph (p2) as 2nd, 5th and 7th of eight. */
	private static List<String> keikyu2100() {
		List<String> list = new ArrayList<>();
		for (int i = 1; i <= 8; i++) {
			list.add(i == 1 || i == 8 ? "baru_keikyu_2100_mc" : i == 2 || i == 5 || i == 7 ? "baru_keikyu_2100_p2" : "baru_keikyu_2100_p0");
		}
		return list;
	}

	/** Keikyu 1000 (stainless): the cab car at both ends, the cars with a pantograph (p1) among the others (p0). */
	private static List<String> keikyu1000(int cars) {
		String mc = "baru_keikyu_1000s_mc";
		List<String> list = new ArrayList<>();
		for (int i = 1; i <= cars; i++) {
			list.add(i == 1 || i == cars ? mc : i % 2 == 0 && (cars == 4 ? i == 2 : i <= 6) ? "baru_keikyu_1000s_p1" : "baru_keikyu_1000s_p0");
		}
		return list;
	}

	private static final List<String> KEIKYU_600 = List.of("baru_keikyu_0600_mcp0", "baru_keikyu_0600_p1", "baru_keikyu_0600_p0",
			"baru_keikyu_0600_p0", "baru_keikyu_0600_p2", "baru_keikyu_0600_mcp0");

	private static final List<String> KEIKYU_1500 = List.of("baru_keikyu_1500_mcp0", "baru_keikyu_1500_p2", "baru_keikyu_1500_p0",
			"baru_keikyu_1500_p0", "baru_keikyu_1500_p2", "baru_keikyu_1500_mcp0");

	private static List<String> numbered(String prefix, int... numbers) {
		List<String> list = new ArrayList<>();
		for (int n : numbers) {
			list.add(prefix + n);
		}
		return list;
	}

	/** Gives the demo trains of an existing world the cars and top speed that are in force now. */
	public static void refitCars(Map<UUID, Formation> formations, boolean models) {
		formations.replaceAll((id, f) -> {
			for (Group group : GROUPS) {
				if (f.name().matches(java.util.regex.Pattern.quote(group.key()) + "\\d+")) {
					int n = Integer.parseInt(f.name().substring(group.key().length())) - 1;
					return new Formation(id, f.name(), group.units(n, models), f.depot(), f.sign()).withLimit(TOP_SPEED);
				}
			}
			if (f.name().equals("増結4両")) {
				return new Formation(id, f.name(), models ? Formation.decode(String.join(",", SET_CARS.subList(0, 3)) + "," + SET_CARS.get(3) + "~")
						: Formation.arrange(4, "", ""), f.depot(), f.sign()).withLimit(TOP_SPEED);
			}
			return f;
		});
	}

	/** The four cars the limited express leaves at Shinmachi and takes on again. */
	public static final List<String> SET_CARS = keikyu1000(4);

	public static final List<Group> GROUPS = List.of(
			// the locals come in turn: Keikyu 600 and Keikyu 1500 (pantographs on the 2nd and 5th car) and two Keisei, N800 and 80000
			// (the Keisei Matsudo line pack)
			new Group("普通", "普通", 0x3A3F45, new int[] {6}, List.of(KEIKYU_600, numbered("skeisei_N81", 1, 2, 3, 6, 7, 8),
					KEIKYU_1500, numbered("skeisei_8002", 1, 2, 3, 4, 5, 6))),
			new Group("特急", "特急", 0xD7000F, new int[] {8, 4}, List.of(keikyu2100())),
			// the rapid limited express is Keisei 3100 (3151 to 3158 of the Hokuso pack)
			new Group("快特", "快特", 0x008C3A, new int[] {8}, List.of(numbered("keisei3151-", 1, 2, 3, 4, 5, 6, 7, 8))));

	private final TrackNetwork network;
	private final Vec origin;
	private final UUID creator;
	private final String rail;
	private final TrackLimits limits = new TrackLimits(20, 60);

	private record Straight(double z, double x0, double x1, TrackSegment segment) {
	}

	private final List<Straight> straights = new ArrayList<>();
	private final Map<String, UUID> marks = new LinkedHashMap<>();
	private UUID depotNorth;
	private UUID depotSouth;
	private UUID stabling;
	/** The four cars the limited express leaves at Shinmachi and picks up again. */
	private UUID set;
	/** Where they stand in the siding as a stop of their own routes. */
	private UUID yardStop;

	private ShinmachiLayout(TrackNetwork network, Vec origin, UUID creator, String rail) {
		this.network = network;
		this.origin = origin;
		this.creator = creator;
		this.rail = rail;
	}

	/** Lays the line and registers formations, line and services (without departures). */
	public static void build(TrackNetwork network, Map<UUID, Formation> formations, Map<UUID, Line> lines,
			Map<UUID, Service> services, Vec origin, UUID creator, String rail, boolean models) throws TrackException {
		ShinmachiLayout l = new ShinmachiLayout(network, origin, creator, rail);
		l.set = UUID.randomUUID();
		l.track();
		for (int g = 0; g < GROUPS.size(); g++) {
			Group group = GROUPS.get(g);
			// the limited express itself is eight cars; its other four are a set of their own
			List<Formation.Car> units = group.units(models);
			Formation formation = new Formation(UUID.randomUUID(), group.key() + 1, units,
					g == 0 ? l.depotNorth : l.depotSouth, 0).withLimit(TOP_SPEED);
			formations.put(formation.id(), formation);
		}
		Group limited = GROUPS.get(1);
		formations.put(l.set, new Formation(l.set, "増結4両",
				models ? Formation.decode(String.join(",", SET_CARS.subList(0, 3)) + "," + SET_CARS.get(3) + "~") : Formation.arrange(4, "", ""),
				l.stabling, 0).withLimit(TOP_SPEED));
		Line line = new Line(UUID.randomUUID(), 1, "京急本線", "KK", 0xD7000F, List.of(NAMES));
		lines.put(line.id(), line);
		for (Group group : GROUPS) {
			for (boolean down : new boolean[] {true, false}) {
				Service service = new Service(UUID.randomUUID(), 1, name(group, down), group.type(), group.color(),
						l.stops(group, down), List.of());
				services.put(service.id(), service);
			}
		}
		// the four cars have routes of their own like any train: with the limited express from Shinagawa until
		// Shinmachi, where they part for the siding; and from the siding to Shinmachi, where they join it
		for (boolean away : new boolean[] {true, false}) {
			List<Stop> stops = away ? List.of(l.stop("p2品川"), l.stop("main0神奈川新町"), l.stop("yard"))
					: List.of(l.stop("yard"), l.stop("main16神奈川新町"), l.stop("p2品川"));
			Service service = new Service(UUID.randomUUID(), 1, SET_AWAY.equals(name(away)) ? SET_AWAY : SET_BACK, "回送",
					0x808080, stops, List.of(), Service.NO_LINE, msr3.railmod.schedule.CarState.UNSET, true);
			services.put(service.id(), service);
		}
	}

	static final String SET_AWAY = "増結4両 切り離し(留置線ゆき)";
	static final String SET_BACK = "増結4両 連結(品川ゆき)";

	private static String name(boolean away) {
		return away ? SET_AWAY : SET_BACK;
	}

	private static String name(Group group, boolean down) {
		return group.key() + (down ? " 横浜ゆき" : " 品川ゆき");
	}

	private Stop stop(String key) {
		return new Stop(marks.get(key), false, -1, -1);
	}

	private Stop wait(String key) {
		return new Stop(marks.get(key), false, WAIT, -1);
	}

	/** The limited express stands long at Shinmachi: its four cars are left or joined there. */
	private Stop long_(String key) {
		return new Stop(marks.get(key), false, 60, -1);
	}

	private Stop pass(String key) {
		return new Stop(marks.get(key), true, -1, -1);
	}

	private List<Stop> stops(Group kind, boolean down) {
		return switch (kind.key()) {
			case "普通" -> down
					? List.of(stop("p1品川"), wait("mid-8青物横丁"), wait("mid-8神奈川新町"), stop("p1横浜"))
					: List.of(stop("p1横浜"), wait("mid24神奈川新町"), wait("mid24青物横丁"), stop("p1品川"));
			case "特急" -> down
					? List.of(stop("p2品川"), pass("pass0青物横丁"), long_("main0神奈川新町"), stop("p2横浜"))
					: List.of(stop("p2横浜"), long_("main16神奈川新町"), pass("pass16青物横丁"), stop("p2品川"));
			default -> down
					? List.of(stop("p2品川"), pass("pass0青物横丁"), pass("pass0神奈川新町"), stop("p2横浜"))
					: List.of(stop("p2横浜"), pass("pass16神奈川新町"), pass("pass16青物横丁"), stop("p2品川"));
		};
	}

	private static Service service(Map<UUID, Service> services, String name) {
		return services.values().stream().filter(s -> s.name().equals(name)).findFirst().orElseThrow();
	}

	private static List<TimetableCalculator.Entry> times(TrackNetwork network, List<Stop> stops, Formation formation,
			TimetableCalculator.Settings settings) {
		var entries = TimetableCalculator.calculate(network, stops, formation.length(), formation.spec(), settings);
		if (entries == null) {
			throw new IllegalStateException("The demo line has no route");
		}
		return entries;
	}

	/**
	 * Fills the services from 'first' to 'end' (service-day seconds). The expresses start so as to overtake the
	 * local while it waits, going down; going up their stay at Yokohama is chosen to do the same. Trains are
	 * added as a service needs them to come round again in time.
	 */
	public static void timetable(TrackNetwork network, Map<UUID, Formation> formations, Map<UUID, Service> services,
			int first, int end, TimetableCalculator.Settings settings) {
		List<Departure> limitedDowns = List.of();
		List<Departure> limitedUps = List.of();
		Service[] down = new Service[3];
		Service[] up = new Service[3];
		Formation[] proto = new Formation[3];
		List<List<TimetableCalculator.Entry>> d = new ArrayList<>();
		List<List<TimetableCalculator.Entry>> u = new ArrayList<>();
		for (int g = 0; g < 3; g++) {
			String name = GROUPS.get(g).key() + 1;
			proto[g] = formations.values().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
			down[g] = service(services, name(GROUPS.get(g), true));
			up[g] = service(services, name(GROUPS.get(g), false));
			d.add(times(network, down[g].stops(), proto[g], settings));
			u.add(times(network, up[g].stops(), proto[g], settings));
		}
		int[] downRun = new int[3];
		int[] upRun = new int[3];
		for (int g = 0; g < 3; g++) {
			downRun[g] = d.get(g).get(d.get(g).size() - 1).arrive();
			upRun[g] = u.get(g).get(u.get(g).size() - 1).arrive();
		}
		// when each express would come by the local's waiting places: it passes Aomono-Yokocho (the limited
		// express) or Kanagawa-Shinmachi (the rapid) while the local stands there
		int[] passDown = new int[3];
		int[] passUp = new int[3];
		for (int g = 1; g < 3; g++) {
			int station = g == 1 ? AOMONO : SHINMACHI;
			passDown[g] = passing(network, down[g], down[0].stops().get(station), proto[g], settings);
			passUp[g] = passing(network, up[g], up[0].stops().get(YOKOHAMA - station), proto[g], settings);
		}
		// where in its run the limited express leaves its four cars, and picks them up
		int[] shinmachi = {d.get(1).get(1).arrive(), u.get(1).get(1).arrive()};
		Plan plan = plan(d.get(0), u.get(0), downRun, upRun, passDown, passUp, shinmachi);
		down[0] = waiting(down[0], WAIT, plan.downShinmachi());
		up[0] = waiting(up[0], plan.upShinmachi(), plan.upAomono());
		services.put(down[0].id(), down[0]);
		services.put(up[0].id(), up[0]);
		downRun[0] += plan.downShinmachi() - WAIT;
		upRun[0] += plan.upShinmachi() + plan.upAomono() - 2 * WAIT;
		int[] offset = {0, plan.offsetLimited(), plan.offsetRapid()};
		int[] stay = {plan.stayLocal(), plan.stayLimited(), plan.stayRapid()};
		for (int g = 0; g < 3; g++) {
			// enough trains to come round again with at least a short rest at Shinagawa
			int count = (int) Math.ceil((downRun[g] + upRun[g] + stay[g] + 60) / (double) EVERY);
			List<Formation> fleet = new ArrayList<>();
			for (int n = 1; n <= count; n++) {
				String name = GROUPS.get(g).key() + n;
				Formation formation = formations.values().stream().filter(f -> f.name().equals(name)).findFirst().orElse(null);
				if (formation == null) {
					formation = new Formation(UUID.randomUUID(), name,
							GROUPS.get(g).units(n - 1, !proto[g].head().isEmpty()), proto[g].depot(), proto[g].sign(), proto[g].limit());
					formations.put(formation.id(), formation);
				}
				fleet.add(formation);
			}
			List<Departure> downs = new ArrayList<>();
			List<Departure> ups = new ArrayList<>();
			for (int n = 0; first + offset[g] + n * EVERY < end; n++) {
				int time = first + offset[g] + n * EVERY;
				UUID train = fleet.get(n % count).id();
				downs.add(new Departure(UUID.randomUUID(), time, train));
				ups.add(new Departure(UUID.randomUUID(), time + downRun[g] + stay[g], train));
			}
			services.put(down[g].id(), down[g].withDepartures(downs));
			services.put(up[g].id(), up[g].withDepartures(ups));
			if (g == 1) {
				limitedDowns = downs;
				limitedUps = ups;
			}
		}
		setTrips(network, formations, services, settings, d.get(1), u.get(1), limitedDowns, limitedUps, end);
	}

	/**
	 * The four cars' trips: each is paired with a trip of the limited express. Going down they are part of it up to
	 * Shinmachi, and leave there a little before it; going up they come from the siding to be at Shinmachi just
	 * after it has arrived.
	 */
	private static void setTrips(TrackNetwork network, Map<UUID, Formation> formations, Map<UUID, Service> services,
			TimetableCalculator.Settings settings, List<TimetableCalculator.Entry> down, List<TimetableCalculator.Entry> up,
			List<Departure> downs, List<Departure> ups, int end) {
		Formation set = formations.values().stream().filter(f -> f.name().equals("増結4両")).findFirst().orElseThrow();
		Service away = service(services, SET_AWAY);
		Service back = service(services, SET_BACK);
		var leaving = times(network, away.stops(), set, settings);
		var coming = times(network, back.stops(), set, settings);
		int leave = Math.max(down.get(1).depart() - 45, leaving.get(1).arrive() + 20);
		List<Departure> aways = new ArrayList<>();
		for (Departure main : downs) {
			aways.add(new Departure(UUID.randomUUID(), main.time(), set.id(), List.of(-1, leave, -1),
					msr3.railmod.schedule.CarState.UNSET, main.id()));
		}
		List<Departure> backs = new ArrayList<>();
		for (Departure main : ups) {
			int time = main.time() + up.get(1).arrive() + 25 - coming.get(1).arrive();
			if (time < end) {
				backs.add(new Departure(UUID.randomUUID(), time, set.id(), List.of(), msr3.railmod.schedule.CarState.UNSET,
						main.id()));
			}
		}
		services.put(away.id(), away.withDepartures(aways));
		services.put(back.id(), back.withDepartures(backs));
	}

	private record Plan(int downShinmachi, int upShinmachi, int upAomono, int offsetLimited, int offsetRapid,
			int stayLocal, int stayLimited, int stayRapid) {
	}

	/**
	 * The two expresses share one platform at each end, so they may rest there only briefly; the local, which has
	 * its own platforms and loops, does the waiting instead. Chooses the shortest waits that let both expresses
	 * pass it each way without ever wanting the shared platform at the same time.
	 */
	private static Plan plan(List<TimetableCalculator.Entry> down, List<TimetableCalculator.Entry> up, int[] downRun,
			int[] upRun, int[] passDown, int[] passUp, int[] set) {
		Plan best = null;
		int cost = Integer.MAX_VALUE;
		int offLimited = Math.floorMod(down.get(AOMONO).arrive() + WAIT / 2 - passDown[1], EVERY);
		for (int downWait = 60; downWait <= 560; downWait += 10) {
			int offRapid = Math.floorMod(down.get(SHINMACHI).arrive() + downWait / 2 - passDown[2], EVERY);
			int localDown = downRun[0] + downWait - WAIT;
			for (int stayRapid = 60; stayRapid <= 420; stayRapid += 10) {
				for (int upFirst = 60; upFirst <= 560; upFirst += 10) {
					int leaveRapid = offRapid + downRun[2] + stayRapid;
					// the local leaves Yokohama so that the rapid comes by in the middle of its first wait
					int leaveLocal = Math.floorMod(leaveRapid + passUp[2] - up.get(1).arrive() - upFirst / 2, EVERY);
					int stayLocal = Math.floorMod(leaveLocal - localDown, EVERY);
					if (stayLocal < 90) {
						stayLocal += EVERY;
					}
					for (int stayLimited = 60; stayLimited <= 420; stayLimited += 10) {
						int leaveLimited = offLimited + downRun[1] + stayLimited;
						int arrives = leaveLocal + up.get(2).arrive() + upFirst - WAIT;
						int second = Math.floorMod(leaveLimited + passUp[1] - arrives, EVERY) * 2;
						if (second < 60 || second > 560 || downWait + upFirst + second >= cost) {
							continue;
						}
						int left = offLimited + set[0];
						int wanted = leaveLimited + set[1];
						if (Math.floorMod(wanted - left, EVERY) < 120 || Math.floorMod(left - wanted, EVERY) < 120) {
							continue;
						}
						// nobody may rest at Shinagawa for most of a headway: the next one is then at the door
						if (!rests(downRun[2] + upRun[2] + stayRapid) || !rests(downRun[1] + upRun[1] + stayLimited)
								|| !rests(localDown + upRun[0] + upFirst + second - 2 * WAIT + stayLocal)) {
							continue;
						}
						// the shared platform: from arriving to leaving, with room to run in
						if (clash(offLimited + downRun[1], stayLimited, offRapid + downRun[2], stayRapid)
								|| clash(leaveLimited + upRun[1], Math.floorMod(offLimited - leaveLimited - upRun[1], EVERY),
										leaveRapid + upRun[2], Math.floorMod(offRapid - leaveRapid - upRun[2], EVERY))) {
							continue;
						}
						cost = downWait + upFirst + second;
						best = new Plan(downWait, upFirst, second, offLimited, offRapid, stayLocal, stayLimited, stayRapid);
					}
				}
			}
		}
		if (best == null) {
			throw new IllegalStateException("No timetable fits: runs " + java.util.Arrays.toString(downRun) + "/"
					+ java.util.Arrays.toString(upRun) + ", passing " + java.util.Arrays.toString(passDown) + "/"
					+ java.util.Arrays.toString(passUp));
		}
		return best;
	}

	/** Whether a round of this length leaves a stay at Shinagawa that is neither too short nor too long. */
	private static boolean rests(int round) {
		int rest = Math.floorMod(-round, EVERY);
		return rest >= 60 && rest <= EVERY - 90;
	}

	/** Whether two stays, repeating every headway, want the same track within a minute of each other. */
	private static boolean clash(int start1, int length1, int start2, int length2) {
		int apart = Math.floorMod(start2 - start1, EVERY);
		return apart < length1 + 30 || EVERY - apart < length2 + 30;
	}

	private static Service waiting(Service service, int first, int second) {
		List<Stop> stops = new ArrayList<>(service.stops());
		stops.set(1, new Stop(stops.get(1).platform(), false, first, -1));
		stops.set(2, new Stop(stops.get(2).platform(), false, second, -1));
		return new Service(service.id(), service.version(), service.name(), service.type(), service.typeColor(),
				List.copyOf(stops), service.departures(), service.line(), service.state(), service.deadhead());
	}

	/** When an express would come to where the local waits, stopping where it does on the way: less the braking. */
	private static int passing(TrackNetwork network, Service express, Stop local, Formation formation,
			TimetableCalculator.Settings settings) {
		List<Stop> stops = new ArrayList<>(List.of(express.stops().get(0)));
		String first = express.name().startsWith("特急") && express.name().endsWith("品川ゆき") ? NAMES[SHINMACHI] : null;
		if (first != null) {
			stops.add(express.stops().get(1));
		}
		stops.add(local);
		var entries = times(network, stops, formation, settings);
		return entries.get(entries.size() - 1).arrive() - 10;
	}

	// ---- track: every segment is laid eastwards, so FORWARD means east and BACKWARD west ----

	private Anchor anchor(double x, double z) {
		Vec at = origin.add(new Vec(x, 0, z));
		var node = network.nearestNode(at, 0.1);
		return node != null ? new Anchor(Anchor.Kind.NODE, node.position(), node.direction(), node.id())
				: new Anchor(Anchor.Kind.FREE, at, new Vec(1, 0, 0), null);
	}

	private void lay(double x0, double z0, double x1, double z1) throws TrackException {
		TrackSegment segment = network.connect(anchor(x0, z0), anchor(x1, z1), limits, rail);
		if (z0 == z1) {
			straights.add(new Straight(z0, x0, x1, segment));
		}
	}

	private Straight at(double z, double x) {
		for (Straight s : straights) {
			if (s.z() == z && x >= s.x0() + 2 && x <= s.x1() - 2) {
				return s;
			}
		}
		throw new IllegalStateException("no straight track at z=" + z + " x=" + x);
	}

	private void signal(double z, double x, MarkerDirection direction) {
		Straight s = at(z, x);
		network.putMarker(new SignalMarker(UUID.randomUUID(), s.segment().id(), x - s.x0(), direction, creator, 0));
	}

	private void platform(String key, double z, double x, MarkerDirection direction, int station, String number,
			DoorSide doors) {
		Straight s = at(z, x);
		UUID id = UUID.randomUUID();
		network.putMarker(new StationMarker(id, s.segment().id(), x - s.x0(), direction, NAMES[station], number,
				HALF * 2, doors, creator, 0));
		marks.put(key, id);
	}

	private void through(String key, double z, double x, MarkerDirection direction) {
		Straight s = at(z, x);
		UUID id = UUID.randomUUID();
		network.putMarker(new RouteMarker(id, s.segment().id(), x - s.x0(), direction, creator, 0));
		marks.put(key, id);
	}

	private UUID depot(double z, double x, String name) {
		Straight s = at(z, x);
		UUID id = UUID.randomUUID();
		network.putMarker(new DepotMarker(id, s.segment().id(), x - s.x0(), MarkerDirection.FORWARD, name, 12,
				creator, 0, 240));
		return id;
	}

	/** Signals along a straight so that no block is much longer than 300 m. */
	private void fill(double z, double from, double to, MarkerDirection direction) {
		int blocks = (int) Math.ceil((to - from) / 300);
		for (int i = 1; i < blocks; i++) {
			signal(z, from + (to - from) * i / blocks, direction);
		}
	}

	/**
	 * Worlds made before the six-car local had a stopping place of its own in the middle of the side platforms: puts
	 * one there (a platform may have several markers) and leads the locals to it.
	 */
	static void addMiddleMarkers(TrackNetwork network, Map<UUID, Service> services) {
		Map<UUID, UUID> replaced = new LinkedHashMap<>();
		for (int station : new int[] {AOMONO, SHINMACHI}) {
			for (String number : new String[] {"1", "4"}) {
				List<StationMarker> there = network.markers().stream().filter(StationMarker.class::isInstance)
						.map(StationMarker.class::cast).filter(m -> m.station().equals(NAMES[station]) && m.platform().equals(number))
						.toList();
				if (there.size() != 1) {
					continue;
				}
				StationMarker end = there.get(0);
				double s = end.s() + (end.direction() == MarkerDirection.FORWARD ? -1 : 1) * (HALF - MIDDLE);
				StationMarker middle = new StationMarker(UUID.randomUUID(), end.segment(), s, end.direction(), end.station(),
						number, end.length(), end.doors(), end.creator(), end.createdAt());
				network.putMarker(middle);
				replaced.put(end.id(), middle.id());
			}
		}
		lead(services, replaced);
	}

	/** The four cars' routes carry no passengers. */
	static void markSetsDeadhead(Map<UUID, Service> services) {
		services.replaceAll((id, service) -> service.name().equals(SET_AWAY) || service.name().equals(SET_BACK)
				? new Service(service.id(), service.version(), service.name(), service.type(), service.typeColor(), service.stops(),
						service.departures(), service.line(), service.state(), true) : service);
	}

	private static void lead(Map<UUID, Service> services, Map<UUID, UUID> replaced) {
		if (replaced.isEmpty()) {
			return;
		}
		services.replaceAll((id, service) -> new Service(service.id(), service.version() + 1, service.name(),
				service.type(), service.typeColor(),
				service.stops().stream().map(stop -> replaced.containsKey(stop.platform())
						? new Stop(replaced.get(stop.platform()), stop.pass(), stop.dwellSec(), stop.runSec())
						: stop).toList(),
				service.departures(), service.line(), service.state(), service.deadhead()));
	}

	/** A terminal platform: one two-way marker where the middle of any train stops, to change ends there. */
	private void terminal(int station, double z, String number, DoorSide doors) {
		platform("p" + number + NAMES[station], z, CENTRE[station], MarkerDirection.BOTH, station, number, doors);
	}

	/**
	 * Worlds made when each terminal platform had a marker to arrive at and another to leave from: makes them one
	 * two-way marker, keeping the first (which signs and speakers are tied to), and leads the routes to it.
	 */
	static void mergeTerminalMarkers(TrackNetwork network, Map<UUID, Service> services) {
		Map<UUID, UUID> replaced = new LinkedHashMap<>();
		for (String station : new String[] {NAMES[SHINAGAWA], NAMES[YOKOHAMA]}) {
			for (String number : new String[] {"1", "2"}) {
				List<StationMarker> markers = network.markers().stream().filter(StationMarker.class::isInstance)
						.map(StationMarker.class::cast).filter(m -> m.station().equals(station) && m.platform().equals(number))
						.toList();
				if (markers.size() < 2) {
					continue;
				}
				StationMarker keep = markers.get(0);
				double middle = (markers.stream().mapToDouble(StationMarker::s).min().orElseThrow()
						+ markers.stream().mapToDouble(StationMarker::s).max().orElseThrow()) / 2;
				for (StationMarker other : markers.subList(1, markers.size())) {
					replaced.put(other.id(), keep.id());
					network.removeMarker(other.id());
				}
				network.putMarker(new StationMarker(keep.id(), keep.segment(), middle, MarkerDirection.BOTH, station, number,
						keep.length(), keep.doors(), keep.creator(), keep.createdAt()));
			}
		}
		if (replaced.isEmpty()) {
			return;
		}
		services.replaceAll((id, service) -> new Service(service.id(), service.version() + 1, service.name(),
				service.type(), service.typeColor(),
				service.stops().stream().map(stop -> replaced.containsKey(stop.platform())
						? new Stop(replaced.get(stop.platform()), stop.pass(), stop.dwellSec(), stop.runSec())
						: stop).toList(),
				service.departures(), service.line(), service.state(), service.deadhead()));
	}

	private void fourTracks(int station) throws TrackException {
		MarkerDirection east = MarkerDirection.FORWARD;
		MarkerDirection west = MarkerDirection.BACKWARD;
		int c = CENTRE[station];
		String name = NAMES[station];
		int w = c - THROAT;
		int e = c + THROAT;
		lay(w, 0, e, 0);
		lay(w, 16, e, 16);
		lay(w, 0, w + TURNOUT, -8);
		lay(w + TURNOUT, -8, e - TURNOUT, -8);
		lay(e - TURNOUT, -8, e, 0);
		lay(w, 16, w + TURNOUT, 24);
		lay(w + TURNOUT, 24, e - TURNOUT, 24);
		lay(e - TURNOUT, 24, e, 16);
		platform("side-8" + name, -8, c + HALF, east, station, "1", DoorSide.RIGHT);
		// a six-car local stops in the middle of its platform: its front is this far along
		platform("mid-8" + name, -8, c + MIDDLE, east, station, "1", DoorSide.RIGHT);
		platform("mid24" + name, 24, c - MIDDLE, west, station, "4", DoorSide.LEFT);
		platform("main0" + name, 0, c + HALF, east, station, "2", DoorSide.LEFT);
		platform("main16" + name, 16, c - HALF, west, station, "3", DoorSide.RIGHT);
		platform("side24" + name, 24, c - HALF, west, station, "4", DoorSide.LEFT);
		through("pass0" + name, 0, c, east);
		through("pass16" + name, 16, c, west);
		signal(-8, c + HALF + 6, east);
		signal(0, c + HALF + 6, east);
		signal(24, c - HALF - 6, west);
		signal(16, c - HALF - 6, west);
		signal(0, c - HALF - 40, east);
		signal(16, c + HALF + 40, west);
	}

	private void track() throws TrackException {
		MarkerDirection east = MarkerDirection.FORWARD;
		MarkerDirection west = MarkerDirection.BACKWARD;

		// Shinagawa: two tracks with depots behind, a double crossover east of the platforms
		lay(-720, 0, 160, 0);
		lay(-720, 16, 160, 16);
		lay(160, 0, 280, 0);
		lay(160, 16, 280, 16);
		lay(160, 0, 280, 16);
		lay(160, 16, 280, 0);
		lay(280, 0, 300, 0);
		lay(280, 16, 300, 16);
		depotNorth = depot(0, -420, "品川車庫1");
		depotSouth = depot(16, -420, "品川車庫2");
		for (double z : new double[] {0, 16}) {
			signal(z, -200, east);
			signal(z, HALF + 6, east);
			signal(z, -HALF - 8, west);
		}

		// to Aomono-Yokocho
		lay(300, 0, CENTRE[AOMONO] - THROAT, 0);
		lay(300, 16, CENTRE[AOMONO] - THROAT, 16);
		fill(0, 300, CENTRE[AOMONO] - THROAT, east);
		fill(16, 300, CENTRE[AOMONO] - THROAT, west);
		signal(0, 308, west);
		signal(16, 308, west);
		fourTracks(AOMONO);

		// to Kanagawa-Shinmachi
		lay(CENTRE[AOMONO] + THROAT, 0, CENTRE[SHINMACHI] - THROAT, 0);
		lay(CENTRE[AOMONO] + THROAT, 16, CENTRE[SHINMACHI] - THROAT, 16);
		fill(0, CENTRE[AOMONO] + THROAT, CENTRE[SHINMACHI] - THROAT, east);
		fill(16, CENTRE[AOMONO] + THROAT, CENTRE[SHINMACHI] - THROAT, west);
		fourTracks(SHINMACHI);

		// stabling sidings off the down line, then on to Yokohama
		int yard = CENTRE[SHINMACHI] + THROAT + 2;
		lay(CENTRE[SHINMACHI] + THROAT, 0, yard, 0);
		lay(CENTRE[SHINMACHI] + THROAT, 16, yard, 16);
		// the siding lies between the mains: in from the down line, out again onto the up line
		lay(yard, 0, yard + 44, 8);
		lay(yard, 16, yard + 44, 8);
		lay(yard + 44, 8, yard + 160, 8);
		stabling = depot(8, yard + 150, "神奈川新町留置線");
		Straight siding = at(8, yard + 100);
		yardStop = UUID.randomUUID();
		network.putMarker(new StationMarker(yardStop, siding.segment().id(), yard + 100 - siding.x0(), MarkerDirection.BOTH,
				"留置線", "1", 120, DoorSide.RIGHT, creator, 0, true));
		marks.put("yard", yardStop);
		lay(yard, 0, CENTRE[YOKOHAMA] - 340, 0);
		lay(yard, 16, CENTRE[YOKOHAMA] - 340, 16);
		signal(0, CENTRE[SHINMACHI] + THROAT + 60, east);
		fill(0, yard, CENTRE[YOKOHAMA] - 340, east);
		fill(16, yard, CENTRE[YOKOHAMA] - 340, west);

		// Yokohama: a double crossover west of the platforms, the tracks ending after them
		int c = CENTRE[YOKOHAMA];
		lay(c - 340, 0, c - 220, 0);
		lay(c - 340, 16, c - 220, 16);
		lay(c - 340, 0, c - 220, 16);
		lay(c - 340, 16, c - 220, 0);
		lay(c - 220, 0, c - 150, 0);
		lay(c - 220, 16, c - 150, 16);
		lay(c - 150, 0, c + 140, 0);
		lay(c - 150, 16, c + 140, 16);
		for (double z : new double[] {0, 16}) {
			signal(z, c + HALF + 8, west);
			signal(z, c - HALF - 6, west);
			signal(z, c - 348, east);
		}

		// locals use platform 1 of the terminals, the expresses platform 2
		for (int station : new int[] {SHINAGAWA, YOKOHAMA}) {
			terminal(station, 0, "1", DoorSide.RIGHT);
			terminal(station, 16, "2", DoorSide.LEFT);
		}
		oneWay();
	}

	/** Direction markers on the mains between the stations, so the double track stays double. */
	private void oneWay() {
		for (Straight s : straights) {
			boolean main = (s.z() == 0 || s.z() == 16) && s.x0() >= 300 && s.x1() <= CENTRE[YOKOHAMA] - 340;
			boolean marked = network.markers().stream().anyMatch(m -> m.segment().equals(s.segment().id())
					&& m instanceof RouteMarker);
			if (main && !marked) {
				network.putMarker(new DirectionMarker(UUID.randomUUID(), s.segment().id(), (s.x1() - s.x0()) / 2,
						s.z() == 0 ? MarkerDirection.FORWARD : MarkerDirection.BACKWARD, creator, 0));
			}
		}
	}
}
