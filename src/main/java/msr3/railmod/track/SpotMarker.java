package msr3.railmod.track;

import java.util.UUID;

/**
 * A point on the track with no effect of its own. A signal block can read from it whether
 * a train is on it and how soon one will pass, for crossings and the like. The name is how
 * the block's conditions refer to it.
 */
public record SpotMarker(UUID id, UUID segment, double s, MarkerDirection direction, String name, UUID creator,
		long createdAt) implements Marker {
	@Override
	public SpotMarker moved(UUID newSegment, double newS) {
		return new SpotMarker(id, newSegment, newS, direction, name, creator, createdAt);
	}
}
