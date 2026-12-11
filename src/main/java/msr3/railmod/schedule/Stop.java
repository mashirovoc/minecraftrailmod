package msr3.railmod.schedule;

import java.util.UUID;

/**
 * One platform on a service. dwellSec and runSec are -1 when automatic; runSec is the
 * locked running time from the previous stopping station to this one.
 */
public record Stop(UUID platform, boolean pass, int dwellSec, int runSec, Change change) {
	/** At this stop a set of cars is left behind (drop: the front ones, which go to their yard) or picked up. */
	public record Change(boolean drop, UUID set) {
	}

	public Stop(UUID platform, boolean pass, int dwellSec, int runSec) {
		this(platform, pass, dwellSec, runSec, null);
	}
}
