package msr3.railmod.sim;

import msr3.railmod.vehicle.VehicleSpec;

/**
 * ATS and ATC for manual driving (SPEC §12.2, §12.3). ATC brakes down to the signalled
 * speed. ATS warns when a stop signal or a speed limit will be overrun, and applies the
 * emergency brake if the driver does not react.
 */
public final class Protection {
	public enum Ats {
		NORMAL, WARNING, EMERGENCY
	}

	/** Notches: 1..5 power, 0 coasting, -1..-7 service brake, -8 emergency. */
	public static final int MAX_POWER = 5;
	public static final int MAX_BRAKE = 7;
	public static final int EMERGENCY = -8;

	private static final double OVERSPEED = 1.5;
	private static final double RELEASE_SECONDS = 5;

	private Ats ats = Ats.NORMAL;
	private boolean atcActive;
	private double warned;
	private double held;

	public Ats ats() {
		return ats;
	}

	public boolean atcActive() {
		return atcActive;
	}

	/** Highest speed ATC allows with this signal ahead and this limit from the last one. */
	public static double atcLimit(double sectionLimit, double signalSpeed, double distance, VehicleSpec vehicle) {
		if (Double.isInfinite(distance)) {
			return sectionLimit;
		}
		double braking = Math.sqrt(signalSpeed * signalSpeed
				+ 2 * 0.7 * vehicle.deceleration() * Math.max(0, distance - 5));
		return Math.min(sectionLimit, braking);
	}

	/**
	 * Returns the notch actually applied. stopDistance is infinite unless the next
	 * signal shows stop.
	 */
	public int apply(int requested, double speed, double atcLimit, double lineLimit, double stopDistance,
			VehicleSpec vehicle, double warnSeconds, double dt) {
		atcActive = false;
		if (!Double.isInfinite(stopDistance) && stopDistance <= 0 && speed > 0) {
			ats = Ats.EMERGENCY;
		}
		if (ats == Ats.EMERGENCY) {
			if (speed > 0) {
				held = 0;
				return EMERGENCY;
			}
			held += dt;
			if (requested >= 0 && held < RELEASE_SECONDS) {
				return EMERGENCY;
			}
			ats = Ats.NORMAL;
			warned = 0;
		}

		// ATS watches a gentler curve than ATC brakes on, so the warning comes first
		boolean overrun = !Double.isInfinite(stopDistance)
				&& speed * speed > 2 * 0.5 * vehicle.deceleration() * Math.max(0, stopDistance - 5) + 0.25;
		if ((overrun || speed > lineLimit + OVERSPEED) && requested > -4) {
			ats = Ats.WARNING;
			warned += dt;
			if (warned >= warnSeconds) {
				ats = Ats.EMERGENCY;
				held = 0;
				return EMERGENCY;
			}
		} else {
			ats = Ats.NORMAL;
			warned = 0;
		}

		if (speed > atcLimit + 0.3) {
			atcActive = true;
			return Math.min(requested, -MAX_BRAKE);
		}
		if (speed >= atcLimit - 0.3 && requested > 0) {
			atcActive = true;
			return 0;
		}
		return requested;
	}

	/** Acceleration from the notch and the track: gradient rise per metre, curve radius. */
	public static double acceleration(int notch, double speed, double rise, double radius, VehicleSpec vehicle) {
		double drive = notch > 0 ? vehicle.acceleration() * notch / MAX_POWER : 0;
		double brake = notch <= EMERGENCY ? 1.3 : notch < 0 ? vehicle.deceleration() * -notch / MAX_BRAKE : 0;
		double resistance = speed > 0 ? 0.01 + 0.00002 * speed * speed + 5.9 / Math.max(50, radius) : 0;
		return drive - brake - resistance - 9.8 * rise;
	}
}
