package msr3.railmod.sim;

import msr3.railmod.schedule.Stop;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.vehicle.VehicleSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Running times by simulating the same driving the trains use (SPEC §7.3). */
public final class TimetableCalculator {
	/**
	 * A stopping station. arrive and depart are seconds after the departure from the
	 * first stop; runSeconds is the simulated time (without margin) and maxSpeed m/s.
	 */
	public record Entry(UUID platform, List<UUID> via, int arrive, int depart, double runSeconds, double maxSpeed) {
	}

	public record Settings(int dwellSeconds, double margin, double lateralAccel) {
	}

	private TimetableCalculator() {
	}

	/** Times for the built-in car. */
	public static List<Entry> calculate(TrackNetwork network, List<Stop> stops, double trainLength, Settings settings) {
		return calculate(network, stops, trainLength, VehicleSpec.BUILT_IN, settings);
	}

	/** Null if a platform is missing or there is no route. */
	public static List<Entry> calculate(TrackNetwork network, List<Stop> stops, double trainLength,
			VehicleSpec vehicle, Settings settings) {
		if (stops.size() < 2 || stops.get(0).pass() || stops.get(stops.size() - 1).pass()) {
			return null;
		}
		if (!(network.marker(stops.get(0).platform()) instanceof StationMarker first)) {
			return null;
		}
		List<Entry> result = new ArrayList<>();
		result.add(new Entry(first.id(), List.of(), 0, 0, 0, 0));

		RoutePoint here = null;
		int clock = 0;
		List<Marker> targets = new ArrayList<>();
		List<UUID> via = new ArrayList<>();
		for (int i = 1; i < stops.size(); i++) {
			Stop stop = stops.get(i);
			// a passed entry may be any marker: a platform or a route point
			Marker platform = network.marker(stop.platform());
			if (platform == null || !stop.pass() && !(platform instanceof StationMarker)) {
				return null;
			}
			targets.add(platform);
			if (stop.pass()) {
				via.add(platform.id());
				continue;
			}
			Route route = here == null ? firstLeg(network, first, targets, trainLength / 2)
					: nextLeg(network, here, targets, trainLength / 2);
			if (route == null) {
				return null;
			}
			SpeedProfile profile = SpeedProfile.of(network, route, trainLength, vehicle,
					settings.lateralAccel());
			double[] run = simulate(profile, vehicle, route.length());
			int scheduled = stop.runSec() >= 0 ? stop.runSec() : (int) Math.ceil(run[0] * (1 + settings.margin()));
			int arrive = clock + scheduled;
			int dwell = i == stops.size() - 1 ? 0 : stop.dwellSec() >= 0 ? stop.dwellSec() : settings.dwellSeconds();
			clock = arrive + dwell;
			result.add(new Entry(platform.id(), List.copyOf(via), arrive, clock, run[0], run[1]));
			here = route.point(route.length());
			targets.clear();
			via.clear();
		}
		return result;
	}

	private static Route firstLeg(TrackNetwork network, StationMarker from, List<Marker> targets, double margin) {
		Route best = null;
		for (boolean forward : new boolean[] {true, false}) {
			if (from.direction() != MarkerDirection.BOTH && (from.direction() == MarkerDirection.FORWARD) != forward) {
				continue;
			}
			Route route = RoutePlanner.plan(network, new RoutePoint(from.segment(), from.s(), forward), targets, margin);
			if (route != null && (best == null || route.length() < best.length())) {
				best = route;
			}
		}
		return best;
	}

	private static Route nextLeg(TrackNetwork network, RoutePoint here, List<Marker> targets, double margin) {
		Route route = RoutePlanner.plan(network, here, targets, margin);
		return route != null ? route : RoutePlanner.plan(network, here.reversed(), targets, margin);
	}

	/** Returns seconds and highest speed. */
	private static double[] simulate(SpeedProfile profile, VehicleSpec vehicle, double length) {
		double u = 0;
		double speed = 0;
		double fastest = 0;
		int steps = 0;
		while (length - u > Motion.ARRIVED && steps < 20 * 86400) {
			speed = Motion.speed(profile, vehicle, length, u, speed, Motion.STEP);
			u += speed * Motion.STEP;
			fastest = Math.max(fastest, speed);
			steps++;
		}
		return new double[] {steps * Motion.STEP, fastest};
	}
}
