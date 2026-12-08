package msr3.railmod.track;

import java.util.UUID;

/** One platform (SPEC §6.4). Trains stop with their centre on the marker. */
public record StationMarker(UUID id, UUID segment, double s, MarkerDirection direction,
		String station, String platform, int length, DoorSide doors, UUID creator, long createdAt,
		boolean stabling) implements Marker {
	public StationMarker(UUID id, UUID segment, double s, MarkerDirection direction, String station, String platform,
			int length, DoorSide doors, UUID creator, long createdAt) {
		this(id, segment, s, direction, station, platform, length, doors, creator, createdAt, false);
	}

	@Override
	public StationMarker moved(UUID newSegment, double newS) {
		return new StationMarker(id, newSegment, newS, direction, station, platform, length, doors, creator, createdAt,
				stabling);
	}
}
