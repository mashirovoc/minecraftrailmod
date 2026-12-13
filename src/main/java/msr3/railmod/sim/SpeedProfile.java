package msr3.railmod.sim;

import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.vehicle.VehicleSpec;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Highest speed (m/s) of the train centre at every metre of a route: speed markers,
 * curve limits and vehicle maximum over the whole train length, then braking curves.
 */
public final class SpeedProfile {
	private final double[] speeds;
	private final double step;

	private double[] limits;

	private SpeedProfile(double[] speeds, double step) {
		this.speeds = speeds;
		this.step = step;
	}

	public static SpeedProfile of(TrackNetwork network, Route route, double trainLength, VehicleSpec vehicle,
			double lateralAccel) {
		int count = Math.max(1, (int) Math.ceil(route.length()));
		double step = route.length() / count;
		double half = trainLength / 2;
		int reach = step < 1e-9 ? 0 : (int) Math.ceil(half / step);

		// limits at single points, from the rear of the train at the start to the front at the end
		double[] track = new double[count + 1 + 2 * reach];
		for (int i = 0; i < track.length; i++) {
			double x = (i - reach) * step;
			track[i] = Math.min(vehicle.maxSpeed(), Math.sqrt((lateralAccel + network.cantAccel(route.point(x).segment())) * route.radius(x)));
		}
		applyMarkers(network, route, track, reach, step);

		double[] speeds = new double[count + 1];
		for (int i = 0; i <= count; i++) {
			double lowest = vehicle.maxSpeed();
			for (int j = i; j <= i + 2 * reach; j++) {
				lowest = Math.min(lowest, track[j]);
			}
			speeds[i] = lowest;
		}
		double[] limits = speeds.clone();
		for (int i = count - 1; i >= 0; i--) {
			limits[i] = Math.min(limits[i], Math.sqrt(limits[i + 1] * limits[i + 1] + 2 * vehicle.deceleration() * step));
		}
		speeds[count] = 0;
		for (int i = count - 1; i >= 0; i--) {
			speeds[i] = Math.min(speeds[i], Math.sqrt(speeds[i + 1] * speeds[i + 1] + 2 * vehicle.deceleration() * step));
		}
		SpeedProfile profile = new SpeedProfile(speeds, step);
		profile.limits = limits;
		return profile;
	}

	private static void applyMarkers(TrackNetwork network, Route route, double[] track, int reach, double step) {
		record Change(double u, int kmh) {
		}
		List<Change> changes = new java.util.ArrayList<>();
		for (int i = 0; i < route.spans().size(); i++) {
			Route.Span span = route.spans().get(i);
			for (var marker : network.markers()) {
				if (marker instanceof SpeedMarker speed && speed.segment().equals(span.segment())
						&& RoutePoint.allows(speed, span.forward())) {
					double d = span.forward() ? speed.s() - span.from() : span.from() - speed.s();
					if (d >= 0 && d <= span.length()) {
						changes.add(new Change(route.startOf(i) + d, speed.kmh()));
					}
				}
			}
		}
		changes.sort(Comparator.comparingDouble(Change::u));

		int current = RoutePlanner.limitBehind(network, route.point(-reach * step));
		int next = 0;
		for (int i = 0; i < track.length; i++) {
			double x = (i - reach) * step;
			while (next < changes.size() && changes.get(next).u() <= x) {
				current = changes.get(next++).kmh();
			}
			if (current != Integer.MAX_VALUE) {
				track[i] = Math.min(track[i], current / 3.6);
			}
		}
	}

	public double at(double u) {
		if (step < 1e-9) {
			return 0;
		}
		double index = Math.max(0, Math.min(speeds.length - 1, u / step));
		int low = (int) index;
		int high = Math.min(speeds.length - 1, low + 1);
		return speeds[low] + (speeds[high] - speeds[low]) * (index - low);
	}

	/** The line limit at u, ignoring that the train has to stop at the end. */
	public double limit(double u) {
		return limits[(int) Math.max(0, Math.min(limits.length - 1, u / Math.max(step, 1e-9)))];
	}

	public double max() {
		return Arrays.stream(speeds).max().orElse(0);
	}
}
