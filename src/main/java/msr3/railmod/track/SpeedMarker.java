package msr3.railmod.track;

import java.util.UUID;

/** Speed limit at distance s on a segment (SPEC §6.2). */
public record SpeedMarker(UUID id, UUID segment, double s, MarkerDirection direction, int kmh,
		UUID creator, long createdAt, String label) implements Marker {
	public static final int STEP = 5;
	public static final int MAX = 320;

	public static boolean isValidSpeed(int kmh) {
		return kmh >= STEP && kmh <= MAX && kmh % STEP == 0;
	}

	@Override
	public SpeedMarker moved(UUID newSegment, double newS) {
		return new SpeedMarker(id, newSegment, newS, direction, kmh, creator, createdAt, label);
	}
}
