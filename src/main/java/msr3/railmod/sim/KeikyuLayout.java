package msr3.railmod.sim;

import msr3.railmod.schedule.Departure;
import msr3.railmod.schedule.Line;
import msr3.railmod.schedule.Service;
import msr3.railmod.schedule.Stop;
import msr3.railmod.track.Anchor;
import msr3.railmod.track.DepotMarker;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Keikyu demo line: Shinagawa - Yokohama - Misakiguchi, double track, trains
 * turning back at both ends.
 *
 * <p>Down trains run east at z = 0, up trains west at z = 16. At each end one track is
 * for the locals and one for the limited express, with crossovers in front. Yokohama
 * has a side track each way where a local waits while the express passes. The sidings
 * behind Shinagawa are only where the trains first come from.
 */
public final class KeikyuLayout {
	/** Locals every ten minutes, so three of them take half an hour per round. */
	public static final int LOCAL_EVERY = 600;
	public static final int EXPRESS_EVERY = 1200;
	private static final int ROUND = 3 * LOCAL_EVERY;
	/** Seconds a local waits at Yokohama. */
	private static final int LOCAL_WAIT = 90;
	/** East end of the line, relative to the origin. */
	public static final int END = 7000;

	/** A platform area to build: x from-to and z from-to, relative to the origin block. */
	public record Platform(String station, int x0, int x1, int z0, int z1) {
	}

	public static final List<Platform> PLATFORMS = List.of(
			new Platform("品川", 48, 134, 2, 14),
			new Platform("横浜", 3088, 3172, -6, -2), new Platform("横浜", 3048, 3132, 18, 22),
			new Platform("三崎口", END - 134, END - 48, 2, 14));

	/** Models of one 4-car formation: end cars and middle cars of the pack, and its sign. */
	public record Train4(String name, String head, String middle, int sign) {
	}

	/** Three locals, then the express. */
	public static final List<Train4> TRAINS = List.of(
			new Train4("600形", "baru_keikyu_0600_mcp0", "baru_keikyu_0600_p1", 0),
			new Train4("1000形アルミ", "baru_keikyu_1000a_mc", "baru_keikyu_1000a_p0", 0),
			new Train4("1000形ステンレス", "baru_keikyu_1000s_mc", "baru_keikyu_1000s_p0", 0),
			new Train4("2100形", "baru_keikyu_2100_mc", "baru_keikyu_2100_p0", 2));

	private final TrackNetwork network;
	private final Vec origin;
	private final UUID creator;
	private final String rail;
	private final TrackLimits limits = new TrackLimits(20, 60);

	// platforms: "go" is where a trip starts, "end" where it arrives
	private UUID localGoDown;
	private UUID localEndDown;
	private UUID localGoUp;
	private UUID localEndUp;
	private UUID expressGoDown;
	private UUID expressEndDown;
	private UUID expressGoUp;
	private UUID expressEndUp;
	private UUID yokohamaDown;
	private UUID yokohamaUp;
	private UUID passDown;
	private UUID passUp;
	private UUID localSiding;
	private UUID expressSiding;

	private KeikyuLayout(TrackNetwork network, Vec origin, UUID creator, String rail) {
		this.network = network;
		this.origin = origin;
		this.creator = creator;
		this.rail = rail;
	}

	/**
	 * Lays the line and registers formations, line and services (without departures).
	 * models says whether the pack is there; without it the built-in car is used.
	 */
	public static void build(TrackNetwork network, Map<UUID, Formation> formations, Map<UUID, Line> lines,
			Map<UUID, Service> services, Vec origin, UUID creator, String rail, boolean models) throws TrackException {
		KeikyuLayout l = new KeikyuLayout(network, origin, creator, rail);
		l.track();
		for (int i = 0; i < TRAINS.size(); i++) {
			Train4 t = TRAINS.get(i);
			Formation formation = new Formation(UUID.randomUUID(), t.name(), 4,
					i < 3 ? l.localSiding : l.expressSiding, models ? t.head() : "", models ? t.middle() : "");
			formations.put(formation.id(), formation.withSign(models ? t.sign() : 0));
		}
		Line line = new Line(UUID.randomUUID(), 1, "京急線", "KK", 0xE60012, List.of("品川", "横浜", "三崎口"));
		lines.put(line.id(), line);
		add(services, "普通 三崎口ゆき", "普通", 0x333333,
				List.of(stop(l.localGoDown), new Stop(l.yokohamaDown, false, LOCAL_WAIT, -1), stop(l.localEndDown)));
		add(services, "普通 品川ゆき", "普通", 0x333333,
				List.of(stop(l.localGoUp), new Stop(l.yokohamaUp, false, LOCAL_WAIT, -1), stop(l.localEndUp)));
		add(services, "快特 三崎口ゆき", "快特", 0xE60012,
				List.of(stop(l.expressGoDown), new Stop(l.passDown, true, -1, -1), stop(l.expressEndDown)));
		add(services, "快特 品川ゆき", "快特", 0xE60012,
				List.of(stop(l.expressGoUp), new Stop(l.passUp, true, -1, -1), stop(l.expressEndUp)));
	}

	private static void add(Map<UUID, Service> services, String name, String type, int color, List<Stop> stops) {
		Service service = new Service(UUID.randomUUID(), 1, name, type, color, stops, List.of());
		services.put(service.id(), service);
	}

	private static Stop stop(UUID platform) {
		return new Stop(platform, false, -1, -1);
	}

	/**
	 * Fills the four services from 'first' to 'end' (service-day seconds). The times at
	 * the ends are chosen so that the express passes Yokohama, in both directions, in the
	 * middle of a local's wait there.
	 */
	public static void timetable(TrackNetwork network, Map<UUID, Formation> formations, Map<UUID, Service> services,
			int first, int end, TimetableCalculator.Settings settings) {
		List<Formation> trains = TRAINS.stream()
				.map(t -> formations.values().stream().filter(f -> f.name().equals(t.name())).findFirst().orElseThrow())
				.toList();
		Service down = service(services, "普通 三崎口ゆき");
		Service up = service(services, "普通 品川ゆき");
		Service fastDown = service(services, "快特 三崎口ゆき");
		Service fastUp = service(services, "快特 品川ゆき");
		Formation local = trains.get(0);
		Formation express = trains.get(3);

		var d = times(network, down.stops(), local, settings);
		var u = times(network, up.stops(), local, settings);
		var ed = times(network, fastDown.stops(), express, settings);
		var eu = times(network, fastUp.stops(), express, settings);
		int downRun = d.get(d.size() - 1).arrive();
		int upRun = u.get(u.size() - 1).arrive();
		int fastDownRun = ed.get(ed.size() - 1).arrive();
		int fastUpRun = eu.get(eu.size() - 1).arrive();
		// when the express would reach Yokohama: as if it stopped there, less the braking
		int passAfterDown = times(network, List.of(fastDown.stops().get(0), stop(down.stops().get(1).platform())),
				express, settings).get(1).arrive() - 10;
		int passAfterUp = times(network, List.of(fastUp.stops().get(0), stop(up.stops().get(1).platform())), express,
				settings).get(1).arrive() - 10;

		int expressDown = d.get(1).arrive() + LOCAL_WAIT / 2 - passAfterDown;
		// the stay at Misakiguchi decides the rest: take the one that leaves the most slack everywhere
		int stay = -1;
		int expressUp = 0;
		int slack = 0;
		// the express need not pass the waiting local exactly in the middle of its wait: a little before or after
		// will do, where the running times leave no other way
		for (int shift : new int[] {0, -15, 15, -30, 30}) {
		if (stay >= 0) {
			break;
		}
		for (int local3 = 120; local3 <= ROUND - downRun - upRun - 120; local3 += 10) {
			for (int k = 0; k < 2; k++) {
				int local1 = ROUND - downRun - upRun - local3;
				int leave = downRun + local3 + u.get(1).arrive() + LOCAL_WAIT / 2 + shift - passAfterUp + k * LOCAL_EVERY;
				int fast3 = Math.floorMod(leave - expressDown - fastDownRun, EXPRESS_EVERY);
				int fast1 = EXPRESS_EVERY - fastDownRun - fastUpRun - fast3;
				// a local must have left before the next one arrives at the same platform
				boolean fits = Math.max(local1, local3) <= LOCAL_EVERY - 60 && fast3 >= 90 && fast1 >= 90;
				int least = Math.min(Math.min(local1, local3), Math.min(fast3, fast1));
				if (fits && least > slack) {
					slack = least;
					stay = local3;
					expressUp = expressDown + fastDownRun + fast3;
				}
			}
		}
		}
		if (stay < 0) {
			throw new IllegalStateException("No timetable fits: runs " + downRun + "/" + upRun + ", express "
					+ fastDownRun + "/" + fastUpRun);
		}

		List<Departure> downs = new ArrayList<>();
		List<Departure> ups = new ArrayList<>();
		for (int n = 0; first + n * LOCAL_EVERY < end; n++) {
			int time = first + n * LOCAL_EVERY;
			UUID train = trains.get(n % 3).id();
			downs.add(new Departure(UUID.randomUUID(), time, train));
			ups.add(new Departure(UUID.randomUUID(), time + downRun + stay, train));
		}
		List<Departure> fastDowns = new ArrayList<>();
		List<Departure> fastUps = new ArrayList<>();
		for (int time = first; time < end; time += EXPRESS_EVERY) {
			fastDowns.add(new Departure(UUID.randomUUID(), time + expressDown, express.id()));
			fastUps.add(new Departure(UUID.randomUUID(), time + expressUp, express.id()));
		}
		services.put(down.id(), down.withDepartures(downs));
		services.put(up.id(), up.withDepartures(ups));
		services.put(fastDown.id(), fastDown.withDepartures(fastDowns));
		services.put(fastUp.id(), fastUp.withDepartures(fastUps));
	}

	private static List<TimetableCalculator.Entry> times(TrackNetwork network, List<Stop> stops, Formation formation,
			TimetableCalculator.Settings settings) {
		var entries = TimetableCalculator.calculate(network, stops, formation.length(), formation.spec(), settings);
		if (entries == null) {
			throw new IllegalStateException("The demo line has no route");
		}
		return entries;
	}

	private static Service service(Map<UUID, Service> services, String name) {
		return services.values().stream().filter(s -> s.name().equals(name)).findFirst().orElseThrow();
	}

	// track: every segment is laid eastwards, so FORWARD means east and BACKWARD west

	private Anchor anchor(double x, double z) {
		Vec at = origin.add(new Vec(x, 0, z));
		var node = network.nearestNode(at, 0.1);
		return node != null ? new Anchor(Anchor.Kind.NODE, node.position(), node.direction(), node.id())
				: new Anchor(Anchor.Kind.FREE, at, new Vec(1, 0, 0), null);
	}

	private TrackSegment lay(double x0, double z0, double x1, double z1) throws TrackException {
		Anchor from = anchor(x0, z0);
		return network.connect(from, anchor(x1, z1), limits, rail);
	}

	private void signals(TrackSegment segment, MarkerDirection direction, double... places) {
		for (double s : places) {
			network.putMarker(new SignalMarker(UUID.randomUUID(), segment.id(), s, direction, creator, 0));
		}
	}

	private UUID platform(TrackSegment segment, double s, MarkerDirection direction, String station, String number,
			DoorSide doors) {
		UUID id = UUID.randomUUID();
		network.putMarker(new StationMarker(id, segment.id(), s, direction, station, number, 100, doors, creator, 0));
		return id;
	}

	private UUID through(TrackSegment segment, double s, MarkerDirection direction) {
		UUID id = UUID.randomUUID();
		network.putMarker(new RouteMarker(id, segment.id(), s, direction, creator, 0));
		return id;
	}

	private UUID siding(TrackSegment segment, double s, String name, int capacity) {
		UUID id = UUID.randomUUID();
		network.putMarker(new DepotMarker(id, segment.id(), s, MarkerDirection.FORWARD, name, capacity, creator, 0, 100));
		return id;
	}

	/** Signals every few hundred metres along a long straight. */
	private void line(TrackSegment segment, double length, MarkerDirection direction) {
		int blocks = (int) Math.ceil(length / 300);
		for (int i = 1; i < blocks; i++) {
			signals(segment, direction, length * i / blocks);
		}
	}

	private void track() throws TrackException {
		MarkerDirection east = MarkerDirection.FORWARD;
		MarkerDirection west = MarkerDirection.BACKWARD;

		// Shinagawa: sidings, platforms (x 48-134), two crossovers
		TrackSegment local = lay(-120, 0, 150, 0);
		TrackSegment express = lay(-120, 16, 230, 16);
		lay(150, 0, 230, 16);
		TrackSegment shinagawaDown = lay(150, 0, 320, 0);
		lay(230, 16, 240, 16);
		lay(240, 16, 320, 0);
		localSiding = siding(local, 105, "品川車庫1", 3);
		expressSiding = siding(express, 105, "品川車庫2", 1);
		signals(local, east, 108, 256);
		signals(express, east, 108, 256);
		// beyond the arrival stops, so that an arriving train holds its way in
		signals(local, west, 160);
		signals(express, west, 160);
		localGoDown = platform(local, 250, east, "品川", "1", DoorSide.RIGHT);
		localEndUp = platform(local, 174, west, "品川", "1", DoorSide.RIGHT);
		expressGoDown = platform(express, 250, east, "品川", "2", DoorSide.LEFT);
		expressEndUp = platform(express, 174, west, "品川", "2", DoorSide.LEFT);
		signals(shinagawaDown, east, 20);

		// to Yokohama
		TrackSegment downWest = lay(320, 0, 3000, 0);
		TrackSegment upWest = lay(240, 16, 3000, 16);
		line(downWest, 2680, east);
		line(upWest, 2760, west);
		signals(upWest, west, 120);

		// Yokohama: the express goes straight on, locals stop on the side tracks
		TrackSegment downMain = lay(3000, 0, 3220, 0);
		lay(3000, 0, 3040, -8);
		TrackSegment downSide = lay(3040, -8, 3180, -8);
		lay(3180, -8, 3220, 0);
		TrackSegment upMain = lay(3000, 16, 3220, 16);
		lay(3000, 16, 3040, 24);
		TrackSegment upSide = lay(3040, 24, 3180, 24);
		lay(3180, 24, 3220, 16);
		yokohamaDown = platform(downSide, 130, east, "横浜", "1", DoorSide.RIGHT);
		yokohamaUp = platform(upSide, 10, west, "横浜", "2", DoorSide.LEFT);
		passDown = through(downMain, 110, east);
		passUp = through(upMain, 110, west);
		signals(downSide, east, 138);
		signals(downMain, east, 185);
		signals(upSide, west, 2);
		signals(upMain, west, 35);

		// to Misakiguchi
		TrackSegment downEast = lay(3220, 0, END - 240, 0);
		TrackSegment upEast = lay(3220, 16, END - 320, 16);
		line(downEast, END - 240 - 3220, east);
		line(upEast, END - 320 - 3220, west);
		signals(downEast, east, END - 240 - 3220 - 120);

		// Misakiguchi: the mirror image of Shinagawa without the sidings
		lay(END - 240, 0, END - 230, 0);
		TrackSegment express3 = lay(END - 230, 0, END, 0);
		lay(END - 320, 16, END - 240, 0);
		TrackSegment misakiUp = lay(END - 320, 16, END - 150, 16);
		lay(END - 230, 0, END - 150, 16);
		TrackSegment local3 = lay(END - 150, 16, END, 16);
		signals(misakiUp, west, 150);
		// departure signals, just ahead of a train standing at the platform
		signals(express3, west, 230 - 136);
		signals(local3, west, 150 - 136);
		signals(express3, east, 190);
		signals(local3, east, 110);
		localEndDown = platform(local3, 150 - 54, east, "三崎口", "1", DoorSide.LEFT);
		localGoUp = platform(local3, 150 - 130, west, "三崎口", "1", DoorSide.LEFT);
		expressEndDown = platform(express3, 230 - 54, east, "三崎口", "2", DoorSide.RIGHT);
		expressGoUp = platform(express3, 230 - 130, west, "三崎口", "2", DoorSide.RIGHT);
	}
}
