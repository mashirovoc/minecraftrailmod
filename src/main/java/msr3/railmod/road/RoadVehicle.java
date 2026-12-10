package msr3.railmod.road;

import msr3.railmod.rtm.RtmVehicle;
import msr3.railmod.track.Vec;

import java.nio.file.Path;
import java.util.List;

/**
 * A car or bus of a road pack. A bus comes from an RTM rail vehicle definition, which says how its doors move,
 * where its lamps are and what it sounds like; for cars those are empty.
 */
public record RoadVehicle(String id, Path pack, RtmVehicle.Part body, String renderScript, boolean bus,
		List<Door> doors, List<Vec> lamps, String soundScript, String doorSound, List<Vec> seats) {
	/** One step of a door leaf's opening: a slide (angle 0), or a turn about an axis. */
	public record Move(Vec axis, double angle) {
	}

	/** A door leaf: its parts, the hinge, how it moves when fully open, and the leaves that hang on it. */
	public record Door(List<String> objects, Vec pivot, List<Move> moves, List<Door> children) {
	}
}
