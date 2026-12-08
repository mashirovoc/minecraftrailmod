package msr3.railmod.track;

import java.util.UUID;

/**
 * A point a route must pass through (SPEC §6.3). Made by clicking the track on the route
 * screen, and removed again when no service uses it.
 */
public record RouteMarker(UUID id, UUID segment, double s, MarkerDirection direction, UUID creator, long createdAt)
		implements Marker {
	@Override
	public RouteMarker moved(UUID newSegment, double newS) {
		return new RouteMarker(id, newSegment, newS, direction, creator, createdAt);
	}
}
