package msr3.railmod.track;

import java.util.UUID;

/**
 * Forces one direction of travel on the segment it stands on: routes are not planned against
 * it. Put on the two main tracks, it keeps a double track double.
 */
public record DirectionMarker(UUID id, UUID segment, double s, MarkerDirection direction, UUID creator, long createdAt)
		implements Marker {
	@Override
	public DirectionMarker moved(UUID newSegment, double newS) {
		return new DirectionMarker(id, newSegment, newS, direction, creator, createdAt);
	}
}
