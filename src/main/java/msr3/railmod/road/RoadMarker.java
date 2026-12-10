package msr3.railmod.road;

import msr3.railmod.track.Vec;

import java.util.UUID;

/**
 * Something placed on a road. It is kept by position, not by segment, so that splitting or redrawing a road
 * leaves it where it was. value depends on the kind: seconds between cars (SPAWN), km/h (SPEED), the signal's
 * group (SIGNAL), or for a CROSSING
 * half the width of its tracks in tenths of a metre. name is a bus stop's or a depot's.
 */
public record RoadMarker(UUID id, Kind kind, Vec position, int value, String name) {
	public enum Kind {
		SPAWN, DESPAWN, SPEED, STOP, PRIORITY, SIGNAL, CROSSWALK, CROSSING, BUS_STOP, BUS_DEPOT, CROSSING_STOP
	}
}
