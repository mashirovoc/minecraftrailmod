package msr3.railmod.road;

import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Vehicles driving along the roads: they keep their distance and leave at a despawn marker or the road's end. */
public final class RoadSim {
	public static final double CRUISE = 40 / 3.6;
	private static final double ACCELERATE = 2;
	private static final double BRAKE = 3;
	/** Nose to tail when standing, centre to centre. */
	private static final double SPACE = 7;
	private static final double LOOK = 50;

	public static final class Car {
		/** The segment it is on, then those it has chosen to take. */
		final List<UUID> path = new ArrayList<>();
		double s;
		public double speed;

		Car(UUID segment, double s) {
			path.add(segment);
			this.s = s;
		}

		public UUID segment() {
			return path.get(0);
		}

		public double s() {
			return s;
		}
	}

	private final List<Car> cars = new ArrayList<>();
	private final Random random;

	public RoadSim(Random random) {
		this.random = random;
	}

	public List<Car> cars() {
		return cars;
	}

	/** Puts a vehicle on the road nearest 'at', unless another is close by; null if it cannot. */
	public Car spawn(TrackNetwork roads, Vec at) {
		var hit = roads.nearestSegment(at, 2);
		if (hit == null) {
			return null;
		}
		Vec point = roads.curve(hit.segment()).position(hit.s());
		for (Car other : cars) {
			if (roads.segment(other.segment()) != null && position(roads, other).distance(point) < 2 * SPACE) {
				return null;
			}
		}
		Car car = new Car(hit.segment(), hit.s());
		car.speed = CRUISE / 2;
		cars.add(car);
		return car;
	}

	public static Vec position(TrackNetwork roads, Car car) {
		return roads.curve(car.segment()).position(car.s);
	}

	public static Vec heading(TrackNetwork roads, Car car) {
		return roads.curve(car.segment()).tangent(car.s);
	}

	public void step(TrackNetwork roads, Map<UUID, RoadMarker> markers, double dt) {
		// the road under it was taken away
		cars.removeIf(car -> roads.segment(car.segment()) == null);
		List<TrackNetwork.Hit> despawns = new ArrayList<>();
		for (RoadMarker marker : markers.values()) {
			if (marker.kind() == RoadMarker.Kind.DESPAWN) {
				var hit = roads.nearestSegment(marker.position(), 2);
				if (hit != null) {
					despawns.add(hit);
				}
			}
		}
		for (Car car : cars) {
			plan(roads, car);
		}
		for (var it = cars.iterator(); it.hasNext();) {
			Car car = it.next();
			double gap = gap(roads, car);
			double wanted = Math.min(CRUISE, Math.sqrt(2 * BRAKE * Math.max(0, gap - SPACE)));
			car.speed = wanted > car.speed ? Math.min(wanted, car.speed + ACCELERATE * dt)
					: Math.max(wanted, car.speed - 2 * BRAKE * dt);
			double before = car.s;
			car.s += car.speed * dt;
			boolean gone = false;
			for (var despawn : despawns) {
				gone |= despawn.segment().equals(car.segment()) && before <= despawn.s() && car.s >= despawn.s();
			}
			TrackCurve curve = roads.curve(car.segment());
			while (!gone && car.s > curve.length()) {
				if (car.path.size() < 2) {
					gone = true;
					break;
				}
				car.s -= curve.length();
				car.path.remove(0);
				curve = roads.curve(car.segment());
			}
			if (gone) {
				it.remove();
			}
		}
	}

	/** Chooses the way far enough ahead, one of the roads leading on at each fork. */
	private void plan(TrackNetwork roads, Car car) {
		// a redrawn road cuts the plan where it no longer exists
		for (int i = 1; i < car.path.size(); i++) {
			if (roads.segment(car.path.get(i)) == null) {
				car.path.subList(i, car.path.size()).clear();
			}
		}
		double ahead = -car.s;
		for (UUID id : car.path) {
			ahead += roads.curve(id).length();
		}
		while (ahead < LOOK && car.path.size() < 32) {
			TrackSegment last = roads.segment(car.path.get(car.path.size() - 1));
			List<TrackSegment> onward = roads.segmentsAt(last.b()).stream()
					.filter(next -> next.a().equals(last.b()) && !next.id().equals(last.id()))
					.sorted(Comparator.comparing(TrackSegment::id)).toList();
			if (onward.isEmpty()) {
				break;
			}
			UUID next = onward.get(random.nextInt(onward.size())).id();
			car.path.add(next);
			ahead += roads.curve(next).length();
		}
	}

	/** Distance along the planned way to the centre of the nearest vehicle ahead. */
	private double gap(TrackNetwork roads, Car car) {
		double base = -car.s;
		double best = Double.POSITIVE_INFINITY;
		for (UUID id : car.path) {
			for (Car other : cars) {
				if (other != car && other.segment().equals(id)) {
					double distance = base + other.s;
					if (distance > 0 && distance < best) {
						best = distance;
					}
				}
			}
			if (best < Double.POSITIVE_INFINITY) {
				break;
			}
			base += roads.curve(id).length();
		}
		return best;
	}
}
