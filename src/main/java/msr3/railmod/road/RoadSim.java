package msr3.railmod.road;

import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Cars and buses driving along the roads: they keep their distance, obey signals, stop signs, crossings and bus
 * stops, take turns where roads cross, and leave at a despawn marker, their last stop or the road's end.
 */
public final class RoadSim {
	public static final double CRUISE = 40 / 3.6;
	private static final double ACCELERATE = 2;
	/** A bus with people standing pulls away gently. */
	private static final double BUS_ACCELERATE = 0.8;
	private static final double BRAKE = 3;
	/** Left between two vehicles standing nose to tail. */
	private static final double ROOM = 2;
	private static final double LOOK = 50;
	private static final double STOP_SECONDS = 1.5;
	private static final double DWELL_SECONDS = 10;
	/** The doors are shut this long before the bus leaves. */
	private static final double SHUT_SECONDS = 3.5;
	private static final double STUCK_SECONDS = 45;

	/** Something in the road that is not simulated here: a person, or a bus someone drives. */
	public record Obstacle(Vec position, double radius) {
	}

	/** What is closed right now (a red signal, a busy crosswalk, a lowered barrier), and what is in the way. */
	public record Surroundings(Predicate<RoadMarker> closed, List<Obstacle> obstacles) {
		public static final Surroundings CLEAR = new Surroundings(m -> false, List.of());
	}

	public static final class Car {
		/** The segment it is on, then those it will take. */
		final List<UUID> path = new ArrayList<>();
		double s;
		public double speed;
		/** For the lamps and doors that are seen. */
		public boolean doors;
		public boolean braking;
		/** The indicator: -1 left, 0 off, 1 right. */
		public int blink;
		/** Driven by hand: the driver works speed and doors and picks the way at forks, but stays on the road. */
		public boolean manual;
		/** 1 power, -1 brake, 0 neither. */
		public int throttle;
		/** Which way the driver wants at the next fork: -1 left, 0 as planned, 1 right. */
		public int wish;
		public final String vehicle;
		public final boolean bus;
		public final double length;
		/** A bus keeps to its way; others choose at each fork. */
		private boolean fixed;
		private final List<UUID> halts = new ArrayList<>();
		private final Set<UUID> served = new HashSet<>();
		private final Set<Integer> held = new HashSet<>();
		private double limit = CRUISE;
		private double waited;
		private double stuck;
		/** Where on the last piece of its way the depot is. */
		private double home;
		private UUID depot;
		/** Where it was after the last step, to find it again when the road under it is redrawn. */
		private Vec at;

		private Car(UUID segment, double s, String vehicle, boolean bus, double length) {
			path.add(segment);
			this.s = s;
			this.vehicle = vehicle;
			this.bus = bus;
			this.length = length;
		}

		public UUID segment() {
			return path.get(0);
		}

		public double s() {
			return s;
		}
	}

	private final List<Car> cars = new ArrayList<>();
	/** Who is in or about to enter each crossing, and from which side. */
	private final Map<Integer, Map<Car, Integer>> zones = new HashMap<>();
	private final Random random;

	public RoadSim(Random random) {
		this.random = random;
	}

	public List<Car> cars() {
		return cars;
	}

	/**
	 * After the roads changed: the crossings are numbered afresh, and a vehicle whose road was split or redrawn is
	 * put back on what lies where it was. A bus finds its way again from there.
	 */
	public void relaid(RoadLayout layout) {
		zones.clear();
		TrackNetwork roads = layout.roads();
		for (Car car : List.copyOf(cars)) {
			car.held.clear();
			boolean lost = car.path.stream().anyMatch(id -> roads.segment(id) == null);
			if (!lost) {
				continue;
			}
			var hit = car.at == null ? null : roads.nearestSegment(car.at, 1.5);
			if (hit == null) {
				remove(car);
			} else if (car.fixed && !car.manual) {
				reroute(layout, car, hit.segment(), hit.s());
			} else {
				car.path.clear();
				car.path.add(hit.segment());
				car.s = hit.s();
			}
		}
	}

	private boolean free(TrackNetwork roads, Vec point, double length) {
		for (Car other : cars) {
			if (roads.segment(other.segment()) != null
					&& position(roads, other).distance(point) < (length + other.length) / 2 + 6) {
				return false;
			}
		}
		return true;
	}

	/** Puts a car on the road nearest 'at', unless another is close by; null if it cannot. */
	public Car spawn(TrackNetwork roads, Vec at, String vehicle, boolean bus, double length) {
		var hit = roads.nearestSegment(at, 2);
		if (hit == null || !free(roads, roads.curve(hit.segment()).position(hit.s()), length)) {
			return null;
		}
		Car car = new Car(hit.segment(), hit.s(), vehicle, bus, length);
		car.speed = CRUISE / 2;
		cars.add(car);
		return car;
	}

	/** The way from the depot through the route's stops and back, and where the depot is; null if it is broken. */
	static List<UUID> path(RoadLayout layout, UUID depot, BusRoute route) {
		RoadLayout.Placed home = layout.marker(depot);
		if (home == null || route.stops().size() < 2) {
			return null;
		}
		List<RoadLayout.Placed> visits = new ArrayList<>();
		for (UUID id : route.stops()) {
			visits.add(layout.marker(id));
		}
		visits.add(home);
		List<UUID> path = new ArrayList<>();
		path.add(home.segment());
		RoadLayout.Placed from = home;
		for (RoadLayout.Placed to : visits) {
			if (to == null) {
				return null;
			}
			List<UUID> leg = layout.way(new RoadLayout.Point(from.segment(), from.s()),
					new RoadLayout.Point(to.segment(), to.s()));
			if (leg.isEmpty()) {
				return null;
			}
			path.addAll(leg.subList(1, leg.size()));
			from = to;
		}
		return path;
	}

	/** Sends a bus out of its depot on a route; null if the way is broken or the depot's exit is taken. */
	public Car spawnBus(RoadLayout layout, UUID depot, BusRoute route, String vehicle, double length) {
		List<UUID> path = path(layout, depot, route);
		if (path == null) {
			return null;
		}
		RoadLayout.Placed home = layout.marker(depot);
		if (!free(layout.roads(), layout.roads().curve(home.segment()).position(home.s()), length)) {
			return null;
		}
		Car car = new Car(home.segment(), home.s(), vehicle, true, length);
		car.path.clear();
		car.path.addAll(path);
		car.fixed = true;
		car.home = home.s();
		car.depot = depot;
		car.halts.addAll(route.stops());
		cars.add(car);
		return car;
	}

	/** A bus brought out by hand: it stands where it is put until driven. */
	public Car park(TrackNetwork roads, Vec at, String vehicle, double length) {
		var hit = roads.nearestSegment(at, 2);
		if (hit == null || !free(roads, roads.curve(hit.segment()).position(hit.s()), length)) {
			return null;
		}
		Car car = new Car(hit.segment(), hit.s(), vehicle, true, length);
		car.manual = true;
		car.at = roads.curve(hit.segment()).position(hit.s());
		cars.add(car);
		return car;
	}

	/** A driver takes the wheel, where the bus is. */
	public void takeOver(Car car) {
		car.manual = true;
		release(car);
	}

	/** The driver lets go: a bus on a route carries on from where it stands, finding its way again. */
	public void letGo(RoadLayout layout, Car car) {
		car.throttle = -1;
		car.wish = 0;
		if (car.fixed) {
			car.manual = false;
			car.doors = false;
			reroute(layout, car, car.segment(), car.s);
		}
	}

	/** Lays a bus's way afresh from a point: its remaining stops, then home. Takes it off if there is none. */
	private void reroute(RoadLayout layout, Car car, UUID segment, double s) {
		car.path.clear();
		car.path.add(segment);
		car.s = s;
		RoadLayout.Placed home = layout.marker(car.depot);
		if (home == null) {
			remove(car);
			return;
		}
		List<RoadLayout.Point> visits = new ArrayList<>();
		for (UUID halt : car.halts) {
			RoadLayout.Placed stop = layout.marker(halt);
			if (stop != null) {
				visits.add(new RoadLayout.Point(stop.segment(), stop.s()));
			}
		}
		visits.add(new RoadLayout.Point(home.segment(), home.s()));
		car.home = home.s();
		RoadLayout.Point from = new RoadLayout.Point(segment, s);
		for (RoadLayout.Point to : visits) {
			List<UUID> leg = layout.way(from, to);
			if (leg.isEmpty()) {
				remove(car);
				return;
			}
			car.path.addAll(leg.subList(1, leg.size()));
			from = to;
		}
	}

	public static Vec position(TrackNetwork roads, Car car) {
		return roads.curve(car.segment()).position(car.s);
	}

	public static Vec heading(TrackNetwork roads, Car car) {
		return roads.curve(car.segment()).tangent(car.s);
	}

	/** Takes a car out, giving up its crossings. */
	public void remove(Car car) {
		cars.remove(car);
		release(car);
	}

	private void release(Car car) {
		car.held.forEach(zone -> {
			var holders = zones.get(zone);
			if (holders != null) {
				holders.remove(car);
			}
		});
		car.held.clear();
	}

	public void step(RoadLayout layout, Surroundings around, double dt) {
		TrackNetwork roads = layout.roads();
		for (Car car : List.copyOf(cars)) {
			// the road under it was taken away
			if (roads.segment(car.segment()) == null) {
				remove(car);
			}
		}
		Map<Car, Vec> positions = new HashMap<>();
		for (Car car : cars) {
			plan(layout, car);
			car.at = position(roads, car);
			positions.put(car, car.at);
		}
		Map<Integer, Claim> wanted = priorityTraffic(layout);
		// those with the right of way choose first
		List<Car> order = new ArrayList<>(cars);
		order.sort(Comparator.comparingInt((Car c) -> -rank(layout, c.segment())));
		for (Car car : order) {
			drive(layout, around, car, positions, wanted, dt);
		}
	}

	/** Priority road before straight on and left turns, and those before right turns. */
	private static int rank(RoadLayout layout, UUID segment) {
		return layout.priority(segment) ? 2 : layout.turnsRight(segment) ? 0 : 1;
	}

	private record Claim(int side, int rank) {
	}

	/** The crossings that traffic with some right of way is coming up to. */
	private Map<Integer, Claim> priorityTraffic(RoadLayout layout) {
		Map<Integer, Claim> wanted = new HashMap<>();
		for (Car car : cars) {
			double offset = -car.s;
			for (UUID id : car.path) {
				if (offset > 30 || layout.roads().segment(id) == null) {
					break;
				}
				int rank = rank(layout, id);
				if (rank > 0) {
					for (var c : layout.conflicts(id)) {
						double distance = offset + c.s0();
						if (distance > 0 && distance < 30 && car.speed > 0.5) {
							Claim before = wanted.get(c.zone());
							if (before == null || before.rank() < rank) {
								wanted.put(c.zone(), new Claim(c.side(), rank));
							}
						}
					}
				}
				offset += layout.roads().curve(id).length();
			}
		}
		return wanted;
	}

	private void drive(RoadLayout layout, Surroundings around, Car car, Map<Car, Vec> positions,
			Map<Integer, Claim> wanted, double dt) {
		TrackNetwork roads = layout.roads();
		car.blink = blink(layout, car);
		if (car.manual) {
			steered(layout, around, car, positions, dt);
			return;
		}
		double front = car.length / 2;
		double braking = car.speed * car.speed / (2 * BRAKE);
		// how far it may go before it has to stand, and whether it stands for a good reason
		double clear = Math.min(inTheWay(layout, around, car, positions), 1000);
		boolean waiting = false;
		car.doors = false;
		record Rails(RoadMarker marker, double distance, double half) {
		}
		List<Rails> rails = new ArrayList<>();
		List<Double> lines = new ArrayList<>();
		double offset = -car.s;
		for (UUID id : car.path) {
			if (offset > LOOK) {
				break;
			}
			for (var placed : layout.markers(id)) {
				double distance = offset + placed.s() - front;
				RoadMarker marker = placed.marker();
				switch (marker.kind()) {
					case CROSSING -> rails.add(new Rails(marker, distance, marker.value() / 10.0));
					case CROSSING_STOP -> lines.add(distance);
					case SIGNAL, CROSSWALK -> {
						// too close to stop for a light that has just changed: carry on
						if (distance > -0.5 && distance >= braking * 0.5 - 0.5 && around.closed().test(marker)) {
							clear = Math.min(clear, Math.max(0, distance));
							waiting |= distance < 3;
						}
					}
					case STOP -> {
						if (distance > -1 && !car.served.contains(marker.id())) {
							clear = Math.min(clear, Math.max(0, distance));
							if (car.speed < 0.2 && distance < 1.5) {
								waiting = true;
								car.waited += dt;
								if (car.waited >= STOP_SECONDS) {
									car.served.add(marker.id());
									car.waited = 0;
								}
							}
						}
					}
					case BUS_STOP -> {
						if (!car.halts.isEmpty() && car.halts.get(0).equals(marker.id()) && distance > -front - 1) {
							clear = Math.min(clear, Math.max(0, distance));
							if (car.speed < 0.2 && distance < 1.5) {
								waiting = true;
								car.waited += dt;
								// open on arrival, shut a moment before leaving
								car.doors = car.waited > 0.5 && car.waited < DWELL_SECONDS - SHUT_SECONDS;
								if (car.waited >= DWELL_SECONDS) {
									car.halts.remove(0);
									car.waited = 0;
								}
							}
						}
					}
					default -> {
					}
				}
			}
			offset += roads.curve(id).length();
		}
		if (car.fixed && car.halts.isEmpty() && car.path.size() == 1 && car.s >= car.home - 1) {
			remove(car);
			return;
		}
		clear = Math.min(clear, crossings(layout, car, clear, braking, wanted));
		// level crossings last: whether the far side is free depends on all the rest
		for (Rails crossing : rails) {
			double near = crossing.distance() - crossing.half();
			double stop = near - 5.5;
			for (double line : lines) {
				if (line < near && line > near - 15) {
					stop = line;
				}
			}
			if (stop < -0.5) {
				// past the line: it goes on and gets off the rails
				continue;
			}
			UUID id = crossing.marker().id();
			if (!car.served.contains(id)) {
				clear = Math.min(clear, Math.max(0, stop));
				if (car.speed < 0.2 && stop < 1.5) {
					waiting = true;
					car.waited += dt;
					if (car.waited >= STOP_SECONDS) {
						car.served.add(id);
						car.waited = 0;
					}
				}
			} else if (around.closed().test(crossing.marker()) || clear < crossing.distance() + crossing.half() + 3 + car.length) {
				waiting |= around.closed().test(crossing.marker());
				clear = Math.min(clear, Math.max(0, stop));
			}
		}
		if (car.fixed && car.halts.isEmpty() && car.path.size() == 1) {
			clear = Math.min(clear, Math.max(0, car.home - car.s) + 1);
		}

		double target = Math.min(car.limit, Math.sqrt(2 * BRAKE * Math.max(0, clear - 0.2)));
		car.braking = target < car.speed - 0.05 || car.speed < 0.3;
		car.speed = target > car.speed ? Math.min(target, car.speed + (car.bus ? BUS_ACCELERATE : ACCELERATE) * dt)
				: Math.max(target, car.speed - 2.5 * BRAKE * dt);
		double moved = Math.min(car.speed * dt, Math.max(0, clear));
		car.s += moved;

		// markers passed in this step
		for (var placed : layout.markers(car.segment())) {
			if (placed.s() > car.s - moved && placed.s() <= car.s) {
				// round a loop the same sign and crossing are met again
				if (placed.marker().kind() == RoadMarker.Kind.STOP || placed.marker().kind() == RoadMarker.Kind.CROSSING) {
					car.served.remove(placed.marker().id());
				}
				if (placed.marker().kind() == RoadMarker.Kind.SPEED) {
					car.limit = placed.marker().value() / 3.6;
				} else if (placed.marker().kind() == RoadMarker.Kind.DESPAWN && !car.fixed) {
					remove(car);
					return;
				}
			}
		}
		while (car.s > roads.curve(car.segment()).length()) {
			if (car.path.size() < 2) {
				remove(car);
				return;
			}
			car.s -= roads.curve(car.segment()).length();
			car.path.remove(0);
		}
		car.at = position(roads, car);
		// a knot of cars all waiting for each other is cut by taking one away
		car.stuck = car.speed < 0.1 && !waiting && !car.bus ? car.stuck + dt : 0;
		if (car.stuck > STUCK_SECONDS) {
			remove(car);
		}
	}

	/** The indicator: on coming up to a fork where it does not go straight on, and while turning off. */
	private int blink(RoadLayout layout, Car car) {
		if (car.manual && car.wish != 0) {
			return car.wish;
		}
		TrackNetwork roads = layout.roads();
		if (car.path.size() > 1 && roads.curve(car.segment()).length() - car.s - car.length / 2 < 30) {
			List<UUID> onward = layout.onward(car.segment());
			UUID next = car.path.get(1);
			if (onward.size() > 1 && onward.contains(next)) {
				UUID straight = layout.straightest(onward);
				double aside = layout.turn(next) - layout.turn(straight);
				if (!next.equals(straight) && Math.abs(aside) > Math.toRadians(3)) {
					return aside > 0 ? 1 : -1;
				}
				if (Math.abs(layout.turn(next)) > Math.toRadians(30)) {
					return layout.turn(next) > 0 ? 1 : -1;
				}
			}
		}
		double turning = layout.turn(car.segment());
		// still on a short turning piece
		return Math.abs(turning) > Math.toRadians(30) && roads.curve(car.segment()).length() < 60 ? turning > 0 ? 1 : -1 : 0;
	}

	/** The next road for a hand-driven vehicle: the driver's side, else toward its next stop, else straight on. */
	private UUID choose(RoadLayout layout, Car car, UUID from, List<UUID> onward) {
		if (car.wish != 0 && from.equals(car.segment())) {
			Comparator<UUID> bend = Comparator.comparingDouble(layout::turn);
			return onward.stream().max(car.wish > 0 ? bend : bend.reversed()).orElseThrow();
		}
		RoadLayout.Placed stop = car.halts.isEmpty() ? layout.marker(car.depot) : layout.marker(car.halts.get(0));
		if (stop != null) {
			double end = layout.roads().curve(from).length();
			List<UUID> way = layout.way(new RoadLayout.Point(from, end), new RoadLayout.Point(stop.segment(), stop.s()));
			if (way.size() > 1 && onward.contains(way.get(1))) {
				return way.get(1);
			}
		}
		return layout.straightest(onward);
	}

	/** One step of a hand-driven bus: it moves along the road only. */
	private void steered(RoadLayout layout, Surroundings around, Car car, Map<Car, Vec> positions, double dt) {
		TrackNetwork roads = layout.roads();
		double rate = car.throttle > 0 ? BUS_ACCELERATE : car.throttle < 0 ? -4 : -0.4;
		car.speed = Math.max(0, Math.min(60 / 3.6, car.speed + rate * dt));
		if (car.doors) {
			car.speed = 0;
		}
		double clear = inTheWay(layout, around, car, positions);
		double moved = Math.min(car.speed * dt, Math.max(0, clear));
		if (clear <= 0) {
			car.speed = 0;
		}
		car.braking = car.throttle < 0 || car.speed < 0.3;
		car.s += moved;
		while (car.s > roads.curve(car.segment()).length()) {
			if (car.path.size() < 2) {
				// the end of the road
				car.s = roads.curve(car.segment()).length();
				car.speed = 0;
				break;
			}
			car.s -= roads.curve(car.segment()).length();
			car.path.remove(0);
		}
		car.at = position(roads, car);
		// standing at the next stop with the doors open counts as calling there
		if (!car.halts.isEmpty() && car.doors && car.speed == 0) {
			RoadLayout.Placed stop = layout.marker(car.halts.get(0));
			if (stop != null && car.at.distance(roads.curve(stop.segment()).position(stop.s())) < car.length / 2 + 3) {
				car.halts.remove(0);
			}
		}
		RoadLayout.Placed home = car.fixed && car.halts.isEmpty() ? layout.marker(car.depot) : null;
		if (home != null && car.segment().equals(home.segment()) && Math.abs(car.s - home.s()) < 1.5) {
			remove(car);
		}
	}

	/** Free distance to the nearest vehicle, person or driven bus on the way ahead. */
	private double inTheWay(RoadLayout layout, Surroundings around, Car car, Map<Car, Vec> positions) {
		TrackNetwork roads = layout.roads();
		Vec own = positions.get(car);
		Vec heading = heading(roads, car);
		List<Obstacle> near = new ArrayList<>();
		positions.forEach((other, at) -> {
			if (other != car && cars.contains(other) && at.distance(own) < LOOK
					&& (at.x() - own.x()) * heading.x() + (at.z() - own.z()) * heading.z() > 0) {
				near.add(new Obstacle(at, other.length / 2));
			}
		});
		for (Obstacle o : around.obstacles()) {
			if (o.position().distance(own) < LOOK
					&& (o.position().x() - own.x()) * heading.x() + (o.position().z() - own.z()) * heading.z() > 0) {
				near.add(o);
			}
		}
		if (near.isEmpty()) {
			return 1000;
		}
		// how far to the side counts as in the way
		double width = car.bus ? 1.4 : 1.1;
		double offset = -car.s;
		for (UUID id : car.path) {
			var curve = roads.curve(id);
			for (double s = Math.max(0, -offset); s <= curve.length() && offset + s < LOOK; s += 1) {
				Vec at = curve.position(s);
				for (Obstacle o : near) {
					if (Math.hypot(at.x() - o.position().x(), at.z() - o.position().z()) < width + Math.min(0.4, o.radius())
							&& Math.abs(at.y() - o.position().y()) < 3) {
						return Math.max(0, offset + s - car.length / 2 - o.radius() - ROOM);
					}
				}
			}
			offset += curve.length();
			if (offset >= LOOK) {
				break;
			}
		}
		return 1000;
	}

	/** Takes the right to cross what lies just ahead, or says how far to the line where it must wait. */
	private double crossings(RoadLayout layout, Car car, double clear, double braking, Map<Integer, Claim> wanted) {
		double front = car.length / 2;
		record Ahead(RoadLayout.Conflict conflict, double distance, int rank) {
		}
		List<Ahead> ahead = new ArrayList<>();
		Set<Integer> keep = new HashSet<>();
		double offset = -car.s;
		for (UUID id : car.path) {
			if (offset > LOOK) {
				break;
			}
			for (var c : layout.conflicts(id)) {
				if (offset + c.s1() + front < 0) {
					continue;
				}
				keep.add(c.zone());
				ahead.add(new Ahead(c, offset + c.s0() - front, rank(layout, id)));
			}
			offset += layout.roads().curve(id).length();
		}
		// behind it now
		car.held.removeIf(zone -> {
			if (keep.contains(zone)) {
				return false;
			}
			var holders = zones.get(zone);
			if (holders != null) {
				holders.remove(car);
			}
			return true;
		});
		ahead.sort(Comparator.comparingDouble(Ahead::distance));
		double reach = Math.max(8, braking + 4);
		for (int i = 0; i < ahead.size(); i++) {
			Ahead first = ahead.get(i);
			if (car.held.contains(first.conflict().zone())) {
				continue;
			}
			// not yet close, or it has to stand before it anyway
			if (first.distance() > reach || clear < first.distance()) {
				break;
			}
			// crossings close behind one another are taken together, so nothing waits in the middle
			List<Ahead> group = new ArrayList<>();
			double end = first.distance();
			for (int j = i; j < ahead.size() && ahead.get(j).distance() < end + 12; j++) {
				group.add(ahead.get(j));
				end = ahead.get(j).distance();
			}
			boolean free = group.stream().allMatch(a -> {
				int zone = a.conflict().zone();
				int side = a.conflict().side();
				var holders = zones.getOrDefault(zone, Map.of());
				boolean mine = holders.entrySet().stream().allMatch(h -> h.getKey() == car || h.getValue() == side);
				Claim claim = wanted.get(zone);
				boolean yield = claim != null && claim.side() != side && claim.rank() > a.rank();
				return a.distance() < 0 || mine && !yield;
			});
			if (!free) {
				return Math.max(0, first.distance());
			}
			for (Ahead a : group) {
				zones.computeIfAbsent(a.conflict().zone(), k -> new HashMap<>()).put(car, a.conflict().side());
				car.held.add(a.conflict().zone());
			}
		}
		return 1000;
	}

	/** Chooses the way far enough ahead, one of the roads leading on at each fork. */
	private void plan(RoadLayout layout, Car car) {
		TrackNetwork roads = layout.roads();
		// a redrawn road cuts the way where it no longer exists
		for (int i = 1; i < car.path.size(); i++) {
			if (roads.segment(car.path.get(i)) == null) {
				car.path.subList(i, car.path.size()).clear();
			}
		}
		if (car.manual) {
			// chosen afresh, so the driver can change their mind up to the fork
			car.path.subList(1, car.path.size()).clear();
		} else if (car.fixed) {
			return;
		}
		double ahead = -car.s;
		for (UUID id : car.path) {
			ahead += roads.curve(id).length();
		}
		while (ahead < LOOK && car.path.size() < 32) {
			List<UUID> onward = layout.onward(car.path.get(car.path.size() - 1));
			if (onward.isEmpty()) {
				break;
			}
			UUID next = car.manual ? choose(layout, car, car.path.get(car.path.size() - 1), onward)
					: onward.get(random.nextInt(onward.size()));
			car.path.add(next);
			ahead += roads.curve(next).length();
		}
	}
}
