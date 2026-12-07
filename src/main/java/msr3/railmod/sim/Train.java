package msr3.railmod.sim;

import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.Formation;
import msr3.railmod.vehicle.VehicleSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Automatic operation of one train through a list of calls, ending in its depot. */
public final class Train {
	public enum Phase {
		RUNNING, DOORS_OPEN, DOORS_CLOSING, HALTED, DONE
	}

	/** A place to stop. departure is service-day seconds, or NaN to leave after the dwell time. */
	public record Call(UUID target, List<UUID> via, double departure) {
		public static Call at(UUID target) {
			return new Call(target, List.of(), Double.NaN);
		}
	}

	public record Settings(double dwellSeconds, double minDwellSeconds, double lateralAccel) {
	}

	private static final double CLOSING_SECONDS = 3;

	private final Formation formation;
	private final List<Call> calls;
	private final Settings settings;
	private final VehicleSpec vehicle = VehicleSpec.BUILT_IN;

	private int index;
	private Route route;
	private SpeedProfile profile;
	private double u;
	private double speed;
	private double timer;
	private double waited;
	private boolean flipped;
	private Phase phase = Phase.RUNNING;

	private Train(Formation formation, List<Call> calls, Settings settings) {
		this.formation = formation;
		this.calls = List.copyOf(calls);
		this.settings = settings;
	}

	/** Leaves the depot towards the first call; the last call must be a depot. Null if there is no route. */
	public static Train dispatch(TrackNetwork network, Formation formation, List<Call> calls, Settings settings) {
		if (!(network.marker(formation.depot()) instanceof DepotMarker depot) || calls.isEmpty()) {
			return null;
		}
		List<Marker> targets = targets(network, calls.get(0));
		if (targets == null) {
			return null;
		}
		Route best = null;
		for (boolean forward : new boolean[] {true, false}) {
			if (depot.direction() != MarkerDirection.BOTH && (depot.direction() == MarkerDirection.FORWARD) != forward) {
				continue;
			}
			Route route = RoutePlanner.plan(network, new RoutePoint(depot.segment(), depot.s(), forward), targets,
					formation.length() / 2);
			if (route != null && (best == null || route.length() < best.length())) {
				best = route;
			}
		}
		if (best == null) {
			return null;
		}
		Train train = new Train(formation, calls, settings);
		train.start(network, best);
		return train;
	}

	/** Checks that every leg has a route, so that a dispatch cannot get stuck half way. */
	public static boolean canRun(TrackNetwork network, Formation formation, List<Call> calls, Settings settings) {
		Train train = dispatch(network, formation, calls, settings);
		if (train == null) {
			return false;
		}
		while (train.index < train.calls.size() - 1) {
			train.u = train.route.length();
			train.index++;
			if (!train.planNext(network)) {
				return false;
			}
		}
		return true;
	}

	private static List<Marker> targets(TrackNetwork network, Call call) {
		List<Marker> targets = new ArrayList<>();
		for (UUID id : call.via()) {
			targets.add(network.marker(id));
		}
		targets.add(network.marker(call.target()));
		return targets.contains(null) ? null : targets;
	}

	private void start(TrackNetwork network, Route next) {
		route = next;
		u = 0;
		speed = 0;
		profile = SpeedProfile.of(network, route, formation.length(), vehicle, settings.lateralAccel());
		phase = Phase.RUNNING;
	}

	/** Continues forwards when possible, otherwise reverses. */
	private boolean planNext(TrackNetwork network) {
		List<Marker> targets = targets(network, calls.get(index));
		if (targets == null) {
			return false;
		}
		RoutePoint here = route.point(route.length());
		double margin = formation.length() / 2;
		Route next = RoutePlanner.plan(network, here, targets, margin);
		if (next == null) {
			next = RoutePlanner.plan(network, here.reversed(), targets, margin);
			if (next == null) {
				return false;
			}
			flipped = !flipped;
		}
		start(network, next);
		return true;
	}

	/** now is the current service-day time in seconds. */
	public void tick(TrackNetwork network, double dt, double now) {
		switch (phase) {
			case RUNNING -> run(network, dt, now);
			case DOORS_OPEN -> {
				timer -= dt;
				waited += dt;
				if (timer <= CLOSING_SECONDS && due(now, CLOSING_SECONDS)) {
					phase = Phase.DOORS_CLOSING;
				}
			}
			case DOORS_CLOSING -> {
				timer -= dt;
				waited += dt;
				if (timer <= 0 && due(now, 0) && !planNext(network)) {
					phase = Phase.HALTED;
				}
			}
			case HALTED, DONE -> {
			}
		}
	}

	/** Whether the timetable allows departing 'lead' seconds from now. */
	private boolean due(double now, double lead) {
		double departure = index == 0 ? Double.NaN : calls.get(index - 1).departure();
		return Double.isNaN(departure) || now + lead >= departure;
	}

	private void run(TrackNetwork network, double dt, double now) {
		speed = Motion.speed(profile, vehicle, route.length(), u, speed, dt);
		u += speed * dt;
		if (route.length() - u > Motion.ARRIVED) {
			return;
		}
		u = route.length();
		speed = 0;
		index++;
		if (index >= calls.size()) {
			phase = Phase.DONE;
		} else if (network.marker(calls.get(index - 1).target()) instanceof StationMarker) {
			phase = Phase.DOORS_OPEN;
			waited = 0;
			// a timetabled stop only needs the minimum time when the train is late
			boolean timetabled = !Double.isNaN(calls.get(index - 1).departure());
			timer = timetabled ? settings.minDwellSeconds() : settings.dwellSeconds() + CLOSING_SECONDS;
		} else {
			phase = Phase.DOORS_CLOSING;
			timer = 0;
		}
	}

	public void halt() {
		phase = Phase.HALTED;
		speed = 0;
	}

	public Formation formation() {
		return formation;
	}

	public Phase phase() {
		return phase;
	}

	public double speed() {
		return speed;
	}

	public Route route() {
		return route;
	}

	/** Number of calls already reached. */
	public int reached() {
		return index;
	}

	/** Seconds until the timetabled departure while stopped, otherwise NaN. */
	public double untilDeparture(double now) {
		if (phase != Phase.DOORS_OPEN && phase != Phase.DOORS_CLOSING) {
			return Double.NaN;
		}
		return calls.get(index - 1).departure() - now;
	}

	/** The call being approached, or the one just reached while doors are in use. */
	public UUID currentStop() {
		boolean atStop = phase == Phase.DOORS_OPEN || phase == Phase.DOORS_CLOSING;
		return calls.get(Math.max(0, Math.min(calls.size() - 1, atStop ? index - 1 : index))).target();
	}

	private double carCentre(int car) {
		double offset = formation.length() / 2 - (car + 0.5) * vehicle.carLength();
		return u + (flipped ? -offset : offset);
	}

	/** Centre of the car and its heading (from car end to car front), following both bogies. */
	public Vec[] carPose(int car) {
		double centre = carCentre(car);
		double bogie = vehicle.carLength() * 0.35;
		Vec ahead = route.position(centre + bogie);
		Vec behind = route.position(centre - bogie);
		Vec heading = ahead.sub(behind).normalize();
		return new Vec[] {ahead.add(behind).scale(0.5), flipped ? heading.scale(-1) : heading};
	}

	/** Whether the doors on that side of the cars (seen along their heading) are open. */
	public boolean doorsOpen(TrackNetwork network, boolean left) {
		if (phase != Phase.DOORS_OPEN || !(network.marker(currentStop()) instanceof StationMarker station)) {
			return false;
		}
		if (station.doors() == DoorSide.BOTH) {
			return true;
		}
		boolean carFacesSegmentForward = route.point(u).forward() != flipped;
		return (station.doors() == DoorSide.LEFT) == (left == carFacesSegmentForward);
	}
}
