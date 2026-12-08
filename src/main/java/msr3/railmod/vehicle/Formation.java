package msr3.railmod.vehicle;

import msr3.railmod.rtm.RtmPacks;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A registered train set; it belongs to a depot (SPEC §9). Every car is chosen freely:
 * a vehicle from a pack (or "" for the built-in car), which can be turned round.
 */
public record Formation(UUID id, String name, List<Car> units, UUID depot, int sign) {
	public static final int MAX_CARS = 16;

	public record Car(String model, boolean reversed) {
		public VehicleSpec spec() {
			var vehicle = RtmPacks.vehicles().get(model);
			return vehicle == null ? VehicleSpec.BUILT_IN : vehicle.spec();
		}
	}

	public Formation {
		units = List.copyOf(units);
	}

	public Formation(UUID id, String name, int cars, UUID depot) {
		this(id, name, cars, depot, "", "");
	}

	/** 'head' at both ends (the last turned round) and 'middle' between them. */
	public Formation(UUID id, String name, int cars, UUID depot, String head, String middle) {
		this(id, name, arrange(cars, head, middle), depot, 0);
	}

	public static List<Car> arrange(int cars, String head, String middle) {
		List<Car> units = new ArrayList<>();
		for (int i = 0; i < cars; i++) {
			boolean end = i == 0 || i == cars - 1 || middle.isEmpty();
			units.add(new Car(end ? head : middle, i > 0 && i == cars - 1));
		}
		return units;
	}

	/** Text form used by packets: "model,model~,-" where ~ means turned and - built-in. */
	public static String encode(List<Car> units) {
		return String.join(",", units.stream()
				.map(c -> (c.model().isEmpty() ? "-" : c.model()) + (c.reversed() ? "~" : "")).toList());
	}

	public static List<Car> decode(String text) {
		List<Car> units = new ArrayList<>();
		for (String part : text.split(",")) {
			if (part.isEmpty()) {
				continue;
			}
			boolean reversed = part.endsWith("~");
			String model = reversed ? part.substring(0, part.length() - 1) : part;
			units.add(new Car(model.equals("-") ? "" : model, reversed));
		}
		return units;
	}

	public Formation withSign(int next) {
		return new Formation(id, name, units, depot, next);
	}

	public int cars() {
		return units.size();
	}

	/** Performance of the first car. */
	public VehicleSpec spec() {
		return units.get(0).spec();
	}

	public double length() {
		return units.stream().mapToDouble(c -> c.spec().carLength()).sum();
	}

	public String head() {
		return units.get(0).model();
	}
}
