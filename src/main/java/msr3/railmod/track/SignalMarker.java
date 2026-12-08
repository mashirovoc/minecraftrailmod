package msr3.railmod.track;

import java.util.UUID;

/** A signal facing one direction of travel (SPEC §6.6). Blocks run between signals. */
public record SignalMarker(UUID id, UUID segment, double s, MarkerDirection direction, UUID creator, long createdAt)
		implements Marker {
	@Override
	public SignalMarker moved(UUID newSegment, double newS) {
		return new SignalMarker(id, newSegment, newS, direction, creator, createdAt);
	}
}
