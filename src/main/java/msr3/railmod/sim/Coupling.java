package msr3.railmod.sim;

import msr3.railmod.schedule.Stop;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.Formation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Trains that run coupled for part of their way. Two routes that start alike run as one train as far as the last
 * station they share, and divide there; two that end alike couple at the first station they share.
 */
public final class Coupling {
	/**
	 * split: the routes share their first 'count' stops, else their last 'count'. station and platform: where
	 * they divide or couple.
	 */
	public record Shared(boolean split, int count, String station, String platform) {
	}

	private Coupling() {
	}

	/** Whether the two stops are at the same platform (a platform may have several stop markers). */
	public static boolean samePlatform(TrackNetwork network, UUID a, UUID b) {
		return network.marker(a) instanceof StationMarker x && network.marker(b) instanceof StationMarker y
				&& x.station().equals(y.station()) && x.platform().equals(y.platform());
	}

	/** How two routes can run coupled, or null if they cannot: they must share one end and differ at the other. */
	public static Shared shared(TrackNetwork network, List<Stop> first, List<Stop> second) {
		List<Stop> a = first.stream().filter(s -> !s.pass()).toList();
		List<Stop> b = second.stream().filter(s -> !s.pass()).toList();
		int most = Math.min(a.size(), b.size());
		int head = 0;
		while (head < most && samePlatform(network, a.get(head).platform(), b.get(head).platform())) {
			head++;
		}
		int tail = 0;
		while (tail < most && samePlatform(network, a.get(a.size() - 1 - tail).platform(), b.get(b.size() - 1 - tail).platform())) {
			tail++;
		}
		boolean split = head > 0 && head < a.size() && head < b.size();
		boolean join = tail > 0 && tail < a.size() && tail < b.size();
		if (!split && !join) {
			return null;
		}
		UUID at = a.get(split ? head - 1 : a.size() - tail).platform();
		StationMarker marker = (StationMarker) network.marker(at);
		return new Shared(split, split ? head : tail, marker.station(), marker.platform());
	}

	/** A stretch in the middle of a set's route run coupled: it joins the train at one end of it and leaves at the other. */
	public record Middle(String joinStation, String joinPlatform, String splitStation, String splitPlatform) {
	}

	/**
	 * Where a set whose route only shares a middle stretch with a train's (coming from somewhere else and going on to
	 * somewhere else) couples onto it and leaves it; null if the routes do not run like that.
	 */
	public static Middle middle(TrackNetwork network, List<Stop> train, List<Stop> set) {
		List<Stop> a = train.stream().filter(s -> !s.pass()).toList();
		List<Stop> b = set.stream().filter(s -> !s.pass()).toList();
		for (int from = 1; from < b.size(); from++) {
			for (int at = 0; at < a.size(); at++) {
				int same = 0;
				while (from + same < b.size() && at + same < a.size()
						&& samePlatform(network, a.get(at + same).platform(), b.get(from + same).platform())) {
					same++;
				}
				if (same >= 2 && from + same < b.size()) {
					var join = (StationMarker) network.marker(b.get(from).platform());
					var split = (StationMarker) network.marker(b.get(from + same - 1).platform());
					return new Middle(join.station(), join.platform(), split.station(), split.platform());
				}
			}
		}
		return null;
	}

	/**
	 * Whether the train that was in front has drawn its whole length past the signal the cars it left behind will meet
	 * next. Till then they stand: they are a train of their own, in the same section as the one still ahead of them.
	 */
	public static boolean clear(TrackNetwork network, Train front, Train behind) {
		int cars = front.formation().cars();
		Vec tail = front.carPose(front.frontIsFirstCar() ? cars - 1 : 0)[0];
		var signal = behind.authority().signal();
		var marker = signal == null ? null : network.marker(signal);
		if (marker == null) {
			// no signal ahead: well clear of them
			return tail.distance(behind.carPose(0)[0]) > behind.formation().length() + 100;
		}
		var curve = network.curve(marker.segment());
		Vec at = curve.position(marker.s());
		Vec way = curve.tangent(marker.s()).scale(marker.direction() == msr3.railmod.track.MarkerDirection.BACKWARD ? -1 : 1);
		Vec past = tail.sub(at);
		double beyond = past.x() * way.x() + past.z() * way.z();
		return beyond > front.formation().length() / cars / 2 + 3;
	}

	/** The first call at the platform, not earlier than 'after' (epoch seconds); -1 if there is none. */
	public static int callAt(TrackNetwork network, List<Train.Call> calls, String station, String platform, double after) {
		for (int i = 0; i < calls.size(); i++) {
			var call = calls.get(i);
			if (network.marker(call.target()) instanceof StationMarker s && s.station().equals(station)
					&& s.platform().equals(platform) && !(call.departure() < after)) {
				return i;
			}
		}
		return -1;
	}

	private static Formation part(Formation formation, List<Formation.Car> units) {
		return new Formation(formation.id(), formation.name(), units, formation.depot(), formation.sign(), formation.limit());
	}

	/** The cars of a train from its front to its rear, as it now runs. */
	public static <T> List<T> frontFirst(Train train, List<T> cars) {
		List<T> ordered = new ArrayList<>(cars);
		if (!train.frontIsFirstCar()) {
			java.util.Collections.reverse(ordered);
		}
		return ordered;
	}

	private static List<Formation.Car> units(Train train) {
		List<Formation.Car> units = frontFirst(train, train.formation().units());
		return train.frontIsFirstCar() ? units
				: units.stream().map(c -> new Formation.Car(c.model(), !c.reversed())).toList();
	}

	/**
	 * Takes the front 'count' cars off a train standing at a platform. They become the train of formation 'set',
	 * which goes straight on to its yard; the rest keeps the calls from here. Returns {set, rest}, or null if
	 * there is no room.
	 */
	public static Train[] drop(TrackNetwork network, Train whole, Formation set, List<Train.Call> onward,
			Train.Settings settings) {
		List<Formation.Car> cars = units(whole);
		int count = set.cars();
		if (count >= cars.size()) {
			return null;
		}
		Formation front = new Formation(set.id(), set.name(), cars.subList(0, count), set.depot(), set.sign(), set.limit());
		Formation rest = part(whole.formation(), cars.subList(count, cars.size()));
		double length = whole.formation().length();
		// the route runs the way the train goes: further along it is further forward
		RoutePoint frontAt = whole.route().point(whole.position() + (length - front.length()) / 2);
		RoutePoint restAt = whole.route().point(whole.position() - (length - rest.length()) / 2);
		Train.Call here = whole.calls().get(whole.reached() - 1);
		// the set goes on by its own route; without one, straight to its yard
		List<Train.Call> goes = onward != null && !onward.isEmpty() ? onward
				: List.of(new Train.Call(here.target(), List.of(), Double.NaN, Double.NaN, here.state()), Train.Call.at(set.depot()));
		Train away = Train.standing(network, front, goes, frontAt, settings);
		List<Train.Call> calls = new ArrayList<>(whole.calls().subList(whole.reached() - 1, whole.calls().size()));
		calls.set(0, calls.get(0).with(null));
		Train stays = Train.standing(network, rest, calls, restAt, settings);
		if (away == null || stays == null) {
			return null;
		}
		away.shunt();
		return new Train[] {away, stays};
	}

	/**
	 * Makes the train coming up behind stop at the rear of the one standing at the platform. False if the standing
	 * train is not on the way there.
	 */
	public static boolean closeUp(Train coming, Train standing) {
		var target = standing.route().position(standing.position());
		double best = 5;
		double at = Double.NaN;
		double end = coming.route().length();
		for (double d = end - 400; d <= end + 60; d += 0.5) {
			double off = coming.route().position(d).distance(target);
			if (off < best) {
				best = off;
				at = d;
			}
		}
		if (Double.isNaN(at)) {
			return false;
		}
		coming.coupleWith(standing.formation().id());
		coming.stopShort(end - (at - (coming.formation().length() + standing.formation().length()) / 2 - 0.3), true);
		return true;
	}

	/**
	 * Takes the rear 'count' cars off a train standing at a platform, to go their own way after it has left: they
	 * become the train of formation 'set', with the calls 'onward' from here; the front keeps the calls it has.
	 * Returns {set, rest}, or null if there is no room or no way for the set.
	 */
	public static Train[] dropRear(TrackNetwork network, Train whole, Formation set, List<Train.Call> onward,
			Train.Settings settings) {
		List<Formation.Car> cars = units(whole);
		int count = set.cars();
		if (count >= cars.size() || onward == null || onward.isEmpty()) {
			return null;
		}
		Formation rear = new Formation(set.id(), set.name(), cars.subList(cars.size() - count, cars.size()), set.depot(),
				set.sign(), set.limit());
		Formation rest = part(whole.formation(), cars.subList(0, cars.size() - count));
		double length = whole.formation().length();
		RoutePoint restAt = whole.route().point(whole.position() + (length - rest.length()) / 2);
		RoutePoint rearAt = whole.route().point(whole.position() - (length - rear.length()) / 2);
		List<Train.Call> calls = new ArrayList<>(whole.calls().subList(whole.reached() - 1, whole.calls().size()));
		calls.set(0, calls.get(0).with(null));
		Train away = Train.standing(network, rear, onward, rearAt, settings);
		Train stays = Train.standing(network, rest, calls, restAt, settings);
		return away == null || stays == null ? null : new Train[] {away, stays};
	}

	/** One train of the standing one in front and the one that has closed up behind it, under the front's name. */
	public static Train merge(TrackNetwork network, Train front, Train rear, Train.Settings settings) {
		List<Formation.Car> cars = new ArrayList<>(units(front));
		cars.addAll(units(rear));
		Formation whole = part(front.formation(), cars);
		RoutePoint centre = front.route().point(front.position() - rear.formation().length() / 2);
		List<Train.Call> calls = front.calls().subList(front.reached() - 1, front.calls().size());
		return Train.standing(network, whole, calls, centre, settings);
	}
}
