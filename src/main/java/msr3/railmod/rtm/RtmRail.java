package msr3.railmod.rtm;

import java.nio.file.Path;

/** A rail type of a pack: short pieces of model repeated along the track. */
public record RtmRail(String id, Path pack, RtmVehicle.Part model, String renderScript, int gaugeMm) {
}
