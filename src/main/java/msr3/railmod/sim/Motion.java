package msr3.railmod.sim;

import msr3.railmod.vehicle.VehicleSpec;

/** One step of automatic driving, shared by the trains and the timetable calculation. */
final class Motion {
	private static final double CREEP = 0.5;
	static final double STEP = 0.05;
	static final double ARRIVED = 0.2;

	private Motion() {
	}

	static double speed(SpeedProfile profile, VehicleSpec vehicle, double length, double u, double speed, double dt) {
		double allowed = Math.max(Math.min(CREEP, (length - u) / dt), profile.at(u));
		return Math.min(speed + vehicle.acceleration() * dt, allowed);
	}
}
