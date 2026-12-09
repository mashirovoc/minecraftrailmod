package msr3.railmod.signal;

import msr3.railmod.sim.Train;
import msr3.railmod.sim.TrainManager;
import msr3.railmod.track.Marker;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.SignalMarker;
import net.minecraft.server.level.ServerLevel;

import java.time.Instant;
import java.util.Locale;

/** What a signal block can read from a marker or a signal. */
public final class Readings {
	/** passes and departs are seconds, Train.NEVER (9999) when no train is coming or standing. */
	public record Reading(boolean occupied, double passes, double departs, int aspect) {
		public static final Reading NONE = new Reading(false, Train.NEVER, Train.NEVER, 4);

		/** The value of an attribute as a number, NaN if it is not one. */
		public double value(String attribute) {
			return switch (attribute) {
				case "occupied" -> occupied ? 1 : 0;
				case "passes", "arrives" -> passes;
				case "departs" -> departs;
				case "aspect" -> aspect;
				case "stop" -> aspect == 0 ? 1 : 0;
				case "clear" -> aspect >= 4 ? 1 : 0;
				default -> Double.NaN;
			};
		}

		public String describe() {
			return String.format(Locale.ROOT, "%s  %s  %s", occupied ? "●" : "○",
					passes >= Train.NEVER ? "-" : Math.round(passes) + "s",
					departs >= Train.NEVER ? "-" : Math.round(departs) + "s");
		}
	}

	private Readings() {
	}

	public static Reading ofMarker(ServerLevel level, Marker marker) {
		var network = NetworkData.get(level).network();
		double now = TrainManager.now();
		boolean occupied = false;
		double passes = Train.NEVER;
		double departs = Train.NEVER;
		for (Train train : TrainManager.every(level)) {
			Train.Probe probe = train.probe(network, marker, now);
			occupied |= probe.occupied();
			passes = Math.min(passes, probe.arrives());
			departs = Math.min(departs, probe.departs());
		}
		int aspect = marker instanceof SignalMarker ? TrainManager.aspect(level, marker.id()) : 4;
		return new Reading(occupied, passes, departs, aspect);
	}
}
