package msr3.railmod.rtm;

import msr3.railmod.track.Vec;

import java.util.List;

/**
 * Destination signs of a vehicle. The texture holds one row per name; each panel shows
 * the columns u0..u1 of the selected row on a quad given in model coordinates.
 */
public record Rollsign(String texture, List<String> names, List<Panel> panels) {
	/** corners: top right, bottom right, bottom left, top left as seen from outside. */
	public record Panel(float u0, float u1, float v0, float v1, Vec[] corners) {
	}

	public static final Rollsign NONE = new Rollsign("", List.of(), List.of());
}
