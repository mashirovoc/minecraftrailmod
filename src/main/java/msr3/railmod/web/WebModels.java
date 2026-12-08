package msr3.railmod.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import msr3.railmod.RailMod;
import msr3.railmod.rtm.ModelData;
import msr3.railmod.rtm.MqoParser;
import msr3.railmod.rtm.ObjParser;
import msr3.railmod.rtm.PackFiles;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.rtm.RtmVehicle;
import msr3.railmod.track.Vec;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pack models as flat triangle lists for the browser's 3D preview. */
final class WebModels {
	private WebModels() {
	}

	static JsonObject model(String id) {
		JsonObject result = new JsonObject();
		JsonArray parts = new JsonArray();
		result.add("parts", parts);
		RtmVehicle vehicle = RtmPacks.vehicles().get(id);
		if (vehicle == null) {
			return result;
		}
		add(parts, vehicle.pack(), vehicle.body(), new Vec(0, 0, 0));
		vehicle.bogies().forEach(b -> add(parts, vehicle.pack(), b.part(), b.position()));
		return result;
	}

	private static void add(JsonArray parts, Path pack, RtmVehicle.Part part, Vec at) {
		try {
			String text = PackFiles.text(PackFiles.read(pack, part.modelFile()));
			ModelData model = part.modelFile().toLowerCase().endsWith(".obj")
					? ObjParser.parse(text) : MqoParser.parse(text);
			Map<String, List<Float>> byTexture = new LinkedHashMap<>();
			for (ModelData.Face face : model.faces()) {
				var texture = part.textures().get(face.material());
				if (texture == null) {
					continue;
				}
				List<Float> data = byTexture.computeIfAbsent(texture.file(), f -> new ArrayList<>());
				for (int i = 1; i + 1 < face.corners().length; i++) {
					for (int corner : new int[] {0, i, i + 1}) {
						Vec p = face.corners()[corner].add(at);
						data.add(round(p.x()));
						data.add(round(p.y()));
						data.add(round(p.z()));
						data.add(face.uv()[corner * 2]);
						data.add(face.uv()[corner * 2 + 1]);
					}
				}
			}
			byTexture.forEach((file, data) -> {
				JsonObject object = new JsonObject();
				object.addProperty("texture", file);
				JsonArray numbers = new JsonArray();
				data.forEach(numbers::add);
				object.add("data", numbers);
				parts.add(object);
			});
		} catch (IOException | RuntimeException e) {
			RailMod.LOGGER.warn("Web preview of {} failed: {}", part.modelFile(), e.toString());
		}
	}

	private static float round(double value) {
		return Math.round(value * 1000) / 1000f;
	}

	/** Only files that the vehicle itself names can be fetched. */
	static byte[] texture(String id, String file) {
		RtmVehicle vehicle = RtmPacks.vehicles().get(id);
		if (vehicle == null) {
			return null;
		}
		List<RtmVehicle.Part> parts = new ArrayList<>();
		parts.add(vehicle.body());
		vehicle.bogies().forEach(b -> parts.add(b.part()));
		if (parts.stream().noneMatch(p -> p.textures().values().stream().anyMatch(t -> t.file().equals(file)))) {
			return null;
		}
		try {
			return PackFiles.read(vehicle.pack(), file);
		} catch (IOException e) {
			return null;
		}
	}
}
