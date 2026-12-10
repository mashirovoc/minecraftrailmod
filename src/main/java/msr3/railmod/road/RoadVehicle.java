package msr3.railmod.road;

import msr3.railmod.rtm.RtmVehicle;

import java.nio.file.Path;

/** A car or bus of a road pack. */
public record RoadVehicle(String id, Path pack, RtmVehicle.Part body, String renderScript, boolean bus) {
}
