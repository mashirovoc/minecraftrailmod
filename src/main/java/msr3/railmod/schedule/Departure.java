package msr3.railmod.schedule;

import java.util.UUID;

/** time is seconds of the service day (may exceed 24 h). */
public record Departure(UUID id, int time, UUID formation) {
	/** Not part of any formation's duty yet. */
	public static final UUID UNASSIGNED = new UUID(0, 0);
}
