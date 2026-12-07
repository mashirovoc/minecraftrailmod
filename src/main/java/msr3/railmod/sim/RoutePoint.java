package msr3.railmod.sim;

import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;

import java.util.UUID;

/** A spot on the track with a direction of travel (forward = from node a to node b). */
public record RoutePoint(UUID segment, double s, boolean forward) {
	public RoutePoint reversed() {
		return new RoutePoint(segment, s, !forward);
	}

	static boolean allows(Marker marker, boolean forward) {
		return marker.direction() == MarkerDirection.BOTH
				|| (marker.direction() == MarkerDirection.FORWARD) == forward;
	}
}
