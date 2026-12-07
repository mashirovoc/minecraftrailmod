package msr3.railmod.schedule;

import java.util.UUID;

/**
 * One platform on a service. dwellSec and runSec are -1 when automatic; runSec is the
 * locked running time from the previous stopping station to this one.
 */
public record Stop(UUID platform, boolean pass, int dwellSec, int runSec) {
}
