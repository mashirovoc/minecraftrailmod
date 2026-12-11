package msr3.railmod.schedule;

import java.util.List;
import java.util.UUID;

/** time is seconds of the service day (may exceed 24 h). */
/**
 * times: for each stopping station, how long after 'time' the train is to leave it, or -1 for what the running
 * time gives; empty when nothing is set by hand.
 */
public record Departure(UUID id, int time, UUID formation, List<Integer> times, CarState state, UUID with) {
	public Departure(UUID id, int time, UUID formation, List<Integer> times, CarState state) {
		this(id, time, formation, times, state, UNASSIGNED);
	}

	public Departure(UUID id, int time, UUID formation) {
		this(id, time, formation, List.of(), CarState.UNSET);
	}

	public Departure(UUID id, int time, UUID formation, List<Integer> times) {
		this(id, time, formation, times, CarState.UNSET);
	}

	/** Not part of any formation's duty yet; as "with", coupled with no other departure. */
	public static final UUID UNASSIGNED = new UUID(0, 0);
}
