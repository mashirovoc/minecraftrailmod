package msr3.railmod.schedule;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * A formation's working day (SPEC §8.1): the departures assigned to it, in time order.
 * A block is a run of trips between leaving the depot and returning to it.
 */
public final class Duty {
	/** departure and arrival are service-day seconds. */
	public record Trip(UUID departure, UUID service, int time, int arrival) {
	}

	private Duty() {
	}

	/** Splits where the train would stand idle for more than stayOut seconds. */
	public static List<List<Trip>> blocks(List<Trip> trips, int stayOut) {
		List<Trip> sorted = new ArrayList<>(trips);
		sorted.sort(Comparator.comparingInt(Trip::time));
		List<List<Trip>> blocks = new ArrayList<>();
		List<Trip> current = null;
		int free = 0;
		for (Trip trip : sorted) {
			if (current == null || trip.time() - free > stayOut) {
				current = new ArrayList<>();
				blocks.add(current);
				free = 0;
			}
			current.add(trip);
			free = Math.max(free, trip.arrival());
		}
		return blocks;
	}
}
