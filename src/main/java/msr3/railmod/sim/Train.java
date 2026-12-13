package msr3.railmod.sim;

import msr3.railmod.schedule.CarState;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.schedule.CarState;
import msr3.railmod.track.DoorSide;
import msr3.railmod.schedule.CarState;
import msr3.railmod.track.Marker;
import msr3.railmod.schedule.CarState;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.schedule.CarState;
import msr3.railmod.track.StationMarker;
import msr3.railmod.schedule.CarState;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.schedule.CarState;
import msr3.railmod.track.Vec;
import msr3.railmod.schedule.CarState;
import msr3.railmod.vehicle.Formation;
import msr3.railmod.schedule.CarState;
import msr3.railmod.vehicle.VehicleSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Automatic operation of one train through a list of calls, ending in its depot. */
public final class Train {
	public enum Phase {
		/** WAITING: standing in the depot with nowhere to go. */
		RUNNING, DOORS_OPEN, DOORS_CLOSING, HALTED, DONE, WAITING
	}

	/**
	 * A place to stop. departure is epoch seconds, or NaN to leave after the dwell time.
	 * minWait overrides the minimum stop of a timetabled call (used for turnarounds).
	 */
	/** At a call: the front cars (a set) are left (with the calls they go on to), or a set has been picked up. */
	public record Change(boolean drop, UUID set, List<Call> away, boolean rear) {
		/** The set is picked up or left at the front; "rear" is for one left at the back, after the train has gone. */
		public Change(boolean drop, UUID set, List<Call> away) {
			this(drop, set, away, false);
		}
	}

	public record Call(UUID target, List<UUID> via, double departure, double minWait, CarState state, Change change) {
		public Call(UUID target, List<UUID> via, double departure, double minWait, CarState state) {
			this(target, via, departure, minWait, state, null);
		}

		public Call with(Change next) {
			return new Call(target, via, departure, minWait, state, next);
		}

		public Call(UUID target, List<UUID> via, double departure, double minWait) {
			this(target, via, departure, minWait, CarState.UNSET);
		}

		public Call(UUID target, List<UUID> via, double departure) {
			this(target, via, departure, Double.NaN);
		}

		public static Call at(UUID target) {
			return new Call(target, List.of(), Double.NaN);
		}
	}

	/** holdMeters: a starting signal at stop within this far of a train standing at a platform keeps its doors open. */
	public record Settings(double dwellSeconds, double minDwellSeconds, double lateralAccel, double holdMeters) {
		public Settings(double dwellSeconds, double minDwellSeconds, double lateralAccel) {
			this(dwellSeconds, minDwellSeconds, lateralAccel, 300);
		}
	}

	private static final double CLOSING_SECONDS = 4.5;
	/** From shutting the doors to the brakes letting go: a real train does not jump away. */
	private static final double RELEASE_SECONDS = 2.5;
	private static final double STOP_WINDOW = 5;

	private final Formation formation;
	private List<Call> calls;
	private final Settings settings;
	private final VehicleSpec vehicle;

	private int index;
	private Route route;
	private SpeedProfile profile;
	private double u;
	private double speed;
	/** Seconds left until the brakes let go; negative when not waiting for that. */
	private double release = -1;
	private boolean released;
	private double timer;
	private double waited;
	/** Set while changing ends at a platform: the doors stay as they are. */
	private boolean keepDoors;
	/** Whether the train leaves this stop the way it came. */
	private boolean reverses;
	/** Seconds after stopping before the doors open. */
	private static final double DOOR_DELAY = 2.5;
	private static final double MIN_OPEN_SECONDS = 5;

	/** Seconds left of the moment of moving off, in which the brakes are heard letting go. */
	private double movingOff;

	/** The train has just begun to move. */
	public boolean releasingBrakes() {
		return phase == Phase.RUNNING && movingOff > 0;
	}
	private boolean flipped;
	private double delay;
	/** How late it was when it last left a stop: unlike delay, this does not grow while it stands. */
	private double leftLate;
	private Phase phase = Phase.RUNNING;
	private Route lookahead;

	// signalling
	private SignalSystem.Authority authority = SignalSystem.Authority.NONE;
	private double signalSpeed = Double.POSITIVE_INFINITY;
	private double sectionLimit = Double.POSITIVE_INFINITY;

	// manual driving
	private final Protection protection = new Protection();
	private boolean manual;
	private int notch;
	private boolean leftDoor;
	private boolean rightDoor;
	private double warnSeconds = 5;

	private Train(Formation formation, List<Call> calls, Settings settings) {
		this.formation = formation;
		this.vehicle = formation.spec();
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
		// leave the way the depot marker faces; if there is no route that way, from the other end
		for (boolean reversed : new boolean[] {false, true}) {
			Route best = null;
			for (boolean forward : new boolean[] {true, false}) {
				RoutePoint stop = RoutePlanner.stopPoint(network, depot, forward, formation.length() / 2);
				if (stop == null) {
					continue;
				}
				Route route = RoutePlanner.plan(network, reversed ? stop.reversed() : stop, targets,
						formation.length() / 2);
				if (route != null && (best == null || route.length() < best.length())) {
					best = route;
				}
			}
			if (best != null) {
				Train train = new Train(formation, calls, settings);
				train.flipped = reversed;
				train.start(network, best);
				return train;
			}
		}
		return null;
	}

	/** A formation standing at its depot, front at the marker. Null if the track there is too short. */
	public static Train waiting(TrackNetwork network, Formation formation, Settings settings) {
		if (!(network.marker(formation.depot()) instanceof DepotMarker depot)) {
			return null;
		}
		for (boolean forward : new boolean[] {true, false}) {
			RoutePoint stop = RoutePlanner.stopPoint(network, depot, forward, formation.length() / 2);
			Route route = stop == null ? null : RoutePlanner.standing(network, stop, formation.length() / 2);
			if (route != null) {
				Train train = new Train(formation, List.of(Call.at(depot.id())), settings);
				train.start(network, route);
				train.phase = Phase.WAITING;
				return train;
			}
		}
		return null;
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
		extended = false;
		route = next;
		u = 0;
		speed = 0;
		profile = SpeedProfile.of(network, route, formation.length(), vehicle, settings.lateralAccel());
		lookahead = RoutePlanner.lookahead(network, route, 2000);
		phase = Phase.RUNNING;
	}

	/** Continues forwards when possible, otherwise reverses. */
	private boolean planNext(TrackNetwork network) {
		List<Marker> targets = targets(network, calls.get(index));
		if (targets == null) {
			return false;
		}
		RoutePoint here = route.point(route.length());
		// a driver may have stopped past or short of the mark: carry on from there, not from the mark
		double over = u - route.length();
		if (turnsInPlace(network, here, targets)) {
			flipped = !flipped;
			route = RoutePlanner.standing(network, here.reversed(), formation.length() / 2);
			if (route == null) {
				return false;
			}
			u = 0;
			speed = 0;
			profile = SpeedProfile.of(network, route, formation.length(), vehicle, settings.lateralAccel());
			lookahead = RoutePlanner.lookahead(network, route, 2000);
			keepDoors = true;
			arrive(network);
			u = -over;
			keepDoors = false;
			return true;
		}
		double margin = formation.length() / 2;
		Route next = RoutePlanner.plan(network, here, targets, margin);
		if (next == null) {
			next = RoutePlanner.plan(network, here.reversed(), targets, margin);
			if (next == null) {
				return false;
			}
			flipped = !flipped;
			over = -over;
		}
		start(network, next);
		u = over;
		return true;
	}

	/**
	 * Whether the next stop is a one-way marker facing back, within the platform the train
	 * already stands at: then it only changes ends.
	 */
	private boolean turnsInPlace(TrackNetwork network, RoutePoint here, List<Marker> targets) {
		Marker target = targets.get(targets.size() - 1);
		if (targets.size() > 1 || !(target instanceof StationMarker)) {
			return false;
		}
		if (target.direction() == MarkerDirection.BOTH) {
			// a two-way platform marker is where the centre stops: the same spot, so only the ends change
			return network.curve(here.segment()).position(here.s())
					.distance(network.curve(target.segment()).position(target.s())) <= 15;
		}
		boolean forward = target.direction() == MarkerDirection.FORWARD;
		RoutePoint stop = RoutePlanner.stopPoint(network, target, forward, formation.length() / 2);
		if (stop == null) {
			return false;
		}
		var current = network.curve(here.segment());
		var other = network.curve(stop.segment());
		Vec heading = current.tangent(here.s()).scale(here.forward() ? 1 : -1);
		Vec wanted = other.tangent(stop.s()).scale(stop.forward() ? 1 : -1);
		return heading.dot(wanted) < 0 && current.position(here.s()).distance(other.position(stop.s())) <= 15;
	}

	/** Where this train stops short of the planned place, as a distance of the route; NaN when it does not. */
	private double shortOf = Double.NaN;
	/** Set while only waiting there (for the train in front to arrive), not to be taken as the stop. */
	private boolean holding;
	/** Keeps the doors open for the other half of the train. */
	private boolean awaiting;
	private UUID partner;
	private static final double MOST_AWAITED = 600;
	/** Coupling: the stop made this far short (m), how long it lasts (s), and the speeds before and after it. */
	private static final double SHORT_OF = 2;
	private static final double STAND_SECONDS = 2;
	private static final double COUPLING_SPEED = 0.7;
	private double stoodShort;

	/**
	 * Stops 'metres' before the planned place. With arrive, that is the stop; without, the train only waits there.
	 */
	public void stopShort(double metres, boolean arrive) {
		shortOf = route.length() - metres;
		holding = !arrive;
	}

	/** Goes back to stopping at the planned place. */
	public void stopAsPlanned() {
		shortOf = Double.NaN;
		holding = false;
		partner = null;
	}

	/** Whether the way to the next stop has already been carried on past the planned place. */
	private boolean extended;

	/** Stops 'metres' beyond the planned place (no further than the track laid out under the train reaches). */
	public void stopBeyond(TrackNetwork network, double metres) {
		double most = Math.max(0, Math.min(metres, route.end() - route.length() - formation.length() / 2 + metres));
		route = new Route(route.spans(), route.offset(), route.length() + most);
		profile = SpeedProfile.of(network, route, formation.length(), vehicle, settings.lateralAccel());
		lookahead = RoutePlanner.lookahead(network, route, 2000);
		extended = true;
	}

	/** The train whose track this one may enter, being about to couple with it. */
	public void coupleWith(UUID formation) {
		// told again every tick while closing up: only a new partner starts the approach over
		if (!formation.equals(partner)) {
			stoodShort = 0;
		}
		partner = formation;
	}

	public void await(boolean on) {
		awaiting = on;
	}

	private double goal() {
		return Double.isNaN(shortOf) ? route.length() : shortOf;
	}

	/** Distance along the route of the train's centre. */
	public double position() {
		return u;
	}

	/**
	 * A train standing with its doors open, its centre at a point of the track facing the way it will go: half of
	 * a train just divided, or two just coupled. The first call is the stop it stands at.
	 */
	public static Train standing(TrackNetwork network, Formation formation, List<Call> calls, RoutePoint centre,
			Settings settings) {
		Route route = RoutePlanner.standing(network, centre, formation.length() / 2);
		if (route == null || calls.isEmpty()) {
			return null;
		}
		Train train = new Train(formation, calls, settings);
		train.start(network, route);
		train.index = 1;
		train.phase = Phase.DOORS_OPEN;
		train.waited = DOOR_DELAY;
		train.timer = settings.minDwellSeconds() + CLOSING_SECONDS;
		train.reverses = train.leavesBackwards(network);
		return train;
	}

	public List<Call> calls() {
		return calls;
	}

	private static final double MOST_HELD = 30;
	private double hold;
	private double heldFor;

	/** Keeps the doors open for this many seconds more. */
	public void hold(double seconds) {
		hold = Math.max(hold, seconds);
	}

	/** now is the current time in epoch seconds. */
	public void tick(TrackNetwork network, double dt, double now) {
		switch (phase) {
			case RUNNING -> {
				if (manual) {
					drive(network, dt);
				} else {
					run(network, dt, now);
				}
			}
			case DOORS_OPEN -> {
				if (manual) {
					manualStop(network, now);
					return;
				}
				timer -= dt;
				waited += dt;
				// how late it will leave, as things stand: nothing, once there is time enough to make up what it lost
				double planned = index == 0 ? Double.NaN : calls.get(index - 1).departure();
				if (!Double.isNaN(planned)) {
					delay = Math.max(0, now + Math.max(0, timer) - planned);
				}
				if (awaiting && waited < MOST_AWAITED) {
					return;
				}
				// people still getting on keep the doors, but not for ever
				if (hold > 0 && heldFor < MOST_HELD) {
					hold -= dt;
					heldFor += dt;
					return;
				}
				// however late, the doors stay open long enough to get on and off
				if (timer <= CLOSING_SECONDS && waited >= DOOR_DELAY + MIN_OPEN_SECONDS
						&& due(now, CLOSING_SECONDS + RELEASE_SECONDS) && !startingSignalAtStop()) {
					// changing ends at the same platform: the doors stay as they are
					if (!(turnsHere(network) && planNext(network))) {
						phase = Phase.DOORS_CLOSING;
						// the doors get their full time to shut even when the stop itself ran out earlier
						timer = Math.max(timer, CLOSING_SECONDS);
					}
				}
			}
			case DOORS_CLOSING -> {
				if (manual) {
					phase = Phase.DOORS_OPEN;
					return;
				}
				timer -= dt;
				waited += dt;
				if (timer <= 0 && due(now, RELEASE_SECONDS)) {
					double planned = index == 0 ? Double.NaN : calls.get(index - 1).departure();
					if (!Double.isNaN(planned)) {
						delay = Math.max(0, now - planned);
						leftLate = delay;
					}
					if (planNext(network)) {
						return;
					}
					phase = Phase.HALTED;
				}
			}
			case HALTED, DONE, WAITING -> {
			}
		}
	}

	private boolean leavesBackwards(TrackNetwork network) {
		if (index >= calls.size()) {
			return false;
		}
		if (turnsHere(network)) {
			return true;
		}
		List<Marker> targets = targets(network, calls.get(index));
		if (targets == null) {
			return false;
		}
		RoutePoint here = route.point(route.length());
		double margin = formation.length() / 2;
		return RoutePlanner.plan(network, here, targets, margin) == null
				&& RoutePlanner.plan(network, here.reversed(), targets, margin) != null;
	}

	/**
	 * At a stop the train will leave the other way, from the moment its doors open: head and tail lamps change
	 * ends, as the crew does.
	 */
	public boolean lampsTurned() {
		return !manual && reverses && waited >= DOOR_DELAY && (phase == Phase.DOORS_OPEN || phase == Phase.DOORS_CLOSING);
	}

	/** Whether the next stop is only a change of ends where the train stands. */
	private boolean turnsHere(TrackNetwork network) {
		if (index >= calls.size()) {
			return false;
		}
		List<Marker> targets = targets(network, calls.get(index));
		return targets != null && turnsInPlace(network, route.point(route.length()), targets);
	}

	/** How the cars are set up for the trip being run. */
	public CarState state() {
		if (calls.isEmpty()) {
			return CarState.UNSET;
		}
		int at = Math.max(0, Math.min(index, calls.size() - 1));
		// a call where it turns back is that of the next trip (it has a least wait): on the way there the train is
		// still the one it has been, and changes its signs and lights once it stands
		if (at > 0 && phase == Phase.RUNNING && !Double.isNaN(calls.get(at).minWait())) {
			at--;
		}
		return calls.get(at).state();
	}

	/**
	 * Whether it stands at a platform with its starting signal, not far ahead, at stop: it then keeps its doors open
	 * rather than shut them and wait. A signal further on is no reason to stay. (Not when it is to leave the other way:
	 * the signal ahead is not the one it will meet. And not for ever.)
	 */
	private boolean startingSignalAtStop() {
		return authority.signal() != null && authority.aspect() <= 0 && authority.distance() <= settings.holdMeters()
				&& !reverses && waited < MOST_AWAITED;
	}

	/** Whether the timetable allows departing 'lead' seconds from now. */
	private boolean due(double now, double lead) {
		double departure = index == 0 ? Double.NaN : calls.get(index - 1).departure();
		return Double.isNaN(departure) || now + lead >= departure;
	}

	private void run(TrackNetwork network, double dt, double now) {
		movingOff -= dt;
		double target = Motion.speed(profile, vehicle, goal(), u, speed, dt);
		// signals: brake to the next one's speed, and keep to the last one's
		double signalled = Math.min(sectionLimit, Double.isInfinite(authority.distance()) ? Double.POSITIVE_INFINITY
				: Math.sqrt(signalSpeed * signalSpeed
						+ 2 * vehicle.deceleration() * Math.max(0, authority.distance() - 3)));
		target = Math.min(target, signalled);
		// only once it is closing up: it knows its partner from the depot on, and runs as any train until then
		if (partner != null && !holding && !Double.isNaN(shortOf)) {
			// comes in as to any stop, but to a mark a little short of the other half; stands a moment, then eases onto it
			if (stoodShort < STAND_SECONDS) {
				double rest = goal() - u - SHORT_OF;
				target = Math.min(target, Math.sqrt(0.09 + 2 * vehicle.deceleration() * Math.max(0, rest)));
				if (rest <= 0.05) {
					speed = 0;
					released = false;
					release = -1;
					stoodShort += dt;
					return;
				}
			} else {
				target = Math.min(target, COUPLING_SPEED);
			}
		}
		if (speed < 0.01 && target > 0.001) {
			if (!released) {
				if (release < 0) {
					release = RELEASE_SECONDS;
				}
				release -= dt;
				if (release > 0) {
					return;
				}
				released = true;
				movingOff = 1;
			}
		} else if (speed >= 0.01) {
			released = false;
			release = -1;
		}
		// never slows harder than the emergency brake, e.g. when taking over from a driver
		speed = Math.max(target, speed - 1.3 * dt);
		// a signal that goes red as the train draws up to it still holds it: braking as usual would carry it past
		if (signalSpeed <= 0 && authority.distance() >= 0.5 && speed * dt > authority.distance() - 0.5) {
			speed = 0;
		}
		moveForward(speed * dt);
		if (goal() - u <= Motion.ARRIVED && !holding) {
			arrive(network);
		}
	}

	private void moveForward(double distance) {
		u += distance;
		if (!Double.isInfinite(authority.distance())) {
			authority = new SignalSystem.Authority(authority.signal(), authority.distance() - distance,
					authority.aspect());
		}
	}

	private void arrive(TrackNetwork network) {
		u = manual ? u : Math.max(u, goal());
		shortOf = Double.NaN;
		holding = false;
		speed = 0;
		released = false;
		release = -1;
		heldFor = 0;
		hold = 0;
		index++;
		if (index >= calls.size()) {
			phase = Phase.DONE;
		} else if (network.marker(calls.get(index - 1).target()) instanceof StationMarker) {
			phase = Phase.DOORS_OPEN;
			if (!keepDoors) {
				waited = 0;
			}
			// a timetabled stop only needs the minimum time when the train is late
			boolean timetabled = !Double.isNaN(calls.get(index - 1).departure());
			double minWait = calls.get(index - 1).minWait();
			timer = !timetabled ? settings.dwellSeconds() + CLOSING_SECONDS
					: Double.isNaN(minWait) ? settings.minDwellSeconds() : minWait;
			reverses = leavesBackwards(network);
		} else {
			phase = Phase.DOORS_CLOSING;
			timer = 0;
		}
	}

	/** One step of manual driving, with the protection devices in charge (SPEC §11.4, §12). */
	private void drive(TrackNetwork network, double dt) {
		double stopDistance = signalSpeed <= 0 ? authority.distance() : Double.POSITIVE_INFINITY;
		double atc = Protection.atcLimit(sectionLimit, signalSpeed, authority.distance(), vehicle);
		int applied = protection.apply(notch, speed, atc, profile.limit(u), stopDistance, vehicle, warnSeconds, dt);
		double rise = route.position(u + 1).y() - route.position(u).y();
		double next = speed + Protection.acceleration(applied, speed, rise, route.radius(u), vehicle) * dt;
		// brakes hold a standing train, also on a gradient
		speed = applied <= 0 && next <= 0.05 ? 0 : Math.max(0, Math.min(vehicle.maxSpeed(), next));
		moveForward(speed * dt);

		if (u > route.length() + STOP_WINDOW) {
			overrun(network);
		}
		double limit = route.length() + Math.min(formation.length() / 2, 15);
		if (u >= limit) {
			u = limit;
			speed = 0;
		}
		if (speed == 0 && u >= route.length() - STOP_WINDOW) {
			arrive(network);
		}
	}

	/**
	 * Past the platform: that stop is given up and the next one is the target, without the train moving back. At
	 * the last stop, or where the line only goes back, it stays the target.
	 */
	private void overrun(TrackNetwork network) {
		if (index + 1 >= calls.size() || !(network.marker(calls.get(index).target()) instanceof StationMarker)) {
			return;
		}
		List<Marker> targets = targets(network, calls.get(index + 1));
		Route next = targets == null ? null
				: RoutePlanner.plan(network, route.point(route.length()), targets, formation.length() / 2);
		if (next == null) {
			return;
		}
		double over = u - route.length();
		double rolling = speed;
		index++;
		start(network, next);
		u = over;
		speed = rolling;
	}

	/** At a platform in manual: the driver works the doors and starts with power. */
	private void manualStop(TrackNetwork network, double now) {
		if (notch > 0 && !leftDoor && !rightDoor) {
			double planned = calls.get(index - 1).departure();
			if (!Double.isNaN(planned)) {
				delay = Math.max(0, now - planned);
				leftLate = delay;
			}
			if (!planNext(network)) {
				phase = Phase.HALTED;
			}
		}
	}

	/** Called every tick with what the signals ahead allow; speeds in m/s by aspect. */
	public void signal(SignalSystem.Authority next, double[] aspectSpeeds) {
		if (authority.signal() != null && !authority.signal().equals(next.signal()) && authority.distance() < 1) {
			// the signal has been passed: its speed applies up to the next one. (One that went red as the train reached
			// it lets it run on at caution to the next: a limit of nothing would hold it where it is for ever.)
			sectionLimit = signalSpeed <= 0 && !manual && aspectSpeeds.length > 1 ? aspectSpeeds[1] : signalSpeed;
		}
		if (next.signal() == null) {
			sectionLimit = Double.POSITIVE_INFINITY;
		}
		authority = next;
		signalSpeed = next.aspect() >= aspectSpeeds.length ? Double.POSITIVE_INFINITY : aspectSpeeds[next.aspect()];
	}

	/**
	 * Whether the train covers the point, or while moving will reach it within 'ahead' metres of its way: what
	 * lowers a level crossing's barriers.
	 */
	public boolean passesWithin(Vec point, double ahead, double radius) {
		if (route == null) {
			return false;
		}
		Route track = lookahead != null ? lookahead : route;
		double half = formation.length() / 2;
		// a train that stops short of it does not lower the barriers until it leaves
		double reach = half + (speed > 0.3 ? Math.min(ahead, Math.max(0, route.length() - u)) : 0);
		for (double d = -half; d <= reach; d += 3) {
			Vec at = track.position(u + d);
			if (Math.hypot(at.x() - point.x(), at.z() - point.z()) < radius && Math.abs(at.y() - point.y()) < 3) {
				return true;
			}
		}
		return false;
	}

	public SignalSystem.Occupant occupant() {
		// a train that is not about to move claims no block ahead, so others can use the switches
		boolean standing = phase == Phase.WAITING || phase == Phase.DOORS_OPEN;
		return new SignalSystem.Occupant(formation.id(), lookahead, u, formation.length() / 2,
				standing ? Double.NEGATIVE_INFINITY
						: vehicle.maxSpeed() * vehicle.maxSpeed() / (2 * vehicle.deceleration()), partner,
				goal() + formation.length() / 2);
	}

	public SignalSystem.Authority authority() {
		return authority;
	}

	public Protection protection() {
		return protection;
	}

	/** The speed shown to the driver, m/s. */
	public double allowedSpeed() {
		double signalled = Protection.atcLimit(sectionLimit, signalSpeed, authority.distance(), vehicle);
		return Math.min(signalled, Math.min(vehicle.maxSpeed(), profile.limit(u)));
	}

	public boolean manual() {
		return manual;
	}

	public void setManual(boolean on, double atsWarnSeconds) {
		manual = on;
		warnSeconds = atsWarnSeconds;
		notch = on && speed > 0 ? 0 : -4;
		if (on && phase == Phase.DOORS_CLOSING) {
			phase = Phase.DOORS_OPEN;
		}
		boolean open = on && phase == Phase.DOORS_OPEN;
		leftDoor = open;
		rightDoor = open;
		if (!on) {
			leftDoor = false;
			rightDoor = false;
		}
	}

	public int notch() {
		return notch;
	}

	public void setNotch(int value) {
		notch = Math.max(Protection.EMERGENCY, Math.min(Protection.MAX_POWER, value));
	}

	/** Doors only work while standing at a platform. */
	public void toggleDoor(boolean left) {
		if (manual && phase == Phase.DOORS_OPEN) {
			if (left) {
				leftDoor = !leftDoor;
			} else {
				rightDoor = !rightDoor;
			}
		}
	}

	/** Metres still to go to the stop; negative when overrun. */
	public double toStop() {
		return route.length() - u;
	}

	/** Planned departure of the call being approached or stood at, epoch seconds or NaN. */
	public double plannedDeparture() {
		boolean atStop = phase == Phase.DOORS_OPEN || phase == Phase.DOORS_CLOSING;
		return calls.get(Math.max(0, Math.min(calls.size() - 1, atStop ? index - 1 : index))).departure();
	}

	/** Whether car 0 is at the front. */
	public boolean frontIsFirstCar() {
		return !flipped;
	}

	public void halt() {
		phase = Phase.HALTED;
		speed = 0;
	}

	/**
	 * For a train closing up from a branch: how far short of its stop it has to wait to be clear of the line the other
	 * train comes along (NaN if it comes along that line itself).
	 */
	public double shortOfBranch(Route other) {
		java.util.Set<UUID> theirs = new java.util.HashSet<>(other.segments());
		for (int i = route.spans().size() - 1; i >= 0; i--) {
			if (!theirs.contains(route.spans().get(i).segment())) {
				double joins = i + 1 < route.spans().size() ? route.startOf(i + 1) : route.length();
				return route.length() - joins + formation.length() / 2 + 20;
			}
		}
		return Double.NaN;
	}

	/** The departure put off while another train is waited for: when it will be is not known. */
	public void holdForTrain(double epoch) {
		holdDepartureUntil(epoch);
		waitsFor = calls.isEmpty() || index < 1 ? Double.NaN : calls.get(index - 1).departure();
	}

	private int heldAt = -1;
	private double plannedBeforeHold;
	private double waitsFor = Double.NaN;

	/** Metres still to run to the stop being approached. */
	public double distanceToStop() {
		return goal() - u;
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

	/**
	 * Whether the last stop it made was at this platform: a train still drawing out of it is leaving, not running
	 * through.
	 */
	public boolean leaving(TrackNetwork network, StationMarker platform) {
		return index > 0 && network.marker(calls.get(Math.min(index, calls.size()) - 1).target()) instanceof StationMarker s
				&& s.station().equals(platform.station()) && s.platform().equals(platform.platform());
	}

	private boolean shunting;

	/** A set on its way to or from its yard: nobody is aboard, and the stations say nothing about it. */
	public boolean shunting() {
		return shunting;
	}

	public void shunt() {
		shunting = true;
	}

	/** Metres beyond the planned place at which this train is to stop (less than nothing: short of it). */
	public boolean adjusted() {
		return extended || !Double.isNaN(shortOf);
	}

	/**
	 * What names this visit to a stop, the same for a train before and after it has been divided or coupled
	 * there: the planned departure, where there is one.
	 */
	public String visit() {
		// (the time first planned: holding a train back does not make its stay a new one)
		double planned = heldAt == index ? plannedBeforeHold : plannedDeparture();
		return Double.isNaN(planned) ? "n" + index + "@" + System.identityHashCode(this) : Long.toString(Math.round(planned));
	}

	/** Seconds the train has stood at the stop it is at, doors and all; 0 while it is on its way. */
	public double openFor() {
		return phase == Phase.DOORS_OPEN ? waited : 0;
	}

	/** The departure planned for the stop the train stands at (epoch seconds), or NaN. */
	public double plannedHere() {
		return phase == Phase.DOORS_OPEN && index >= 1 ? calls.get(index - 1).departure() : Double.NaN;
	}

	/** Puts the departure of the stop the train stands at back to no earlier than this time (epoch seconds). */
	public void holdDepartureUntil(double epoch) {
		if (phase != Phase.DOORS_OPEN || index < 1) {
			return;
		}
		if (heldAt != index) {
			heldAt = index;
			plannedBeforeHold = plannedDeparture();
		}
		Call call = calls.get(index - 1);
		if (Double.isNaN(call.departure()) || call.departure() < epoch) {
			List<Call> next = new ArrayList<>(calls);
			next.set(index - 1, new Call(call.target(), call.via(), epoch, call.minWait(), call.state(), call.change()));
			calls = List.copyOf(next);
		}
	}

	/**
	 * Whether it has still to leave one of these stops, on the visit planned for about this time (epoch seconds):
	 * it stands there, or has yet to come.
	 */
	public boolean yetToLeave(java.util.function.Predicate<UUID> stop, double planned) {
		for (int i = Math.max(0, phase == Phase.RUNNING ? index : index - 1); i < calls.size(); i++) {
			if (stop.test(calls.get(i).target()) && Math.abs(calls.get(i).departure() - planned) < 600) {
				return true;
			}
		}
		return false;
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

	/** What a marker sees of one train: on it, how soon it arrives, how soon it leaves (seconds; NEVER if not). */
	public record Probe(boolean occupied, double arrives, double departs) {
	}

	public static final double NEVER = 9999;

	/** Seconds until this train leaves the stop it stands at, or NaN if it is not standing at one. */
	public double departsIn(double now) {
		if (phase != Phase.DOORS_OPEN && phase != Phase.DOORS_CLOSING) {
			return Double.NaN;
		}
		double planned = index == 0 ? Double.NaN : calls.get(index - 1).departure();
		return !Double.isNaN(planned) ? Math.max(0, planned - now) : Math.max(0, timer);
	}

	/** Seconds until the doors begin to shut (0 while they do); NaN when not standing, or driven by hand. */
	public double closesIn(double now) {
		if (phase == Phase.DOORS_CLOSING) {
			return 0;
		}
		if (phase != Phase.DOORS_OPEN || manual || awaiting || startingSignalAtStop()) {
			return Double.NaN;
		}
		double planned = index == 0 ? Double.NaN : calls.get(index - 1).departure();
		if (planned == waitsFor) {
			return Double.NaN;
		}
		double scheduled = Double.isNaN(planned) ? 0 : planned - now - CLOSING_SECONDS - RELEASE_SECONDS;
		return Math.max(0, Math.max(scheduled, Math.max(timer - CLOSING_SECONDS, DOOR_DELAY + MIN_OPEN_SECONDS - waited)));
	}

	/**
	 * Whether this train is on the marker, and how long until its front reaches the marker or
	 * it leaves the platform. A platform extends behind the marker, the way trains stop at it.
	 */
	public Probe probe(TrackNetwork network, Marker marker, double now) {
		Route track = lookahead != null ? lookahead : route;
		double half = formation.length() / 2;
		double ahead = u + half;
		double behind = u - half;
		double length = marker instanceof StationMarker s ? s.length() : 0;
		boolean occupied = false;
		double arrives = NEVER;
		for (int i = 0; i < track.spans().size(); i++) {
			Route.Span span = track.spans().get(i);
			if (!span.segment().equals(marker.segment())) {
				continue;
			}
			double d = span.forward() ? marker.s() - span.from() : span.from() - marker.s();
			if (d < -1e-6 || d > span.length() + 1e-6) {
				continue;
			}
			double at = track.startOf(i) + d;
			// the platform lies behind the marker, seen from the way the marker faces
			boolean along = marker.direction() == MarkerDirection.BOTH || (marker.direction() == MarkerDirection.FORWARD) == span.forward();
			double from = marker.direction() == MarkerDirection.BOTH ? at - length / 2 : along ? at - length : at;
			double to = marker.direction() == MarkerDirection.BOTH ? at + length / 2 : along ? at : at + length;
			occupied = behind <= to + 0.5 && ahead >= from - 0.5;
			if (RoutePoint.allows(marker, span.forward()) && at > ahead - 0.5) {
				double distance = Math.max(0, at - ahead);
				if (speed > 0.5) {
					arrives = distance / speed;
				} else if (phase == Phase.DOORS_OPEN || phase == Phase.DOORS_CLOSING) {
					arrives = Math.max(0, Double.isNaN(untilDeparture(now)) ? timer : untilDeparture(now)) + distance / 8;
				} else if (phase == Phase.RUNNING) {
					arrives = distance / 8 + 5;
				}
			}
			break;
		}
		double departs = NEVER;
		if (marker.id().equals(currentStop()) && !Double.isNaN(departsIn(now))) {
			departs = departsIn(now);
		}
		return new Probe(occupied, Math.min(NEVER, arrives), Math.min(NEVER, departs));
	}

	/** The call being approached, or the one just reached while doors are in use. */
	public UUID currentStop() {
		boolean atStop = phase == Phase.DOORS_OPEN || phase == Phase.DOORS_CLOSING;
		return calls.get(Math.max(0, Math.min(calls.size() - 1, atStop ? index - 1 : index))).target();
	}

	private double carCentre(int car) {
		double offset = formation.length() / 2;
		for (int i = 0; i < car; i++) {
			offset -= formation.units().get(i).spec().carLength();
		}
		offset -= formation.units().get(car).spec().carLength() / 2;
		return u + (flipped ? -offset : offset);
	}

	/** Centre of the car and its heading (from car end to car front), following both bogies. */
	public Vec[] carPose(int car) {
		double centre = carCentre(car);
		double bogie = formation.units().get(car).spec().carLength() * 0.35;
		Vec ahead = route.position(centre + bogie);
		Vec behind = route.position(centre - bogie);
		Vec heading = ahead.sub(behind).normalize();
		return new Vec[] {ahead.add(behind).scale(0.5), flipped ? heading.scale(-1) : heading};
	}

	/** Whether the doors on that side of the cars (seen along their heading) are open. */
	public boolean doorsOpen(TrackNetwork network, boolean left) {
		if (phase != Phase.DOORS_OPEN || !(network.marker(currentStop()) instanceof StationMarker station)
				|| station.stabling()) {
			return false;
		}
		if (manual) {
			return left ? leftDoor : rightDoor;
		}
		if (waited < DOOR_DELAY) {
			return false;
		}
		if (station.doors() == DoorSide.BOTH) {
			return true;
		}
		boolean carFacesSegmentForward = route.point(u).forward() != flipped;
		return (station.doors() == DoorSide.LEFT) == (left == carFacesSegmentForward);
	}

	/**
	 * Takes over a changed duty. Refused if it differs in the stops already made, or in
	 * the one being driven to.
	 */
	public boolean replaceCalls(List<Call> next) {
		int fixed = phase == Phase.RUNNING ? index + 1 : index;
		if (phase == Phase.HALTED || phase == Phase.DONE || phase == Phase.WAITING || next.size() < fixed || next.size() <= index) {
			return false;
		}
		for (int i = 0; i < fixed; i++) {
			if (!next.get(i).target().equals(calls.get(i).target()) || !next.get(i).via().equals(calls.get(i).via())) {
				return false;
			}
		}
		calls = List.copyOf(next);
		return true;
	}

	/** How late the last timetabled departure was, in seconds (SPEC §8.4). */
	public double leftLate() {
		return leftLate;
	}

	public double delay() {
		return delay;
	}

	/**
	 * Plays the time from 'from' to 'to' at once, so that a train restored after a restart
	 * stands where the timetable puts it (SPEC §8.5). Waits at platforms are skipped over.
	 */
	public void fastForward(TrackNetwork network, double from, double to) {
		double time = from;
		while (time < to - 1e-6 && phase != Phase.DONE && phase != Phase.HALTED && phase != Phase.WAITING) {
			double step = 0.1;
			if (phase != Phase.RUNNING) {
				double lead = phase == Phase.DOORS_OPEN ? CLOSING_SECONDS : 0;
				double departure = index == 0 ? Double.NaN : calls.get(index - 1).departure();
				double early = lead + RELEASE_SECONDS;
				double wait = Math.max(timer - lead, Double.isNaN(departure) ? 0 : departure - early - time);
				step = Math.max(0.05, wait);
			}
			step = Math.min(step, to - time);
			time += step;
			tick(network, step, time);
		}
	}
}
