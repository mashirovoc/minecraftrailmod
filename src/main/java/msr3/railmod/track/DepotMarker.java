package msr3.railmod.track;

import java.util.UUID;

/**
 * Depot entrance and exit (SPEC §6.5). Trains leave from and return to this point; no
 * train longer than 'length' can be kept here.
 */
public record DepotMarker(UUID id, UUID segment, double s, MarkerDirection direction,
		String name, int capacity, UUID creator, long createdAt, int length) implements Marker {
	/** Depots saved before they had a length take any train. */
	public static final int ANY_LENGTH = 400;

	public DepotMarker(UUID id, UUID segment, double s, MarkerDirection direction, String name, int capacity,
			UUID creator, long createdAt) {
		this(id, segment, s, direction, name, capacity, creator, createdAt, ANY_LENGTH);
	}

	@Override
	public DepotMarker moved(UUID newSegment, double newS) {
		return new DepotMarker(id, newSegment, newS, direction, name, capacity, creator, createdAt, length);
	}
}
