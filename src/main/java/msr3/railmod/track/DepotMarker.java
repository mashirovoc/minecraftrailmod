package msr3.railmod.track;

import java.util.UUID;

/** Depot entrance and exit (SPEC §6.5). Trains leave from and return to this point. */
public record DepotMarker(UUID id, UUID segment, double s, MarkerDirection direction,
		String name, int capacity, UUID creator, long createdAt) implements Marker {
	@Override
	public DepotMarker moved(UUID newSegment, double newS) {
		return new DepotMarker(id, newSegment, newS, direction, name, capacity, creator, createdAt);
	}
}
