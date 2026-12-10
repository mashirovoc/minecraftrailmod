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
import net.minecraft.client.renderer.MultiBufferSource;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Draws road pack vehicles: what their script shows standing still, or else the whole model. */
public final class RoadModels {
	private static final float[] IDENTITY = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0};
	private static final Map<String, List<ScriptHost.Draw>> DRAWS = new HashMap<>();

	private RoadModels() {
	}

	private static final Map<String, List<String>> OBJECTS = new HashMap<>();

	public static void clear() {
		DRAWS.clear();
		OBJECTS.clear();
	}

	/** Draws with the model's lowest point at the current height; false if there is nothing to draw. */
	public static boolean render(String id, PoseStack matrices, MultiBufferSource consumers, int light) {
		RoadVehicle vehicle = RoadPacks.vehicles().get(id);
		if (vehicle == null) {
			return false;
		}
		List<ScriptHost.Draw> draws = DRAWS.computeIfAbsent(id, key -> draws(vehicle));
		if (draws.isEmpty()) {
			return false;
		}
		matrices.pushPose();
		matrices.translate(0, -RoadPacks.size(id).floor(), 0);
		boolean drawn = PackModels.render(vehicle.pack(), vehicle.body(), draws, matrices, consumers, light, 0);
		matrices.popPose();
		return drawn;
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
		return OBJECTS.computeIfAbsent(machine.id(), key -> {
			try {
				return read(machine.model().modelFile(), PackFiles.text(PackFiles.read(machine.pack(), machine.model().modelFile())))
						.faces().stream().map(f -> f.object()).distinct().toList();
			} catch (IOException e) {
				RailMod.LOGGER.warn("Cannot read {}: {}", machine.id(), e.toString());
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
