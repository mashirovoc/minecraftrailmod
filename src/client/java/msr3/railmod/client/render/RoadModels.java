package msr3.railmod.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import msr3.railmod.RailMod;
import msr3.railmod.road.RoadPacks;
import msr3.railmod.road.RoadVehicle;
import msr3.railmod.rtm.ObjParser;
import msr3.railmod.rtm.MqoParser;
import msr3.railmod.rtm.PackFiles;
import msr3.railmod.rtm.RtmMachine;
import msr3.railmod.rtm.ScriptHost;
import msr3.railmod.track.Vec;
import org.joml.Matrix4f;
import java.util.ArrayList;
import java.util.Optional;
import net.minecraft.client.renderer.MultiBufferSource;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Draws road pack vehicles: what their script shows standing still, or else the whole model. */
public final class RoadModels {
	private static final float[] IDENTITY = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0};
	private static final Map<String, List<ScriptHost.Draw>> DRAWS = new HashMap<>();
	private static final Map<String, Optional<ScriptHost>> SCRIPTS = new HashMap<>();
	/** Steps a door's opening is cut into: draws are kept per step. */
	private static final int STEPS = 20;

	private RoadModels() {
	}

	private static final Map<String, List<String>> OBJECTS = new HashMap<>();

	public static void clear() {
		DRAWS.clear();
		SCRIPTS.clear();
		OBJECTS.clear();
	}

	/**
	 * Draws with the model's lowest point at the current height; false if there is nothing to draw. door is how
	 * far a bus's doors are open, 0 to 1.
	 */
	public static boolean render(String id, float door, float front, boolean braking, PoseStack matrices,
			MultiBufferSource consumers, int light) {
		RoadVehicle vehicle = RoadPacks.vehicles().get(id);
		if (vehicle == null) {
			return false;
		}
		int step = vehicle.bus() ? Math.round(door * STEPS) : 0;
		int ahead = vehicle.bus() ? Math.round(front * STEPS) : 0;
		boolean brake = vehicle.bus() && braking;
		List<ScriptHost.Draw> draws = DRAWS.computeIfAbsent(id + "|" + step + "|" + ahead + "|" + brake,
				key -> vehicle.bus() ? bus(vehicle, step / (float) STEPS, ahead / (float) STEPS, brake) : draws(vehicle));
		if (draws.isEmpty()) {
			return false;
		}
		matrices.pushPose();
		matrices.translate(0, -RoadPacks.size(id).floor(), 0);
		// the inside is lit, and of the two ends the head lamps' layer is the one shown
		PackModels.interiorLit = true;
		PackModels.end = 1;
		boolean drawn = PackModels.render(vehicle.pack(), vehicle.body(), draws, matrices, consumers, light, 0);
		matrices.popPose();
		return drawn;
	}

	/** Whether the vehicle's own script draws its lamps. */
	public static boolean scripted(String id) {
		RoadVehicle vehicle = RoadPacks.vehicles().get(id);
		return vehicle != null && !vehicle.renderScript().isEmpty() && script(vehicle) != null;
	}

	private static ScriptHost script(RoadVehicle vehicle) {
		ScriptHost host = SCRIPTS.computeIfAbsent(vehicle.id(), key -> {
			try {
				return Optional.of(new ScriptHost(PackFiles.text(PackFiles.read(vehicle.pack(), vehicle.renderScript())),
						vehicle.id()));
			} catch (IOException e) {
				RailMod.LOGGER.warn("Cannot read {}: {}", vehicle.renderScript(), e.toString());
				return Optional.empty();
			}
		}).orElse(null);
		return host == null || host.failure() != null ? null : host;
	}

	/** A bus with its doors part open: by its script when it has one, else by its door description. */
	private static List<ScriptHost.Draw> bus(RoadVehicle vehicle, float door, float front, boolean braking) {
		List<String> objects = objects(vehicle.id(), vehicle.pack(), vehicle.body().modelFile());
		if (objects.isEmpty()) {
			return List.of();
		}
		ScriptHost host = vehicle.renderScript().isEmpty() ? null : script(vehicle);
		if (host != null) {
			// RTM's train state: notch, head lamps on, inside lamps on, doors 0 to 60
			int[] data = new int[19];
			data[1] = braking ? -4 : 4;
			data[4] = door > 0 || front > 0 ? 3 : 0;
			data[5] = 1;
			data[11] = 1;
			data[16] = Math.round(door * 60);
			data[17] = Math.round(front * 60);
			var scripted = host.frame(new ScriptHost.State(1, 0, data, braking ? 0 : 30, data[1]));
			if (scripted != null) {
				return scripted.stream().filter(x -> x.pass() == 0 && !x.objects().get(0).equals("@quad")).toList();
			}
			RailMod.LOGGER.warn("Script {} switched off: {}", vehicle.renderScript(), host.failure());
		}
		List<ScriptHost.Draw> draws = new ArrayList<>();
		List<String> still = new ArrayList<>(objects);
		for (RoadVehicle.Door leaf : vehicle.doors()) {
			leaf(draws, still, leaf, new Matrix4f(), door);
		}
		draws.add(new ScriptHost.Draw(List.copyOf(still), IDENTITY, false, 0));
		// the lit layers of the textures: inside lamps, then head lamps
		for (ScriptHost.Draw draw : List.copyOf(draws)) {
			draws.add(new ScriptHost.Draw(draw.objects(), draw.matrix(), false, 2));
			draws.add(new ScriptHost.Draw(draw.objects(), draw.matrix(), false, 3));
		}
		return draws;
	}

	private static void leaf(List<ScriptHost.Draw> draws, List<String> still, RoadVehicle.Door door, Matrix4f parent,
			float open) {
		Matrix4f m = new Matrix4f(parent);
		for (RoadVehicle.Move move : door.moves()) {
			Vec axis = move.axis();
			if (move.angle() == 0) {
				m.translate((float) (axis.x() * open), (float) (axis.y() * open), (float) (axis.z() * open));
			} else {
				Vec at = door.pivot();
				Vec turn = axis.normalize();
				m.translate((float) at.x(), (float) at.y(), (float) at.z())
						.rotate((float) Math.toRadians(move.angle() * open), (float) turn.x(), (float) turn.y(), (float) turn.z())
						.translate((float) -at.x(), (float) -at.y(), (float) -at.z());
			}
		}
		still.removeAll(door.objects());
		draws.add(new ScriptHost.Draw(door.objects(), new float[] {m.m00(), m.m10(), m.m20(), m.m30(), m.m01(), m.m11(),
				m.m21(), m.m31(), m.m02(), m.m12(), m.m22(), m.m32()}, false, 0));
		door.children().forEach(child -> leaf(draws, still, child, m, open));
	}

	/** A three-lamp signal head with lamp 0 (green), 1 (yellow) or 2 (red) lit; false without a pack for it. */
	public static boolean signal(int colour, PoseStack matrices, MultiBufferSource consumers, int light) {
		RtmMachine machine = RoadPacks.signal();
		// in RTM's three-lamp heads light1 is red, light3 green
		return machine != null && fitting(machine, objects(machine), "light" + (3 - colour), matrices, consumers, light);
	}

	/** The crossing alarm post, lamp 0 or 1 lit, or neither when -1; false without a pack for it. */
	public static boolean alarm(int lamp, PoseStack matrices, MultiBufferSource consumers, int light) {
		RtmMachine machine = RoadPacks.alarm();
		if (machine == null) {
			return false;
		}
		List<String> dark = objects(machine).stream().filter(o -> !o.startsWith("glow")).toList();
		return fitting(machine, dark, lamp < 0 ? null : lamp == 0 ? "glow_l" : "glow_r", matrices, consumers, light);
	}

	private static boolean fitting(RtmMachine machine, List<String> shown, String lit, PoseStack matrices,
			MultiBufferSource consumers, int light) {
		if (shown.isEmpty()) {
			return false;
		}
		List<ScriptHost.Draw> draws = new java.util.ArrayList<>();
		draws.add(new ScriptHost.Draw(shown, IDENTITY, false, 0));
		if (lit != null) {
			draws.add(new ScriptHost.Draw(List.of(lit), IDENTITY, true, 2));
		}
		PackModels.interiorLit = true;
		PackModels.end = 0;
		return PackModels.renderMachine(machine, draws, matrices, consumers, light);
	}

	private static List<String> objects(RtmMachine machine) {
		return objects(machine.id(), machine.pack(), machine.model().modelFile());
	}

	private static List<String> objects(String id, java.nio.file.Path pack, String file) {
		return OBJECTS.computeIfAbsent(id, key -> {
			try {
				return read(file, PackFiles.text(PackFiles.read(pack, file))).faces().stream().map(x -> x.object()).distinct()
						.toList();
			} catch (IOException e) {
				RailMod.LOGGER.warn("Cannot read {}: {}", file, e.toString());
				return List.of();
			}
		});
	}

	private static List<ScriptHost.Draw> draws(RoadVehicle vehicle) {
		try {
			var data = read(vehicle.body().modelFile(),
					PackFiles.text(PackFiles.read(vehicle.pack(), vehicle.body().modelFile())));
			List<String> objects = data.faces().stream().map(f -> f.object()).distinct().toList();
			if (!vehicle.renderScript().isEmpty()) {
				ScriptHost host = new ScriptHost(PackFiles.text(PackFiles.read(vehicle.pack(), vehicle.renderScript())),
						vehicle.id());
				var scripted = host.frame(new ScriptHost.State(1, 0, new int[19], 0, 0));
				// a script that shows less than half of the model's parts needs more of RTM than is here
				if (scripted != null && scripted.stream().filter(d -> d.pass() == 0).flatMap(d -> d.objects().stream())
						.distinct().filter(objects::contains).count() * 2 >= objects.size()) {
					return scripted.stream().filter(d -> d.pass() == 0).toList();
				}
			}
			return List.of(new ScriptHost.Draw(objects, IDENTITY, false, 0));
		} catch (IOException | RuntimeException e) {
			RailMod.LOGGER.warn("Cannot read road vehicle {}: {}", vehicle.id(), e.toString());
			return List.of();
		}
	}

	private static msr3.railmod.rtm.ModelData read(String file, String text) throws IOException {
		return file.toLowerCase(java.util.Locale.ROOT).endsWith(".obj") ? ObjParser.parse(text) : MqoParser.parse(text);
	}
}
