package msr3.railmod.vehicle;

import msr3.railmod.rtm.RtmPacks;

import java.util.UUID;

/**
 * A registered train set; it belongs to a depot (SPEC §9). head and middle are vehicle
 * ids from packs, or empty for the built-in car. The end cars use the head model.
 */
public record Formation(UUID id, String name, int cars, UUID depot, String head, String middle, int sign) {
	public static final int MAX_CARS = 10;

	public Formation(UUID id, String name, int cars, UUID depot) {
		this(id, name, cars, depot, "", "", 0);
	}

	public Formation(UUID id, String name, int cars, UUID depot, String head, String middle) {
		this(id, name, cars, depot, head, middle, 0);
	}

	public Formation withSign(int next) {
		return new Formation(id, name, cars, depot, head, middle, next);
	}

	/** Performance of the head car; the built-in values if its pack is missing. */
	public VehicleSpec spec() {
		var vehicle = RtmPacks.vehicles().get(head);
		return vehicle == null ? VehicleSpec.BUILT_IN : vehicle.spec();
	}

	public double length() {
		return cars * spec().carLength();
	}

	public String model(int car) {
		return car == 0 || car == cars - 1 || middle.isEmpty() ? head : middle;
	}
}
