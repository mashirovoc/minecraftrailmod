package msr3.railmod.sim;

import msr3.railmod.RailMod;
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
 * The Keisei main line demo: Ueno to Takasago, ten stations 650 to 800 m apart.
 *
 * <p>Down trains run east on z = 0, up trains west on z = 16. Senju-Ohashi, Aoto and
 * Takasago have two island platforms and four tracks (a stopping track and a through
 * track each way). Between Aoto and Takasago a siding holds a stabling track. Ueno,
 * Aoto and Takasago are four-track terminals, Aoto and Takasago turn trains back over a crossover west of
 * the station. Four services every 1000 seconds, each with as many trains of 4, 6 or 8 cars as it needs:
 * locals to Aoto (4) and to Takasago (6), a rapid (8) stopping at Ueno, Nippori, Senju-Ohashi,
 * Aoto and Takasago, a limited express (8) stopping at Ueno, Nippori, Aoto and Takasago. At
 * Senju-Ohashi the locals wait on the stopping track while the limited express passes.
 */
public final class KeiseiLayout {
	public static final int EVERY = 1000;
	private static final int MIN_STAY = 100;
	/** Seconds a train needs to go from the Aoto platform to the stabling track and be ready. */
	private static final int REPOSITION = 300;
	private static final int LOCAL_WAIT = 120;
	/** Half a platform: the platforms are 190 m, enough for eight cars. */
	private static final int HALF = 95;

	public static final String[] NAMES = {"上野", "日暮里", "新三河島", "町屋", "千住大橋", "京成関屋", "堀切菖蒲園", "お花茶屋", "青砥", "高砂"};
	public static final String[] READINGS = {"うえの", "にっぽり", "しんみかわしま", "まちや", "せんじゅおおはし", "けいせいせきや",
			"ほりきりしょうぶえん", "おはなぢゃや", "あおと", "たかさご"};
	public static final String[] ROMAJI = {"Ueno", "Nippori", "Shin-Mikawashima", "Machiya", "Senju-Ohashi", "Keisei-Sekiya",
			"Horikiri-Shobuen", "Ohanajaya", "Aoto", "Takasago"};
	/** Where each station's platforms are centred, in metres east of Ueno. */
	public static final int[] CENTRE = {0, 700, 1350, 2000, 2650, 3350, 4000, 4700, 5400, 6200};
	private static final int UENO = 0;
	private static final int SENJU = 4;
	private static final int AOTO = 8;
	private static final int TAKASAGO = 9;
	/** East end of the track. */
	public static final int END = 6340;

	public static final List<KeikyuLayout.Platform> PLATFORMS = platforms();

	private static List<KeikyuLayout.Platform> platforms() {
		List<KeikyuLayout.Platform> list = new ArrayList<>();
		for (int i = 0; i < NAMES.length; i++) {
			int c = CENTRE[i];
			if (i == UENO || i == SENJU || i == AOTO || i == TAKASAGO) {
				list.add(new KeikyuLayout.Platform(NAMES[i], c - HALF, c + HALF, -6, -2));
				list.add(new KeikyuLayout.Platform(NAMES[i], c - HALF, c + HALF, 18, 22));
			} else {
				list.add(new KeikyuLayout.Platform(NAMES[i], c - HALF, c + HALF, 2, 14));
			}
		}
		return List.copyOf(list);
	}

	public record Group(String key, String type, int color, int cars, String head, String middle) {
	}

	public static final List<Group> GROUPS = List.of(
			new Group("普通青砥", "普通", 0x2E7D32, 4, "baru_keikyu_0600_mcp0", "baru_keikyu_0600_p1"),
			new Group("普通高砂", "普通", 0x2E7D32, 6, "skeisei_N811", "skeisei_N812"),
			new Group("快速", "快速", 0xF58220, 8, "baru_keikyu_1000s_mc", "baru_keikyu_1000s_p0"),
			new Group("特急", "特急", 0xE60012, 8, "baru_keikyu_2100_mc", "baru_keikyu_2100_p0"));

	private final TrackNetwork network;
	private final Vec origin;
	private final UUID creator;
	private final String rail;
	private final TrackLimits limits = new TrackLimits(20, 60);

	/** Straight segments by z, for putting markers at an x. */
	private record Straight(double z, double x0, double x1, TrackSegment segment) {
	}

	private final List<Straight> straights = new ArrayList<>();
	private final Map<String, UUID> marks = new LinkedHashMap<>();
	/** Train length by service, for placing the markers where the front stops. */
	private final double[] lengths = new double[4];
	private UUID depotNorth;
	private UUID depotSouth;
	private UUID depotSideN;
	private UUID depotSideS;

	private KeiseiLayout(TrackNetwork network, Vec origin, UUID creator, String rail) {
		this.network = network;
		this.origin = origin;
		this.creator = creator;
		this.rail = rail;
	}

	/**
	 * Lays the line and registers formations, line and services (without departures).
	 * models says whether the packs are there; without them the built-in car is used.
	 */
	public static void build(TrackNetwork network, Map<UUID, Formation> formations, Map<UUID, Line> lines,
			Map<UUID, Service> services, Vec origin, UUID creator, String rail, boolean models) throws TrackException {
		KeiseiLayout l = new KeiseiLayout(network, origin, creator, rail);
		for (int g = 0; g < GROUPS.size(); g++) {
			Group group = GROUPS.get(g);
			l.lengths[g] = new Formation(UUID.randomUUID(), "", group.cars(), UUID.randomUUID(), models ? group.head() : "",
					models ? group.middle() : "").length();
		}
		l.track();
		for (int g = 0; g < GROUPS.size(); g++) {
			Group group = GROUPS.get(g);
			for (int n = 1; n <= 1; n++) {
				Formation formation = new Formation(UUID.randomUUID(), group.key() + n, group.cars(),
						new UUID[] {l.depotSideN, l.depotNorth, l.depotSouth, l.depotSideS}[g], models ? group.head() : "", models ? group.middle() : "");
				formations.put(formation.id(), formation);
			}
		}
		Line line = new Line(UUID.randomUUID(), 1, "京成本線", "KS", 0x0057B8, List.of(NAMES));
		lines.put(line.id(), line);
		for (Group group : GROUPS) {
			add(services, group.key() + " 下り", group, l.stops(group, true));
			add(services, group.key() + " 上り", group, l.stops(group, false));
		}
	}

	private static void add(Map<UUID, Service> services, String name, Group group, List<Stop> stops) {
		Service service = new Service(UUID.randomUUID(), 1, name, group.type(), group.color(), stops, List.of());
		services.put(service.id(), service);
	}

	private Stop stop(String key) {
		return new Stop(marks.get(key), false, -1, -1);
	}

	private Stop wait(String key, int seconds) {
		return new Stop(marks.get(key), false, seconds, -1);
	}

	private Stop pass(String key) {
		return new Stop(marks.get(key), true, -1, -1);
	}

	/** Every station of 'from' to 'to' on the simple platforms, in the given direction. */
	private void between(List<Stop> stops, boolean down, int from, int to, int... skip) {
		for (int i = from; i != to; i += down ? 1 : -1) {
			boolean skipped = false;
			for (int s : skip) {
				skipped |= s == i;
			}
			if (skipped) {
				continue;
			}
			stops.add(stop((down ? "D" : "U") + i));
		}
	}

	private List<Stop> stops(Group group, boolean down) {
		List<Stop> s = new ArrayList<>();
		switch (group.key()) {
			case "普通青砥" -> {
				if (down) {
					s.add(stop("UenoGoN"));
					for (int i = 1; i < AOTO; i++) {
						s.add(i == SENJU ? wait("DSide" + SENJU, LOCAL_WAIT) : stop("D" + i));
					}
					s.add(stop("AotoEnd"));
				} else {
					s.add(stop("Stabling"));
					s.add(stop("USide" + AOTO));
					for (int i = AOTO - 1; i > UENO; i--) {
						s.add(i == SENJU ? wait("USide" + SENJU, LOCAL_WAIT) : stop("U" + i));
					}
					s.add(stop("UenoEndN"));
				}
			}
			case "普通高砂" -> {
				if (down) {
					s.add(stop("UenoGo0"));
					for (int i = 1; i < AOTO; i++) {
						s.add(i == SENJU ? stop("DMain" + SENJU) : stop("D" + i));
					}
					s.add(stop("DMain" + AOTO));
					s.add(stop("TakasagoEndSide1"));
				} else {
					s.add(stop("TakasagoGoSide1"));
					s.add(stop("UMain" + AOTO));
					for (int i = AOTO - 1; i > UENO; i--) {
						s.add(i == SENJU ? stop("UMain" + SENJU) : stop("U" + i));
					}
					s.add(stop("UenoEnd0"));
				}
			}
			case "快速" -> {
				if (down) {
					s.add(stop("UenoGo16"));
					s.add(stop("D1"));
					s.add(stop("DMain" + SENJU));
					s.add(stop("DMain" + AOTO));
					s.add(stop("TakasagoEndMain"));
				} else {
					s.add(stop("TakasagoGoMain"));
					s.add(stop("UMain" + AOTO));
					s.add(stop("UMain" + SENJU));
					s.add(stop("U1"));
					s.add(stop("UenoEnd16"));
				}
			}
			default -> {
				if (down) {
					s.add(stop("UenoGoS"));
					s.add(stop("D1"));
					s.add(pass("PassDown"));
					s.add(stop("DMain" + AOTO));
					s.add(stop("TakasagoEndSide3"));
				} else {
					s.add(stop("TakasagoGoSide3"));
					s.add(stop("UMain" + AOTO));
					s.add(pass("PassUp"));
					s.add(stop("U1"));
					s.add(stop("UenoEndS"));
				}
			}
		}
		return s;
	}

	/**
	 * Fills the services from 'first' to 'end' (service-day seconds). The limited express
	 * passes Senju-Ohashi, in both directions, in the middle of the Aoto local's wait there;
	 * the other two services start at the times that keep trains off each other's platforms.
	 * Trains are added as a service needs them to come round again in time.
	 */
	public static void timetable(TrackNetwork network, Map<UUID, Formation> formations, Map<UUID, Service> services,
			int first, int end, TimetableCalculator.Settings settings) {
		Service[] down = new Service[4];
		Service[] up = new Service[4];
		int[] downRun = new int[4];
		int[] upRun = new int[4];
		int[] count = new int[4];
		List<List<TimetableCalculator.Entry>> d = new ArrayList<>();
		List<List<TimetableCalculator.Entry>> u = new ArrayList<>();
		List<List<Formation>> fleets = new ArrayList<>();
		for (int g = 0; g < 4; g++) {
			Group group = GROUPS.get(g);
			down[g] = service(services, group.key() + " 下り");
			up[g] = service(services, group.key() + " 上り");
			Formation proto = formation(formations, group.key() + 1);
			try {
				try {
					d.add(times(network, down[g].stops(), proto, settings));
				} catch (IllegalStateException e) {
					for (int i = 1; i < down[g].stops().size(); i++) {
						try {
							times(network, down[g].stops().subList(i - 1, i + 1), proto, settings);
						} catch (IllegalStateException x) {
							throw new IllegalStateException("down leg " + i + " has no route");
						}
					}
					throw e;
				}
				try {
					u.add(times(network, up[g].stops(), proto, settings));
				} catch (IllegalStateException e) {
					for (int i = 1; i < up[g].stops().size(); i++) {
						try {
							times(network, up[g].stops().subList(i - 1, i + 1), proto, settings);
						} catch (IllegalStateException x) {
							StringBuilder ok = new StringBuilder();
							for (var s : services.values()) {
								for (Stop p : s.stops()) {
									try {
										times(network, List.of(up[g].stops().get(i - 1), p), proto, settings);
										ok.append(s.name()).append("#").append(s.stops().indexOf(p)).append(" ");
									} catch (IllegalStateException z) {
										// not reachable
									}
								}
							}
							throw new IllegalStateException("up leg " + i + " has no route; reachable: " + ok);
						}
					}
					throw e;
				}
			} catch (IllegalStateException e) {
				throw new IllegalStateException(group.key() + ": " + e.getMessage(), e);
			}
			downRun[g] = d.get(g).get(d.get(g).size() - 1).arrive();
			upRun[g] = u.get(g).get(u.get(g).size() - 1).arrive();
			// enough trains to come round again, one more for the limited express which rests where it must
			count[g] = (int) Math.ceil((downRun[g] + upRun[g] + (g == 0 ? REPOSITION + MIN_STAY : 2 * MIN_STAY)) / (double) EVERY);
			List<Formation> fleet = new ArrayList<>();
			for (int n = 1; n <= count[g]; n++) {
				String name = group.key() + n;
				Formation formation = formations.values().stream().filter(f -> f.name().equals(name)).findFirst()
						.orElse(null);
				if (formation == null) {
					formation = new Formation(UUID.randomUUID(), group.key() + n, proto.units(), proto.depot(), proto.sign(), proto.limit());
					formations.put(formation.id(), formation);
				}
				fleet.add(formation);
			}
			fleets.add(fleet);
		}
		int[] layover = new int[4];
		for (int g = 0; g < 4; g++) {
			layover[g] = count[g] * EVERY - downRun[g] - upRun[g];
		}
		// when the limited express would reach Senju-Ohashi if it stopped, less the braking
		Formation express = fleets.get(3).get(0);
		int passAfterDown = times(network, List.of(down[3].stops().get(0), down[3].stops().get(1), down[2].stops().get(2)), express, settings).get(2).arrive() - 10;
		int passAfterUp = times(network, List.of(up[3].stops().get(0), up[3].stops().get(1), up[2].stops().get(2)), express,
				settings).get(2).arrive() - 10;

		// the Aoto local leaves Ueno at 0; it waits at Senju-Ohashi's stopping track and the express passes then
		int arriveSenju = d.get(0).get(SENJU).arrive();
		int[] offset = {0, 0, 0, arriveSenju + LOCAL_WAIT / 2 - passAfterDown};
		int[] stay = new int[4];
		stay[1] = layover[1] / 2;
		stay[2] = layover[2] / 2;
		// up: the Aoto local's rest at Aoto is chosen so that the express passes in the middle of its wait
		boolean aligned = false;
		for (int a = REPOSITION; a <= layover[0] - MIN_STAY && !aligned; a += 10) {
			int arriveUp = offset[0] + downRun[0] + a + u.get(0).get(AOTO - SENJU + 1).arrive();
			int need = Math.floorMod(arriveUp + LOCAL_WAIT / 2 - passAfterUp - (offset[3] + downRun[3]), EVERY);
			for (int e = need; e <= layover[3] - MIN_STAY; e += EVERY) {
				if (e >= MIN_STAY) {
					aligned = true;
					stay[0] = a;
					stay[3] = e;
					break;
				}
			}
		}
		if (!aligned) {
			// no alignment possible: rest in the middle of what is allowed
			stay[0] = Math.max(REPOSITION, layover[0] / 2);
			stay[3] = layover[3] / 2;
			RailMod.LOGGER.warn("Keisei timetable: the express cannot pass the local at Senju-Ohashi going up");
		}
		// the Ueno track and the far track each service rests on
		String[] nearTrack = {"N", "M0", "M16", "S"};
		String[] farTrack = {"Stabling", "TakasagoSide", "TakasagoMain", "TakasagoSide"};
		int bestB = 0;
		int bestQ = 0;
		long best = Long.MAX_VALUE;
		for (int b = 0; b < EVERY; b += 30) {
			for (int q = 0; q < EVERY; q += 30) {
				offset[1] = b;
				offset[2] = q;
				long cost = 0;
				for (int i = 0; i < 4; i++) {
					for (int j = i + 1; j < 4; j++) {
						if (nearTrack[i].equals(nearTrack[j])) {
							cost += circular(offset[i] + downRun[i] + stay[i] + upRun[i], layover[i] - stay[i],
									offset[j] + downRun[j] + stay[j] + upRun[j], layover[j] - stay[j]);
						}
						if (farTrack[i].equals(farTrack[j])) {
							cost += circular(offset[i] + downRun[i], stay[i], offset[j] + downRun[j], stay[j]);
						}
						// two trains leaving Ueno together, or reaching the same station together
						cost += Math.max(0, 120 - Math.abs(Math.floorMod(offset[i] - offset[j] + EVERY / 2, EVERY) - EVERY / 2)) * 4L;
					}
				}
				// the middle track at Senju-Ohashi: the Takasago local, the rapid and the passing express use it
				int[] atDown = {0, b + d.get(1).get(SENJU).arrive(), q + d.get(2).get(2).arrive(), offset[3] + passAfterDown + 10};
				int[] atUp = {0, b + downRun[1] + stay[1] + u.get(1).get(5).arrive(), q + downRun[2] + stay[2] + u.get(2).get(2).arrive(),
						offset[3] + downRun[3] + stay[3] + passAfterUp + 10};
				for (int i = 1; i < 4; i++) {
					for (int j = i + 1; j < 4; j++) {
						cost += 3 * (circular(atDown[i] - 30, 90, atDown[j] - 30, 90) + circular(atUp[i] - 30, 90, atUp[j] - 30, 90));
					}
				}
				if (cost < best) {
					best = cost;
					bestB = b;
					bestQ = q;
				}
			}
		}
		offset[1] = bestB;
		offset[2] = bestQ;
		RailMod.LOGGER.info("Keisei timetable: trains {}, rest {}, starts {}, overlap cost {}", java.util.Arrays.toString(count),
				java.util.Arrays.toString(stay), java.util.Arrays.toString(offset), best);
		for (int g = 0; g < 4; g++) {
			List<Departure> downs = new ArrayList<>();
			List<Departure> ups = new ArrayList<>();
			for (int n = 0; first + offset[g] + n * EVERY < end; n++) {
				int time = first + offset[g] + n * EVERY;
				UUID train = fleets.get(g).get(n % count[g]).id();
				downs.add(new Departure(UUID.randomUUID(), time, train));
				ups.add(new Departure(UUID.randomUUID(), time + downRun[g] + stay[g], train));
			}
			services.put(down[g].id(), down[g].withDepartures(downs));
			services.put(up[g].id(), up[g].withDepartures(ups));
		}
	}

	/** How long two stays, repeating every headway, are on the same track together. */
	private static long circular(int start1, int length1, int start2, int length2) {
		long total = 0;
		int s1 = Math.floorMod(start1, EVERY);
		int s2 = Math.floorMod(start2, EVERY);
		for (int shift = -1; shift <= 1; shift++) {
			total += Math.max(0, Math.min(s1 + length1, s2 + shift * EVERY + length2) - Math.max(s1, s2 + shift * EVERY));
		}
		return total;
	}

	private static List<TimetableCalculator.Entry> times(TrackNetwork network, List<Stop> stops, Formation formation,
			TimetableCalculator.Settings settings) {
		var entries = TimetableCalculator.calculate(network, stops, formation.length(), formation.spec(), settings);
		if (entries == null) {
			throw new IllegalStateException("The Keisei demo line has no route");
		}
		return entries;
	}

	private static Service service(Map<UUID, Service> services, String name) {
		return services.values().stream().filter(s -> s.name().equals(name)).findFirst().orElseThrow();
	}

	private static Formation formation(Map<UUID, Formation> formations, String name) {
		return formations.values().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
	}

	// ---- track: every segment is laid eastwards, so FORWARD means east and BACKWARD west ----

	private Anchor anchor(double x, double z) {
		Vec at = origin.add(new Vec(x, 0, z));
		var node = network.nearestNode(at, 0.1);
		return node != null ? new Anchor(Anchor.Kind.NODE, node.position(), node.direction(), node.id())
				: new Anchor(Anchor.Kind.FREE, at, new Vec(1, 0, 0), null);
	}

	private TrackSegment lay(double x0, double z0, double x1, double z1) throws TrackException {
		TrackSegment segment = network.connect(anchor(x0, z0), anchor(x1, z1), limits, rail);
		if (z0 == z1) {
			straights.add(new Straight(z0, x0, x1, segment));
		}
		return segment;
	}

	/** The straight at z that holds x, with a few metres to spare. */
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

	/**
	 * A platform track where a train of a service (group) ends and starts again: the end marker, facing west, and
	 * the start marker, facing east, are half its length either side of x.
	 */
	private void terminal(String goKey, String endKey, double z, double x, int group, int station, String number,
			DoorSide doors) {
		double half = lengths[group] / 2;
		// trains come in from the east at Ueno (the line ends in the west) and from the west at Takasago
		boolean fromEast = station == UENO;
		platform(endKey, z, fromEast ? x - half : x + half, fromEast ? MarkerDirection.BACKWARD : MarkerDirection.FORWARD, station,
				number, doors);
		platform(goKey, z, fromEast ? x + half : x - half, fromEast ? MarkerDirection.FORWARD : MarkerDirection.BACKWARD, station,
				number, doors);
	}

	private void through(String key, double z, double x, MarkerDirection direction) {
		Straight s = at(z, x);
		UUID id = UUID.randomUUID();
		network.putMarker(new RouteMarker(id, s.segment().id(), x - s.x0(), direction, creator, 0));
		marks.put(key, id);
	}

	private UUID depot(double z, double x, String name, int capacity) {
		Straight s = at(z, x);
		UUID id = UUID.randomUUID();
		network.putMarker(new DepotMarker(id, s.segment().id(), x - s.x0(), MarkerDirection.FORWARD, name, capacity,
				creator, 0, 200));
		return id;
	}

	/** Signals along a straight so that no block is much longer than 300 m. */
	private void fill(double z, double from, double to, MarkerDirection direction) {
		int blocks = (int) Math.ceil((to - from) / 300);
		for (int i = 1; i < blocks; i++) {
			signal(z, from + (to - from) * i / blocks, direction);
		}
	}

	private void track() throws TrackException {
		MarkerDirection east = MarkerDirection.FORWARD;
		MarkerDirection west = MarkerDirection.BACKWARD;
		int c;

		// Ueno: two islands and four tracks (platforms x -95..95), depots behind on the two inner tracks,
		// two crossovers east of the platforms. The stopping tracks z = -8 and 24 join the inner ones at x = 140.
		lay(-420, 0, 140, 0);
		lay(140, 0, 200, 0);
		lay(200, 0, 280, 0);
		lay(-420, 16, 140, 16);
		lay(140, 16, 200, 16);
		lay(200, 16, 280, 16);
		// a crossing: trains can change tracks either way
		lay(200, 0, 280, 16);
		lay(200, 16, 280, 0);
		lay(-260, -8, 100, -8);
		lay(100, -8, 140, 0);
		lay(-260, 24, 100, 24);
		lay(100, 24, 140, 16);
		// each service starts from a depot on its own track, so that its first run needs no shunting
		depotNorth = depot(0, -250, "上野車庫2", 4);
		depotSouth = depot(16, -250, "上野車庫3", 4);
		depotSideN = depot(-8, -100, "上野車庫1", 4);
		depotSideS = depot(24, -100, "上野車庫4", 4);
		for (double z : new double[] {0, 16}) {
			signal(z, -150, east);
			signal(z, 101, east);
			signal(z, -103, west);
		}
		for (double z : new double[] {-8, 24}) {
			signal(z, 97, east);
			signal(z, -101, west);
		}
		// markers are where the front stops. A train that ends here and starts again has its two markers a
		// train length apart, round the middle of the platform, so changing ends does not move it
		terminal("UenoGoN", "UenoEndN", -8, 0, 0, UENO, "1", DoorSide.RIGHT);
		terminal("UenoGo0", "UenoEnd0", 0, 0, 1, UENO, "2", DoorSide.LEFT);
		terminal("UenoGo16", "UenoEnd16", 16, 0, 2, UENO, "3", DoorSide.RIGHT);
		terminal("UenoGoS", "UenoEndS", 24, 0, 3, UENO, "4", DoorSide.LEFT);

		// to Senju-Ohashi
		lay(280, 0, CENTRE[SENJU] - 210, 0);
		lay(280, 16, CENTRE[SENJU] - 210, 16);
		for (int i = 1; i < SENJU; i++) {
			simple(i);
		}
		// Senju-Ohashi: two islands, stopping tracks outside, through tracks inside
		fourTracks(SENJU);
		through("PassDown", 0, CENTRE[SENJU], east);
		through("PassUp", 16, CENTRE[SENJU], west);
		// Senju-Ohashi to Aoto: plain double track, no points
		lay(CENTRE[SENJU] + 210, 0, CENTRE[AOTO] - 210, 0);
		lay(CENTRE[SENJU] + 210, 16, CENTRE[AOTO] - 210, 16);
		signal(16, CENTRE[SENJU] + 225, west);
		for (int i = SENJU + 1; i < AOTO; i++) {
			simple(i);
		}
		fourTracks(AOTO);
		marks.put("AotoEnd", marks.get("DSide" + AOTO));
		c = CENTRE[AOTO];

		// Aoto to Takasago, with the stabling siding branching off at x = 5780
		lay(CENTRE[AOTO] + 210, 0, 5650, 0);
		lay(CENTRE[AOTO] + 210, 16, 5650, 16);
		// a crossing east of Aoto: trains that end there go on to the stabling track and come back on the up side
		lay(5650, 0, 5730, 0);
		lay(5650, 16, 5730, 16);
		lay(5650, 16, 5730, 0);
		lay(5730, 0, 5780, 0);
		lay(5730, 16, 5900, 16);
		signal(0, 5635, east);
		signal(16, 5745, west);
		signal(16, CENTRE[AOTO] + 225, west);
		lay(5780, 0, 5820, -14);
		lay(5820, -14, 6020, -14);
		Straight siding = at(-14, 5900);
		UUID stabling = UUID.randomUUID();
		network.putMarker(new StationMarker(stabling, siding.segment().id(), 5920 - siding.x0(), MarkerDirection.BOTH,
				"留置線", "1", HALF * 2, DoorSide.RIGHT, creator, 0, true));
		marks.put("Stabling", stabling);
		lay(5780, 0, 5900, 0);
		// Takasago: the same crossing west of the station
		lay(5900, 0, 5980, 0);
		lay(5900, 16, 5980, 16);
		lay(5900, 16, 5980, 0);
		lay(5900, 0, 5980, 16);
		lay(5980, 0, CENTRE[TAKASAGO] - 170, 0);
		lay(5980, 16, CENTRE[TAKASAGO] - 170, 16);
		signal(0, 5975, east);
		signal(0, 6005, west);
		// Takasago: the same four tracks, dead ends at x = 6340
		fourTracks(TAKASAGO);
		c = CENTRE[TAKASAGO];
		terminal("TakasagoGoSide1", "TakasagoEndSide1", -8, c, 1, TAKASAGO, "1", DoorSide.RIGHT);
		terminal("TakasagoGoSide3", "TakasagoEndSide3", -8, c, 3, TAKASAGO, "1", DoorSide.RIGHT);
		terminal("TakasagoGoMain", "TakasagoEndMain", 0, c, 2, TAKASAGO, "2", DoorSide.LEFT);
		signal(-8, c - 101, west);
		oneWay();
	}

	/**
	 * Direction markers on the mains between the stations: trains are only planned the right way along them,
	 * so the double track stays double. The short pieces trains cross over or back out on are left free.
	 */
	private void oneWay() {
		for (Straight s : straights) {
			boolean main = s.x0() >= 280 && s.x1() <= 5980 && (s.z() == 0 || s.z() == 16);
			// the track west of the stabling siding is where trains come back from it
			boolean backOut = s.z() == 0 && s.x0() == 5730 && s.x1() == 5780;
			if (main && !backOut) {
				network.putMarker(new DirectionMarker(UUID.randomUUID(), s.segment().id(), (s.x1() - s.x0()) / 2,
						s.z() == 0 ? MarkerDirection.FORWARD : MarkerDirection.BACKWARD, creator, 0));
			}
		}
	}

	/** A station with an island platform between the two mains. */
	private void simple(int i) {
		int c = CENTRE[i];
		platform("D" + i, 0, c + HALF, MarkerDirection.FORWARD, i, "1", DoorSide.RIGHT);
		platform("U" + i, 16, c - HALF, MarkerDirection.BACKWARD, i, "2", DoorSide.LEFT);
		signal(0, c - 150, MarkerDirection.FORWARD);
		signal(0, c + 101, MarkerDirection.FORWARD);
		signal(16, c + 150, MarkerDirection.BACKWARD);
		signal(16, c - 101, MarkerDirection.BACKWARD);
	}

	/**
	 * Two island platforms, four tracks: x from c-210 to c+210 are the turnouts. At
	 * Takasago the tracks end after the platforms instead of rejoining.
	 */
	private void fourTracks(int i) throws TrackException {
		MarkerDirection east = MarkerDirection.FORWARD;
		MarkerDirection west = MarkerDirection.BACKWARD;
		int c = CENTRE[i];
		boolean terminal = i == TAKASAGO;
		int w = terminal ? c - 170 : c - 210;
		int e = c + 210;
		// the mains first, as straight tracks through the whole station (Takasago: to the end)
		if (terminal) {
			lay(w, 0, END, 0);
			lay(w, 16, END, 16);
		} else {
			lay(w, 0, e, 0);
			lay(w, 16, e, 16);
		}
		// down stopping track, north of the platform
		lay(w, 0, w + 40, -8);
		lay(w + 40, -8, terminal ? END : e - 40, -8);
		// up stopping track, south
		lay(w, 16, w + 40, 24);
		lay(w + 40, 24, terminal ? END : e - 40, 24);
		if (!terminal) {
			lay(e - 40, -8, e, 0);
			lay(e - 40, 24, e, 16);
		}
		platform("DSide" + i, -8, c + HALF, east, i, "1", DoorSide.RIGHT);
		platform("DMain" + i, 0, c + HALF, east, i, "2", DoorSide.LEFT);
		platform("UMain" + i, 16, c - HALF, west, i, "3", DoorSide.RIGHT);
		platform("USide" + i, 24, c - HALF, west, i, "4", DoorSide.LEFT);
		signal(-8, c + 101, east);
		signal(0, c + 101, east);
		signal(24, c - 101, west);
		signal(16, c - 101, west);
		if (!terminal) {
			signal(0, c - 225, east);
		}
	}
}
