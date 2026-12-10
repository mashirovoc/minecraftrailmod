package msr3.railmod.rtm;

import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.VehicleSpec;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * One vehicle of a pack. modelFile and textures are paths inside the pack; seats and
 * cab are relative to the model origin, in metres.
 */
public record RtmVehicle(String id, Path pack, VehicleSpec spec, Part body, List<Bogie> bogies, List<Vec> seats,
		Vec cab, String renderScript, String soundScript, String horn, String doorOpen, String doorClose, String brakeRelease, Rollsign rollsign) {
	public record Part(String modelFile, Map<String, Texture> textures) {
	}

	public record Texture(String file, boolean translucent) {
	}

	public record Bogie(Part part, Vec position) {
	}
}
