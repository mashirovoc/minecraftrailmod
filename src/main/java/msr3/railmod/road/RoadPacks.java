package msr3.railmod.road;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import msr3.railmod.RailMod;
import msr3.railmod.rtm.ModelData;
import msr3.railmod.rtm.ObjParser;
import msr3.railmod.rtm.MqoParser;
import msr3.railmod.rtm.PackFiles;
import msr3.railmod.rtm.RtmMachine;
import msr3.railmod.rtm.RtmVehicle;
import msr3.railmod.track.Vec;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Cars and buses from config/msr3railmod/road-packs, apart from the rail packs. Takes RTM's vehicle and
 * machine definitions that name a car or a bus.
 */
public final class RoadPacks {
	/** lowest and highest corner of the model, in metres. */
	public record Size(double floor, double length, double width, double height) {
		public static final Size CAR = new Size(0, 4.4, 1.8, 1.5);
		public static final Size BUS = new Size(0, 10.5, 2.5, 3.0);
	}

	private static volatile Map<String, RoadVehicle> vehicles = Map.of();
	private static final Map<String, RtmMachine> signals = new java.util.concurrent.ConcurrentSkipListMap<>();
	private static final Map<String, RtmMachine> alarms = new java.util.concurrent.ConcurrentSkipListMap<>();
	/** From packs under sound-only: heard but never driven. */
	private static volatile List<RoadVehicle> voices = List.of();
	private static final Map<String, List<double[]>> DOORWAYS = new ConcurrentHashMap<>();
	private static final Map<String, Size> SIZES = new ConcurrentHashMap<>();
	/** Which cars drive about: NPC Cars Pack's modelList.json when the user has put that pack in. */
	private static volatile List<String> carList = List.of();
	private static final java.util.regex.Pattern QUOTED = java.util.regex.Pattern.compile("\"([^\"\\n]{1,96})\"");
	/** Without a list: what has no business in street traffic. */
	private static final java.util.regex.Pattern WORKING = java.util.regex.Pattern
			.compile("ladder|crane|forklift|aerialwork|backhoe|roller|tractor|lowboy");

	private RoadPacks() {
	}

	public static Map<String, RoadVehicle> vehicles() {
		return vehicles;
	}

	public static void load(Path folder) {
		Map<String, RoadVehicle> found = new LinkedHashMap<>();
		SIZES.clear();
		DOORWAYS.clear();
		signals.clear();
		alarms.clear();
		carList = List.of();
		try {
			Files.createDirectories(folder);
			List<Path> packs;
			try (Stream<Path> files = Files.list(folder)) {
				packs = files.filter(p -> p.toString().toLowerCase(Locale.ROOT).endsWith(".zip")).sorted().toList();
			}
			for (Path pack : packs) {
				loadZip(pack, found);
			}
		} catch (IOException e) {
			RailMod.LOGGER.warn("Cannot read the road pack folder {}", folder, e);
		}
		Map<String, RoadVehicle> heard = new LinkedHashMap<>();
		Path quiet = folder.resolve("sound-only");
		if (Files.isDirectory(quiet)) {
			try (Stream<Path> files = Files.list(quiet)) {
				files.filter(p -> p.toString().toLowerCase(Locale.ROOT).endsWith(".zip")).sorted().toList()
						.forEach(p -> loadZip(p, heard));
			} catch (IOException e) {
				RailMod.LOGGER.warn("Cannot read {}", quiet, e);
			}
		}
		voices = List.copyOf(heard.values());
		vehicles = java.util.Collections.unmodifiableMap(found);
		RailMod.LOGGER.info("Loaded {} road vehicle(s), {} of them buses", found.size(),
				found.values().stream().filter(RoadVehicle::bus).count());
	}

	private static void loadZip(Path pack, Map<String, RoadVehicle> found) {
		List<String> inner = new ArrayList<>();
		// read in one pass: the big packs have thousands of entries
		try (ZipFile zip = new ZipFile(pack.toFile(), Charset.forName("windows-31j"))) {
			for (var entries = zip.entries(); entries.hasMoreElements();) {
				ZipEntry entry = entries.nextElement();
				if (entry.getName().endsWith("NPCCarsPack/modelList.json")) {
					try (InputStream in = zip.getInputStream(entry)) {
						readList(in.readNBytes(1 << 20));
					}
				} else if (entry.getName().toLowerCase(Locale.ROOT).endsWith(".zip")) {
					inner.add(entry.getName());
				} else if (definition(entry.getName())) {
					try (InputStream in = zip.getInputStream(entry)) {
						add(pack, entry.getName(), in.readNBytes(1 << 20), found);
					}
				}
			}
		} catch (IOException e) {
			RailMod.LOGGER.warn("Cannot read road pack {}: {}", pack.getFileName(), e.toString());
		}
		for (String name : inner) {
			Path nested = PackFiles.nestedPack(pack, name);
			try {
				for (String file : PackFiles.list(nested)) {
					if (file.endsWith("NPCCarsPack/modelList.json")) {
						readList(PackFiles.read(nested, file));
					} else if (definition(file)) {
						add(nested, file, PackFiles.read(nested, file), found);
					}
				}
			} catch (IOException e) {
				RailMod.LOGGER.warn("Cannot read {} in {}: {}", name, pack.getFileName(), e.toString());
			}
		}
	}

	/** The file is a loose list of names, "!name" taking one out again; its notes in Japanese match nothing. */
	private static void readList(byte[] bytes) {
		var found = QUOTED.matcher(PackFiles.text(bytes));
		List<String> names = new ArrayList<>();
		while (found.find() && names.size() < 4000) {
			names.add(found.group(1));
		}
		carList = List.copyOf(names);
	}

	/** Whether a car may appear in traffic. */
	static boolean inTraffic(String id, List<String> list) {
		// fire engines and the airport crash truck stay out of everyday traffic, listed or not
		if (id.contains("FireFighter")) {
			return false;
		}
		if (list.isEmpty()) {
			return !WORKING.matcher(id.toLowerCase(Locale.ROOT)).find();
		}
		return !list.contains("!" + id) && list.stream().anyMatch(n -> !n.startsWith("!") && id.contains(n));
	}

	private static boolean definition(String name) {
		String file = name.substring(name.lastIndexOf('/') + 1);
		return file.endsWith(".json") && (file.startsWith("ModelVehicle_") || file.startsWith("ModelMachine_")
				|| file.startsWith("ModelTrain_")
				|| file.startsWith("ModelSignal_") || file.startsWith("ModelCrossing_"));
	}

	private static void add(Path pack, String file, byte[] bytes, Map<String, RoadVehicle> found) {
		try {
			String name = file.substring(file.lastIndexOf('/') + 1);
			if (name.startsWith("ModelSignal_") || name.startsWith("ModelCrossing_")) {
				boolean signal = name.startsWith("ModelSignal_");
				RtmMachine machine = fitting(pack, PackFiles.text(bytes), signal);
				(signal ? signals : alarms).put(machine.id(), machine);
				return;
			}
			RoadVehicle vehicle = parse(pack, file, PackFiles.text(bytes));
			if (vehicle != null) {
				found.put(vehicle.id(), vehicle);
			}
		} catch (IOException | RuntimeException e) {
			RailMod.LOGGER.debug("Skipping {} in {}: {}", file, pack.getFileName(), e.toString());
		}
	}

	/** A signal head (RTM's ModelSignal) or a crossing alarm (made by tools/crossing). */
	private static RtmMachine fitting(Path pack, String json, boolean signal) throws IOException {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		String id = root.get(signal ? "signalName" : "name").getAsString();
		if (id.isBlank() || id.length() > 96 || !root.has("model")) {
			throw new IOException("not a definition");
		}
		JsonObject model = root.getAsJsonObject("model");
		Map<String, RtmVehicle.Texture> textures = new LinkedHashMap<>();
		String lit = root.has("lightTexture") ? root.get("lightTexture").getAsString() : "";
		for (JsonElement entry : model.getAsJsonArray("textures")) {
			JsonArray t = entry.getAsJsonArray();
			String texture = t.get(1).getAsString();
			textures.put(t.get(0).getAsString(), new RtmVehicle.Texture(texture, false));
			// RTM keeps the lit lamps in a second picture beside the first
			if (signal && lit.isEmpty() && texture.endsWith(".png")) {
				lit = texture.substring(0, texture.length() - 4) + "_light0.png";
			}
		}
		return new RtmMachine(id, pack, new RtmVehicle.Part(model.get("modelFile").getAsString(), textures), "",
				RtmMachine.Kind.SIGNAL, lit, "", new Vec(0, 0, 0));
	}

	/**
	 * A bus is an RTM rail vehicle (ModelTrain): only those say how doors move and where lamps are. Cars are the
	 * vehicle and machine definitions. Null for anything else: bus stops, signals, wagons, machine-only buses.
	 */
	static RoadVehicle parse(Path pack, String file, String json) throws IOException {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		String name = file.substring(file.lastIndexOf('/') + 1);
		boolean train = name.startsWith("ModelTrain_");
		String id = root.get(train ? "trainName" : "name").getAsString();
		String part = train ? "trainModel2" : "model";
		if (id.isBlank() || id.length() > 96 || !root.has(part)) {
			throw new IOException("not a vehicle definition");
		}
		JsonObject model = root.getAsJsonObject(part);
		String modelFile = model.get("modelFile").getAsString();
		String tags = string(root, "tags").toLowerCase(Locale.ROOT);
		String about = (id + " " + tags + " " + modelFile).toLowerCase(Locale.ROOT);
		if (about.contains("busstop") || about.contains("signal") || about.contains("_bs") || about.contains("trailer")) {
			return null;
		}
		boolean bus = about.contains("bus") || about.contains("aero") || about.contains("kr290");
		boolean car = !train && !bus && (name.startsWith("ModelVehicle_") || (" " + tags + " ").contains(" car ")
				|| about.contains("hojyocars"));
		if (!car && !(train && bus)) {
			return null;
		}
		Map<String, RtmVehicle.Texture> textures = new LinkedHashMap<>();
		for (JsonElement entry : model.getAsJsonArray("textures")) {
			JsonArray t = entry.getAsJsonArray();
			textures.put(t.get(0).getAsString(), new RtmVehicle.Texture(t.get(1).getAsString(),
					t.size() > 2 && t.get(2).getAsString().contains("AlphaBlend")));
		}
		List<RoadVehicle.Door> doors = new ArrayList<>();
		List<Vec> lamps = new ArrayList<>();
		List<Vec> seats = new ArrayList<>();
		if (train) {
			if (root.has("slotPos")) {
				root.getAsJsonArray("slotPos").forEach(p -> {
					if (seats.size() < 64) {
						seats.add(vec(p.getAsJsonArray()));
					}
				});
			}
			for (String side : new String[] {"door_left", "door_right"}) {
				if (root.has(side)) {
					root.getAsJsonArray(side).forEach(d -> doors.add(door(d.getAsJsonObject(), 0)));
				}
			}
			for (String list : new String[] {"headLights", "tailLights"}) {
				if (root.has(list)) {
					root.getAsJsonArray(list).forEach(l -> lamps.add(vec(l.getAsJsonObject().getAsJsonArray("pos"))));
				}
			}
		}
		return new RoadVehicle(id, pack, new RtmVehicle.Part(modelFile, textures), string(model, "rendererPath"), !car,
				List.copyOf(doors), List.copyOf(lamps), string(root, "soundScriptPath"), string(root, "sound_DoorOpen"),
				List.copyOf(seats));
	}

	private static String string(JsonObject object, String key) {
		return object.has(key) ? object.get(key).getAsString() : "";
	}

	private static Vec vec(JsonArray a) {
		return new Vec(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
	}

	/** RTM's door description: "transform" is a list of slides [x, y, z] and turns [angle, axis x, y, z]. */
	private static RoadVehicle.Door door(JsonObject d, int depth) {
		List<String> objects = new ArrayList<>();
		d.getAsJsonArray("objects").forEach(o -> objects.add(o.getAsString()));
		List<RoadVehicle.Move> moves = new ArrayList<>();
		for (JsonElement entry : d.getAsJsonArray("transform")) {
			JsonArray m = entry.getAsJsonArray();
			moves.add(m.size() == 4
					? new RoadVehicle.Move(new Vec(m.get(1).getAsDouble(), m.get(2).getAsDouble(), m.get(3).getAsDouble()),
							m.get(0).getAsDouble())
					: new RoadVehicle.Move(vec(m), 0));
		}
		List<RoadVehicle.Door> children = new ArrayList<>();
		if (depth < 3 && d.has("childParts")) {
			d.getAsJsonArray("childParts").forEach(child -> children.add(door(child.getAsJsonObject(), depth + 1)));
		}
		return new RoadVehicle.Door(List.copyOf(objects), vec(d.getAsJsonArray("pos")), List.copyOf(moves), List.copyOf(children));
	}

	/** The bus whose sounds stand in for those that have none. */
	public static RoadVehicle voice() {
		return Stream.concat(voices.stream(), vehicles.values().stream())
				.filter(v -> v.bus() && !v.soundScript().isEmpty()).findFirst().orElse(null);
	}

	/**
	 * The stretches of the left side, along the bus, where its doors are: from the model's door parts, the
	 * frontmost first. A plain bus has one in front and one in the middle.
	 */
	public static List<double[]> doorways(String id) {
		RoadVehicle vehicle = vehicles.get(id);
		double half = (vehicle == null ? Size.BUS : size(id)).length() / 2;
		List<double[]> plain = List.of(new double[] {half - 2, half - 0.9}, new double[] {-0.8, 0.5});
		if (vehicle == null) {
			return plain;
		}
		return DOORWAYS.computeIfAbsent(vehicle.pack() + "!" + vehicle.body().modelFile(), key -> {
			try {
				ModelData data = read(vehicle.body().modelFile(),
						PackFiles.text(PackFiles.read(vehicle.pack(), vehicle.body().modelFile())));
				Map<String, double[]> parts = new LinkedHashMap<>();
				for (var face : data.faces()) {
					String name = face.object().toLowerCase(Locale.ROOT);
					if (!name.contains("door") || name.contains("light")) {
						continue;
					}
					for (Vec c : face.corners()) {
						if (c.x() > 0.5) {
							double[] range = parts.computeIfAbsent(name, n -> new double[] {c.z(), c.z()});
							range[0] = Math.min(range[0], c.z());
							range[1] = Math.max(range[1], c.z());
						}
					}
				}
				// leaves of one door touch or overlap
				List<double[]> merged = new ArrayList<>();
				parts.values().stream().sorted(java.util.Comparator.comparingDouble(r -> r[0])).forEach(r -> {
					double[] last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
					if (last != null && r[0] <= last[1] + 0.25) {
						last[1] = Math.max(last[1], r[1]);
					} else {
						merged.add(r.clone());
					}
				});
				java.util.Collections.reverse(merged);
				return merged.isEmpty() ? plain : List.copyOf(merged);
			} catch (IOException e) {
				return plain;
			}
		});
	}

	/** The road signal head to draw: a three-lamp one, or null when no pack has one. */
	public static RtmMachine signal() {
		return signals.values().stream().filter(m -> m.id().contains("T3-A1")).findFirst()
				.orElseGet(() -> signals.values().stream().filter(m -> m.id().contains("T3")).findFirst().orElse(null));
	}

	/** The level crossing alarm post, or null. */
	public static RtmMachine alarm() {
		return alarms.values().stream().findFirst().orElse(null);
	}

	/** Measured from the model the first time; the plain sizes if it cannot be read. */
	public static Size size(String id) {
		RoadVehicle vehicle = vehicles.get(id);
		if (vehicle == null) {
			return Size.CAR;
		}
		return SIZES.computeIfAbsent(vehicle.pack() + "!" + vehicle.body().modelFile(), key -> {
			try {
				ModelData data = read(vehicle.body().modelFile(),
						PackFiles.text(PackFiles.read(vehicle.pack(), vehicle.body().modelFile())));
				double[] low = {1e9, 1e9, 1e9};
				double[] high = {-1e9, -1e9, -1e9};
				for (var face : data.faces()) {
					for (Vec c : face.corners()) {
						double[] p = {c.x(), c.y(), c.z()};
						for (int i = 0; i < 3; i++) {
							low[i] = Math.min(low[i], p[i]);
							high[i] = Math.max(high[i], p[i]);
						}
					}
				}
				return high[2] > low[2]
						? new Size(low[1], Math.min(20, high[2] - low[2]), Math.min(4, high[0] - low[0]), high[1] - low[1])
						: vehicle.bus() ? Size.BUS : Size.CAR;
			} catch (IOException e) {
				return vehicle.bus() ? Size.BUS : Size.CAR;
			}
		});
	}

	/**
	 * A vehicle of the asked kind at random, or "" (the plain boxy one) if the packs have none. First a pack,
	 * then a model, then its colour: a pack with a thousand colours does not crowd out the others.
	 */
	public static String pick(Random random, boolean bus) {
		Map<Path, Map<String, List<String>>> packs = new LinkedHashMap<>();
		boolean listed = !bus && vehicles.values().stream().anyMatch(v -> !v.bus() && inTraffic(v.id(), carList));
		vehicles.values().stream().filter(v -> v.bus() == bus && (!listed || inTraffic(v.id(), carList))).forEach(v -> packs
				.computeIfAbsent(v.pack(), k -> new LinkedHashMap<>())
				.computeIfAbsent(v.body().modelFile(), k -> new ArrayList<>()).add(v.id()));
		if (packs.isEmpty()) {
			return "";
		}
		var models = List.copyOf(packs.values()).get(random.nextInt(packs.size()));
		var colours = List.copyOf(models.values()).get(random.nextInt(models.size()));
		return colours.get(random.nextInt(colours.size()));
	}

	/** One bus of each model, for choosing which to drive. */
	public static List<String> busModels() {
		Map<String, String> first = new LinkedHashMap<>();
		vehicles.values().stream().filter(RoadVehicle::bus)
				.forEach(v -> first.putIfAbsent(v.pack() + "!" + v.body().modelFile(), v.id()));
		return List.copyOf(first.values());
	}

	private static msr3.railmod.rtm.ModelData read(String file, String text) throws IOException {
		return file.toLowerCase(java.util.Locale.ROOT).endsWith(".obj") ? ObjParser.parse(text) : MqoParser.parse(text);
	}
}
