package msr3.railmod.vehicle;

/** Performance and size of one car type (SPEC §10.2). Speeds in m/s, accelerations in m/s². */
public record VehicleSpec(double carLength, double maxSpeed, double acceleration, double deceleration, int seats) {
	/** The built-in car: 20 m, 100 km/h, 3.0 km/h/s up, 3.5 km/h/s down. */
	public static final VehicleSpec BUILT_IN = new VehicleSpec(20, 100 / 3.6, 3.0 / 3.6, 3.5 / 3.6, 16);
}
