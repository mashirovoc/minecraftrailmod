package msr3.railmod.road;

import msr3.railmod.track.Vec;

import java.util.UUID;

/**
 * Something placed on a road. It is kept by position, not by segment, so that splitting or redrawing a road
 * leaves it where it was. interval is the seconds between vehicles of a spawn marker.
 */
public record RoadMarker(UUID id, Kind kind, Vec position, int interval) {
	public enum Kind {
		SPAWN, DESPAWN
	}
}
