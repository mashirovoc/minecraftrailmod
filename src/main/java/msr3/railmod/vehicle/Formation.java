package msr3.railmod.vehicle;

import java.util.UUID;

/** A registered train set; it belongs to a depot (SPEC §9). */
public record Formation(UUID id, String name, int cars, UUID depot) {
	public static final int MAX_CARS = 10;

	public double length() {
		return cars * VehicleSpec.BUILT_IN.carLength();
	}
}
