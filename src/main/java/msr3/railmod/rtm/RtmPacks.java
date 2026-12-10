package msr3.railmod.rtm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.VehicleSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Loads RTM-format vehicle packs the user put in the pack folder (SPEC §10) and turns
 * their settings into VehicleSpec. Anything that cannot be converted is logged and
 * skipped.
 */
public final class RtmPacks {
	private static final Logger LOG = LoggerFactory.getLogger("msr3railmod/rtm");

	private static volatile Map<String, RtmVehicle> vehicles = Map.of();
	private static volatile Map<String, RtmRail> rails = Map.of();
	private static volatile Map<String, RtmMachine> machines = Map.of();

	public static Map<String, RtmMachine> machines() {
		return machines;
	}
	private static final Pattern GAUGE = Pattern.compile("(\\d{3,4})mm");

	public static Map<String, RtmRail> rails() {
		return rails;
	}

	private RtmPacks() {
	}

	/** The loaded vehicles by id, sorted. */
	public static Map<String, RtmVehicle> vehicles() {
		return vehicles;
	}

	public static void load(Path folder) {
		Map<String, RtmVehicle> found = new TreeMap<>();
		Map<String, RtmRail> foundRails = new TreeMap<>();
		Map<String, RtmMachine> foundMachines = new TreeMap<>();
		PackFiles.forget();
		try {
			Files.createDirectories(folder);
			List<Path> packs;
			try (Stream<Path> files = Files.list(folder)) {
				packs = files.filter(p -> Files.isDirectory(p) || p.toString().toLowerCase().endsWith(".zip"))
						.sorted().toList();
			}
			PackFiles.setAll(packs);
			for (Path pack : packs) {
				loadPack(pack, found, foundRails, foundMachines, true);
			}
		} catch (IOException e) {
			LOG.warn("Cannot read the pack folder {}", folder, e);
		}
		vehicles = Collections.unmodifiableMap(new LinkedHashMap<>(found));
		rails = Collections.unmodifiableMap(new LinkedHashMap<>(foundRails));
		machines = Collections.unmodifiableMap(new LinkedHashMap<>(foundMachines));
		LOG.info("Loaded {} vehicle(s), {} rail type(s) and {} machine(s) from packs", found.size(),
				foundRails.size(), foundMachines.size());
	}

	private static void loadPack(Path pack, Map<String, RtmVehicle> found, Map<String, RtmRail> foundRails,
			Map<String, RtmMachine> foundMachines, boolean lookInside) {
		try {
			for (String name : PackFiles.list(pack)) {
				String file = name.substring(name.lastIndexOf('/') + 1);
				if (lookInside && file.toLowerCase().endsWith(".zip") && !Files.isDirectory(pack)) {
					loadPack(PackFiles.nestedPack(pack, name), found, foundRails, foundMachines, false);
				} else if (file.startsWith("ModelMachine_") && file.endsWith(".json")) {
					try {
						RtmMachine machine = parseMachine(pack, PackFiles.text(PackFiles.read(pack, name)));
						if (machine != null) {
							foundMachines.put(machine.id(), machine);
						}
					} catch (IOException | RuntimeException e) {
						LOG.warn("Skipping {} in {}: {}", name, pack.getFileName(), e.toString());
					}
				} else if (file.startsWith("ModelSignal_") && file.endsWith(".json")) {
					try {
						RtmMachine signal = parseSignal(pack, PackFiles.text(PackFiles.read(pack, name)));
						foundMachines.put(signal.id(), signal);
					} catch (IOException | RuntimeException e) {
						LOG.warn("Skipping {} in {}: {}", name, pack.getFileName(), e.toString());
					}
				} else if (file.startsWith("ModelRail_") && file.endsWith(".json")) {
					try {
						RtmRail rail = parseRail(pack, PackFiles.text(PackFiles.read(pack, name)));
						foundRails.put(rail.id(), rail);
					} catch (IOException | RuntimeException e) {
						LOG.warn("Skipping {} in {}: {}", name, pack.getFileName(), e.toString());
					}
				} else if (file.startsWith("ModelTrain_") && file.endsWith(".json")) {
					try {
						RtmVehicle vehicle = parse(pack, PackFiles.text(PackFiles.read(pack, name)));
						found.put(vehicle.id(), vehicle);
					} catch (IOException | RuntimeException e) {
						LOG.warn("Skipping {} in {}: {}", name, pack.getFileName(), e.toString());
					}
				}
			}
		} catch (IOException e) {
			LOG.warn("Cannot read pack {}: {}", pack.getFileName(), e.toString());
		}
	}

	/** Null for kinds of machine this mod has no use for. */
	static RtmMachine parseMachine(Path pack, String json) throws IOException {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		String id = root.get("name").getAsString();
		String type = string(root, "machineType");
		if (id.isBlank() || id.length() > 64 || !root.has("model")) {
			throw new IOException("not a machine definition");
		}
		RtmMachine.Kind kind = switch (type) {
			case "Turnstile" -> RtmMachine.Kind.TURNSTILE;
			case "Vendor" -> RtmMachine.Kind.VENDOR;
			case "Gate" -> RtmMachine.Kind.PLATFORM_DOOR;
			default -> null;
		};
		if (kind == null) {
			return null;
		}
		return machine(pack, id, root, kind, new Vec(0, 0, 0));
	}

	/** A signal of the RTM format (ModelSignal_*.json). */
	static RtmMachine parseSignal(Path pack, String json) throws IOException {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		String id = root.has("signalName") ? root.get("signalName").getAsString() : "";
		if (id.isBlank() || id.length() > 64 || !root.has("model")) {
			throw new IOException("not a signal definition");
		}
		Vec body = new Vec(0, 0, 0);
		if (root.has("modelPartsBody") && root.getAsJsonObject("modelPartsBody").has("pos")) {
			body = vec(root.getAsJsonObject("modelPartsBody").getAsJsonArray("pos"));
		}
		return machine(pack, id, root, RtmMachine.Kind.SIGNAL, body);
	}

	private static RtmMachine machine(Path pack, String id, JsonObject root, RtmMachine.Kind kind, Vec body)
			throws IOException {
		JsonObject model = root.getAsJsonObject("model");
		String light = "";
		Map<String, RtmVehicle.Texture> textures = new LinkedHashMap<>();
		// [material, texture, option...]; "Light" is followed by the texture of the lit parts
		for (JsonElement entry : model.getAsJsonArray("textures")) {
			JsonArray t = entry.getAsJsonArray();
			boolean blend = false;
			for (int i = 2; i < t.size(); i++) {
				blend |= t.get(i).getAsString().contains("AlphaBlend");
				if (t.get(i).getAsString().equals("Light") && i + 1 < t.size()) {
					light = t.get(i + 1).getAsString();
				}
			}
			textures.put(t.get(0).getAsString(), new RtmVehicle.Texture(t.get(1).getAsString(), blend));
		}
		return new RtmMachine(id, pack, new RtmVehicle.Part(model.get("modelFile").getAsString(), textures),
				string(model, "rendererPath"), kind, light, string(root, "sound_OnActivate"), body);
	}

	static RtmRail parseRail(Path pack, String json) throws IOException {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		String id = root.get("railName").getAsString();
		if (id.isBlank() || id.length() > 64 || !root.has("model")) {
			throw new IOException("not a rail definition");
		}
		JsonObject model = root.getAsJsonObject("model");
		Matcher gauge = GAUGE.matcher(id + " " + string(root, "tags"));
		return new RtmRail(id, pack, part(model), string(model, "rendererPath"),
				gauge.find() ? Integer.parseInt(gauge.group(1)) : 1067);
	}

	static RtmVehicle parse(Path pack, String json) throws IOException {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		String id = root.get("trainName").getAsString();
		if (id.isBlank() || id.length() > 64) {
			throw new IOException("bad trainName");
		}
		if (!root.has("trainModel2")) {
			throw new IOException("only the trainModel2 format is supported");
		}
		VehicleSpec base = VehicleSpec.BUILT_IN;
		// RTM units: blocks per tick and blocks per tick², 20 ticks a second
		double length = clamp(number(root, "trainDistance", base.carLength() / 2) * 2, 8, 40);
		double max = base.maxSpeed();
		if (root.has("maxSpeed")) {
			JsonArray speeds = root.getAsJsonArray("maxSpeed");
			max = clamp(speeds.get(speeds.size() - 1).getAsDouble() * 20, 5, 100);
		}
		double acceleration = clamp(number(root, "accelerateion",
				number(root, "acceleration", base.acceleration() / 400)) * 400, 0.2, 2.5);
		double deceleration = clamp(number(root, "deceleration", base.deceleration() / 400) * 400, 0.3, 2.5);

		List<Vec> seats = new ArrayList<>();
		if (root.has("slotPos")) {
			for (JsonElement seat : root.getAsJsonArray("slotPos")) {
				if (seats.size() < 64) {
					seats.add(vec(seat.getAsJsonArray()));
				}
			}
		} else if (root.has("seatPos")) {
			for (JsonElement seat : root.getAsJsonArray("seatPos")) {
				if (seats.size() < 64) {
					seats.add(vec(seat.getAsJsonArray()).scale(1 / 16.0));
				}
			}
		}
		Vec cab = root.has("playerPos") ? vec(root.getAsJsonArray("playerPos").get(0).getAsJsonArray())
				: new Vec(0, 0.25, length / 2 - 1);

		List<RtmVehicle.Bogie> bogies = new ArrayList<>();
		JsonArray positions = root.has("bogiePos") ? root.getAsJsonArray("bogiePos") : new JsonArray();
		for (int i = 0; i < Math.min(positions.size(), 4); i++) {
			JsonObject model = null;
			if (root.has("bogieModel3")) {
				JsonArray list = root.getAsJsonArray("bogieModel3");
				model = list.get(Math.min(i, list.size() - 1)).getAsJsonObject();
			} else if (root.has("bogieModel2")) {
				model = root.getAsJsonObject("bogieModel2");
			}
			// some packs name a Java class for the bogie, which cannot be used
			if (model != null && !string(model, "modelFile").toLowerCase().endsWith(".class")) {
				bogies.add(new RtmVehicle.Bogie(part(model), vec(positions.get(i).getAsJsonArray())));
			}
		}
		VehicleSpec spec = new VehicleSpec(length, max, acceleration, deceleration,
				seats.isEmpty() ? base.seats() : seats.size());
		JsonObject body = root.getAsJsonObject("trainModel2");
		return new RtmVehicle(id, pack, spec, part(body), List.copyOf(bogies),
				List.copyOf(seats), cab, string(body, "rendererPath"), string(root, "soundScriptPath"),
				string(root, "sound_Horn"),
				string(root, "sound_DoorOpen"), string(root, "sound_DoorClose"),
				string(root, "sound_BrakeRelease"), rollsign(root));
	}

	private static RtmVehicle.Part part(JsonObject model) {
		Map<String, RtmVehicle.Texture> textures = new LinkedHashMap<>();
		for (JsonElement entry : model.getAsJsonArray("textures")) {
			JsonArray t = entry.getAsJsonArray();
			textures.put(t.get(0).getAsString(), new RtmVehicle.Texture(t.get(1).getAsString(),
					t.size() > 2 && t.get(2).getAsString().contains("AlphaBlend")));
		}
		return new RtmVehicle.Part(model.get("modelFile").getAsString(), textures);
	}

	private static Rollsign rollsign(JsonObject root) {
		if (!root.has("rollsigns") || !root.has("rollsignTexture") || !root.has("rollsignNames")) {
			return Rollsign.NONE;
		}
		List<String> names = new ArrayList<>();
		root.getAsJsonArray("rollsignNames").forEach(n -> names.add(n.getAsString()));
		List<Rollsign.Panel> panels = new ArrayList<>();
		for (JsonElement entry : root.getAsJsonArray("rollsigns")) {
			JsonObject sign = entry.getAsJsonObject();
			JsonArray uv = sign.getAsJsonArray("uv");
			for (JsonElement quad : sign.getAsJsonArray("pos")) {
				Vec[] corners = new Vec[4];
				for (int i = 0; i < 4; i++) {
					corners[i] = vec(quad.getAsJsonArray().get(i).getAsJsonArray());
				}
				if (panels.size() < 64) {
					panels.add(new Rollsign.Panel(uv.get(0).getAsFloat(), uv.get(1).getAsFloat(), uv.get(2).getAsFloat(),
							uv.get(3).getAsFloat(), corners));
				}
			}
		}
		return new Rollsign(root.get("rollsignTexture").getAsString(), List.copyOf(names), List.copyOf(panels));
	}

	private static String string(JsonObject object, String key) {
		return object.has(key) ? object.get(key).getAsString() : "";
	}

	private static double number(JsonObject object, String key, double fallback) {
		return object.has(key) ? object.get(key).getAsDouble() : fallback;
	}

	private static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}

	private static Vec vec(JsonArray a) {
		return new Vec(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
	}
}
