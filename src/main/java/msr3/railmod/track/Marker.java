package msr3.railmod.track;

import java.util.UUID;

/** Data attached to a position on a segment (SPEC §6). */
public sealed interface Marker permits SpeedMarker, StationMarker, DepotMarker, SignalMarker, RouteMarker, SpotMarker, DirectionMarker {
	UUID id();

	UUID segment();

	double s();

	MarkerDirection direction();

	UUID creator();

	long createdAt();

	Marker moved(UUID newSegment, double newS);
}
