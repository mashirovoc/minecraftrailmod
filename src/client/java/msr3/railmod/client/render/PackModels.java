package msr3.railmod.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.buffers.BufferUsage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import msr3.railmod.RailMod;
import msr3.railmod.rtm.ModelData;
import msr3.railmod.rtm.MqoParser;
import msr3.railmod.rtm.ObjParser;
import msr3.railmod.rtm.PackFiles;
import msr3.railmod.rtm.Rollsign;
import msr3.railmod.rtm.RtmMachine;
import msr3.railmod.rtm.RtmVehicle;
import msr3.railmod.rtm.ScriptHost;
import msr3.railmod.rtm.Wheels;
import com.mojang.math.Axis;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.joml.Matrix4f;
import msr3.railmod.track.Vec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Models and textures of pack vehicles, loaded on first use and kept until reload. */
public final class PackModels {
	/** lights: the lit parts of the texture ("_light0" always, 1 at the front end, 2 at the back), each may be null. */
	/** seen holds, by object, only the faces that have see-through pixels: all the glass pass has to draw. */
	private record Batch(ResourceLocation solid, ResourceLocation glass, List<ModelData.Face> faces,
			Map<String, List<ModelData.Face>> objects, ResourceLocation[] lights, Map<String, List<ModelData.Face>> seen) {
	}

	/** Which end of its train the car being drawn is: 1 the front, 2 the back, 0 neither. Set before drawing it. */
	static int end;
	/** The car being drawn: whether its interior lights are on, and its pantograph raised. */
	static boolean interiorLit = true;
	static boolean pantographUp = true;

	/** A lowered pantograph: its parts pressed down towards their own foot. */
	private static float[] folded(Batch batch, String object, float[] m) {
		if (pantographUp || !object.toLowerCase(java.util.Locale.ROOT).contains("panta")) {
			return m;
		}
		double foot = batch.objects().getOrDefault(object, List.of()).stream()
				.flatMap(f -> java.util.Arrays.stream(f.corners())).mapToDouble(Vec::y).min().orElse(0);
		float squash = 0.12f;
		float[] out = m.clone();
		for (int row = 0; row < 3; row++) {
			out[row * 4 + 3] += out[row * 4 + 1] * (float) (foot * (1 - squash));
			out[row * 4 + 1] *= squash;
		}
		return out;
	}

	private static ResourceLocation[] lights(Path pack, String file) {
		ResourceLocation[] lights = new ResourceLocation[3];
		int dot = file.lastIndexOf('.');
		for (int i = 0; i < 3 && dot > 0; i++) {
			// null when the pack has no such layer
			lights[i] = layer(pack, file.substring(0, dot) + "_light" + i + file.substring(dot), 1, 255);
		}
		return lights;
	}

	private record Key(Path pack, RtmVehicle.Part part) {
	}

	private static final Map<Key, Optional<List<Batch>>> MODELS = new HashMap<>();
	private static final List<ResourceLocation> TEXTURES = new ArrayList<>();
	private static final Map<String, Optional<ResourceLocation>> SIGNS = new HashMap<>();
	private static final Map<Batch, List<Wheels.Wheel>> WHEELS = new IdentityHashMap<>();
	private static int next;
	private static final ResourceLocation FLAT = ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");

	private PackModels() {
	}

	public static void clear() {
		TEXTURES.forEach(Minecraft.getInstance().getTextureManager()::release);
		TEXTURES.clear();
		LOADED.clear();
		BAKED.values().forEach(m -> m.values().forEach(l -> l.values().forEach(VertexBuffer::close)));
		BAKED.clear();
		MODELS.clear();
		SIGNS.clear();
		WHEELS.clear();
	}

	/** Draws the part at the current pose; false if it cannot be loaded. */
	static boolean render(Path pack, RtmVehicle.Part part, PoseStack matrices, MultiBufferSource consumers, int light) {
		var batches = MODELS.computeIfAbsent(new Key(pack, part), PackModels::load);
		if (batches.isEmpty()) {
			return false;
		}
		var pose = matrices.last();
		for (Batch batch : batches.get()) {
			VertexConsumer solid = consumers.getBuffer(RenderType.entityCutoutNoCull(batch.solid()));
			batch.faces().forEach(face -> vertices(solid, pose, face, light));
			if (batch.glass() != null) {
				VertexConsumer glass = consumers.getBuffer(RenderType.entityTranslucent(batch.glass()));
				batch.seen().values().forEach(list -> list.forEach(face -> vertices(glass, pose, face, light)));
			}
		}
		return true;
	}

	/** Draws only what a render script asked for, each with its transform (door movement). */
	static boolean render(Path pack, RtmVehicle.Part part, List<ScriptHost.Draw> draws, PoseStack matrices,
			MultiBufferSource consumers, int light) {
		return render(pack, part, draws, matrices, consumers, light, 0, false);
	}

	/**
	 * Each object of a model baked once into a buffer on the graphics card, so that a frame sends a draw call
	 * per part instead of every vertex of every car again.
	 */
	private static final Map<Batch, Map<String, Map<Integer, VertexBuffer>>> BAKED = new java.util.IdentityHashMap<>();
	private static boolean bakingFailed;
	/** Copies of a part kept for different light: outdoors there is one, a tunnel or a lit hall adds a few. */
	private static final int LIGHTS_KEPT = 8;

	/** The part baked for this light (the game's own lightmap picks the colour), or null if there is nothing to draw. */
	private static VertexBuffer baked(Batch batch, String object, int light) {
		var byLight = BAKED.computeIfAbsent(batch, b -> new HashMap<>()).computeIfAbsent(object, o -> new HashMap<>());
		VertexBuffer found = byLight.get(light);
		if (found != null) {
			return found;
		}
		List<ModelData.Face> faces = batch.objects().get(object);
		if (faces == null || faces.isEmpty()) {
			return null;
		}
		if (byLight.size() >= LIGHTS_KEPT) {
			// forget the copies and make those still in use again
			byLight.values().forEach(VertexBuffer::close);
			byLight.clear();
		}
		BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
		var pose = new PoseStack().last();
		for (ModelData.Face face : faces) {
			vertices(builder, pose, face, light);
		}
		VertexBuffer buffer = new VertexBuffer(BufferUsage.STATIC_WRITE);
		buffer.bind();
		buffer.upload(builder.buildOrThrow());
		VertexBuffer.unbind();
		byLight.put(light, buffer);
		return buffer;
	}

	/** Draws one baked part at the current pose and the script's transform. False if it could not be done. */
	private static boolean drawBaked(Batch batch, String object, PoseStack matrices, float[] m, int light, RenderType type) {
		try {
			VertexBuffer buffer = baked(batch, object, light);
			if (buffer == null) {
				return true;
			}
			var stack = RenderSystem.getModelViewStack();
			stack.pushMatrix();
			stack.mul(matrices.last().pose());
			stack.mul(new Matrix4f(m[0], m[4], m[8], 0, m[1], m[5], m[9], 0, m[2], m[6], m[10], 0, m[3], m[7], m[11], 1));
			buffer.bind();
			buffer.drawWithRenderType(type);
			VertexBuffer.unbind();
			stack.popMatrix();
			return true;
		} catch (RuntimeException | LinkageError e) {
			bakingFailed = true;
			RailMod.LOGGER.warn("Baked drawing does not work here, drawing every vertex instead: {}", e.toString());
			return false;
		}
	}

	/** The parts that are only seen from inside the car: seats, straps, racks, panels. */
	private static boolean interior(String object) {
		String name = object.toLowerCase(java.util.Locale.ROOT);
		return name.endsWith("_i") || name.contains("seat") || name.contains("strap") || name.contains("kurumaisu")
				|| name.contains("inpanel") || name.contains("ledinfo") || name.contains("crew") || name.contains("shadow")
				|| name.contains("rack");
	}

	/** Faces by object that are big enough to be seen from far away. */
	private static final Map<Batch, Map<String, List<ModelData.Face>>> BIG = new java.util.concurrent.ConcurrentHashMap<>();
	/** The smallest face drawn at each level of detail, in square metres. */
	private static final double[] SMALLEST = {0, 0.01, 0.05, 0.2};

	@SuppressWarnings("unused")
	private static double area(ModelData.Face face) {
		Vec[] c = face.corners();
		double total = 0;
		for (int i = 1; i + 1 < c.length; i++) {
			double ax = c[i].x() - c[0].x(), ay = c[i].y() - c[0].y(), az = c[i].z() - c[0].z();
			double bx = c[i + 1].x() - c[0].x(), by = c[i + 1].y() - c[0].y(), bz = c[i + 1].z() - c[0].z();
			double x = ay * bz - az * by, y = az * bx - ax * bz, z = ax * by - ay * bx;
			total += Math.sqrt(x * x + y * y + z * z) / 2;
		}
		return total;
	}

	private static List<ModelData.Face> faces(Batch batch, String object, int detail) {
		var all = batch.objects().getOrDefault(object, List.of());
		if (detail < 1 || all.isEmpty()) {
			return all;
		}
		double smallest = SMALLEST[Math.min(detail, SMALLEST.length - 1)];
		return BIG.computeIfAbsent(batch, b -> new java.util.concurrent.ConcurrentHashMap<>())
				.computeIfAbsent(object + "#" + detail, o -> all.stream().filter(face -> area(face) >= smallest).toList());
	}

	/**
	 * How much of the car is drawn, by distance: 0 all of it, then without the inside (nobody sees it from afar,
	 * and it is most of the faces) and without ever larger small parts.
	 */
	static boolean render(Path pack, RtmVehicle.Part part, List<ScriptHost.Draw> draws, PoseStack matrices,
			MultiBufferSource consumers, int light, int detail) {
		return render(pack, part, draws, matrices, consumers, light, detail, true);
	}

	private static boolean render(Path pack, RtmVehicle.Part part, List<ScriptHost.Draw> draws, PoseStack matrices,
			MultiBufferSource consumers, int light, int detail, boolean lamps) {
		var batches = MODELS.computeIfAbsent(new Key(pack, part), PackModels::load);
		if (batches.isEmpty()) {
			return false;
		}
		for (Batch batch : batches.get()) {
			// pass 0 is the solid pass, pass 1 the see-through one
			for (int pass = 0; pass <= (batch.glass() != null ? 1 : 0); pass++) {
				if (lamps && pass == 0 && !bakingFailed) {
					for (ScriptHost.Draw draw : draws) {
						if (draw.pass() != 0) {
							continue;
						}
						for (String object : draw.objects()) {
							if (detail >= 1 && interior(object)) {
								continue;
							}
							if (!drawBaked(batch, object, matrices, folded(batch, object, draw.matrix()), draw.fullBright() && interiorLit ? 0xF000F0 : light,
									RenderType.entityCutoutNoCull(batch.solid()))) {
								break;
							}
						}
					}
					continue;
				}
				VertexConsumer buffer = consumers.getBuffer(pass == 0 ? RenderType.entityCutoutNoCull(batch.solid())
						: RenderType.entityTranslucent(batch.glass()));
				for (ScriptHost.Draw draw : draws) {
					if (draw.pass() != pass) {
						continue;
					}
					float[] m = draw.matrix();
					matrices.pushPose();
					matrices.mulPose(new Matrix4f(m[0], m[4], m[8], 0, m[1], m[5], m[9], 0, m[2], m[6], m[10], 0,
							m[3], m[7], m[11], 1));
					for (String object : draw.objects()) {
						if (detail >= 1 && interior(object)) {
							continue;
						}
						for (ModelData.Face face : pass == 1 ? batch.seen().getOrDefault(object, List.of())
								: faces(batch, object, detail)) {
							vertices(buffer, matrices.last(), face, draw.fullBright() ? 0xF000F0 : light);
						}
					}
					matrices.popPose();
				}
			}
			glow(batch, draws, matrices, consumers);
			if (lamps && !bakingFailed) {
				layers(batch, draws, matrices, light, detail);
			}
			if (lamps) {
				lit(pack, batch, draws, matrices, consumers);
			}
		}
		return true;
	}

	/**
	 * The lit layers of the textures, over what the script draws in its light passes: 2 the lamps that are always
	 * on (the inside of the car), 3 the front end's, 4 the back end's. The same baked part as underneath, so
	 * the two lie exactly on each other.
	 */
	private static void layers(Batch batch, List<ScriptHost.Draw> draws, PoseStack matrices, int light, int detail) {
		for (ScriptHost.Draw draw : draws) {
			int layer = draw.pass() - 2;
			if (layer < 0 || layer > 2 || batch.lights()[layer] == null || layer > 0 && layer != end || layer == 0 && !interiorLit
					|| !draw.objects().isEmpty() && draw.objects().get(0).equals("@quad")) {
				continue;
			}
			for (String object : draw.objects()) {
				if (detail >= 1 && interior(object)) {
					continue;
				}
				if (!drawBaked(batch, object, matrices, draw.matrix(), light,
						RenderType.entityTranslucentEmissive(batch.lights()[layer]))) {
					return;
				}
			}
		}
	}

	private static void place(PoseStack matrices, float[] m) {
		matrices.mulPose(new Matrix4f(m[0], m[4], m[8], 0, m[1], m[5], m[9], 0, m[2], m[6], m[10], 0, m[3], m[7], m[11], 1));
	}

	/**
	 * What a car's script lights in its later passes: lamps (inside lights, head and tail lights) and the quads
	 * it paints itself, such as the destination sign. Drawn at full brightness.
	 */
	private static void lit(Path pack, Batch batch, List<ScriptHost.Draw> draws, PoseStack matrices,
			MultiBufferSource consumers) {
		Set<String> done = new java.util.HashSet<>();
		for (ScriptHost.Draw draw : draws) {
			if (draw.pass() < 2 || draw.objects().isEmpty()) {
				continue;
			}
			if (draw.objects().get(0).equals("@quad")) {
				if (batch != null && done.add(String.join(",", draw.objects()))) {
					quad(pack, draw, matrices, consumers);
				}
				continue;
			}
			// a texture with its own lit layer says what glows (see layers); the rest go by the part's name
			if (batch.lights()[0] != null) {
				continue;
			}
			matrices.pushPose();
			place(matrices, draw.matrix());
			for (String object : draw.objects()) {
				String name = object.toLowerCase(java.util.Locale.ROOT);
				if (!(name.contains("light") || name.contains("lamp")) || !interiorLit && name.contains("interior") || !done.add(object)) {
					continue;
				}
				// asked for each time: drawing a quad in between changes the render type
				VertexConsumer buffer = consumers.getBuffer(RenderType.eyes(batch.solid()));
				for (ModelData.Face face : batch.objects().getOrDefault(object, List.of())) {
					vertices(buffer, matrices.last(), face, 0xF000F0);
				}
			}
			matrices.popPose();
		}
	}

	/** A quad a script painted: names are "@quad", the texture file and four corners of x y z u v. */
	private static void quad(Path pack, ScriptHost.Draw draw, PoseStack matrices, MultiBufferSource consumers) {
		ResourceLocation texture = plain(pack, draw.objects().get(1));
		if (texture == null || draw.objects().size() < 22) {
			return;
		}
		float[] v = new float[20];
		try {
			for (int i = 0; i < 20; i++) {
				v[i] = Float.parseFloat(draw.objects().get(2 + i));
			}
		} catch (NumberFormatException e) {
			return;
		}
		matrices.pushPose();
		place(matrices, draw.matrix());
		var pose = matrices.last();
		VertexConsumer buffer = consumers.getBuffer(RenderType.eyes(texture));
		// both windings: the script does not say which side faces out
		for (int side = 0; side < 2; side++) {
			for (int i = 0; i < 4; i++) {
				int k = side == 0 ? i : 3 - i;
				buffer.addVertex(pose, v[k * 5], v[k * 5 + 1], v[k * 5 + 2]).setColor(0xFFFFFFFF).setUv(v[k * 5 + 3], v[k * 5 + 4])
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(pose, 0, 0, side == 0 ? 1 : -1);
			}
		}
		matrices.popPose();
	}

	/** The head, tail and other lamps a script has switched on. */
	private static void glow(Batch batch, List<ScriptHost.Draw> draws, PoseStack matrices, MultiBufferSource consumers) {
		VertexConsumer buffer = null;
		for (ScriptHost.Draw draw : draws) {
			if (draw.pass() != 0 || !draw.fullBright()) {
				continue;
			}
			for (String object : draw.objects()) {
				var faces = batch.objects().get(object);
				if (faces == null || !object.toLowerCase().contains("light")) {
					continue;
				}
				if (buffer == null) {
					buffer = consumers.getBuffer(RenderType.eyes(batch.solid()));
				}
				for (ModelData.Face face : faces) {
					vertices(buffer, matrices.last(), face, 0xF000F0);
				}
			}
		}
	}

	/**
	 * A gate or vending machine. Without script draws the whole model is drawn; a script's
	 * pass 2 is the lit signs, drawn at full brightness with the light texture.
	 */
	static boolean renderMachine(RtmMachine machine, List<ScriptHost.Draw> draws, PoseStack matrices,
			MultiBufferSource consumers, int light) {
		return renderMachine(machine, draws, matrices, consumers, light, 0);
	}

	/** As above; with lampColor the lit parts are flat discs of that colour (signals, whose lenses have none of their own). */
	static boolean renderMachine(RtmMachine machine, List<ScriptHost.Draw> draws, PoseStack matrices,
			MultiBufferSource consumers, int light, int lampColor) {
		if (draws == null || draws.isEmpty()) {
			return render(machine.pack(), machine.model(), matrices, consumers, light);
		}
		if (!render(machine.pack(), machine.model(), draws, matrices, consumers, light)) {
			return false;
		}
		ResourceLocation lit = machine.lightTexture().isEmpty() ? null
				: plain(machine.pack(), machine.lightTexture());
		for (Batch batch : MODELS.get(new Key(machine.pack(), machine.model())).orElse(List.of())) {
			// the lit parts glow: drawn as emissive, which shader packs light up as well
			VertexConsumer buffer = consumers.getBuffer(RenderType.eyes(lampColor != 0 ? FLAT
					: lit != null ? lit : batch.solid()));
			for (ScriptHost.Draw draw : draws) {
				if (draw.pass() == 2) {
					draw.objects().forEach(object -> batch.objects().getOrDefault(object, List.of())
							.forEach(face -> vertices(buffer, matrices.last(), face, 0xF000F0,
									lampColor != 0 ? lampColor : 0xFFFFFFFF)));
				}
			}
		}
		return true;
	}

	/** Distance the door part named like this slides out when open: its own width, to the right (dr) or left (dl). */
	private static double slide(String object, List<ModelData.Face> faces) {
		String name = object.toLowerCase();
		double sign = name.matches("dr\\d*(_.*)?") ? 1 : name.matches("dl\\d*(_.*)?") ? -1 : 0;
		if (sign == 0) {
			return 0;
		}
		double low = Double.MAX_VALUE;
		double high = -Double.MAX_VALUE;
		for (ModelData.Face face : faces) {
			for (Vec c : face.corners()) {
				low = Math.min(low, c.x());
				high = Math.max(high, c.x());
			}
		}
		// a leaf slides about its own width; a part that spans several doors is capped at a door
		return high > low ? sign * Math.min(high - low, 1.1) : 0;
	}

	/** A platform door: its leaves slide apart as 'open' goes from 0 to 1. */
	static boolean renderDoor(RtmMachine machine, float open, PoseStack matrices, MultiBufferSource consumers, int light) {
		var batches = MODELS.computeIfAbsent(new Key(machine.pack(), machine.model()), PackModels::load);
		if (batches.isEmpty()) {
			return false;
		}
		for (Batch batch : batches.get()) {
			for (var entry : batch.objects().entrySet()) {
				matrices.pushPose();
				matrices.translate(slide(entry.getKey(), entry.getValue()) * open, 0, 0);
				VertexConsumer solid = consumers.getBuffer(RenderType.entityCutoutNoCull(batch.solid()));
				entry.getValue().forEach(face -> vertices(solid, matrices.last(), face, light));
				if (batch.glass() != null) {
					VertexConsumer glass = consumers.getBuffer(RenderType.entityTranslucent(batch.glass()));
					entry.getValue().forEach(face -> vertices(glass, matrices.last(), face, light));
				}
				matrices.popPose();
			}
		}
		return true;
	}

	/** A whole texture of a pack, loaded once; null if it cannot be read. */
	private static ResourceLocation plain(Path pack, String file) {
		return SIGNS.computeIfAbsent(pack.resolve(file).toString(), k -> {
			try {
				return Optional.of(texture(pack, file, 0, 255));
			} catch (IOException e) {
				RailMod.LOGGER.warn("Cannot load texture {}: {}", file, e.toString());
				return Optional.empty();
			}
		}).orElse(null);
	}

	private static void vertices(VertexConsumer buffer, PoseStack.Pose pose, ModelData.Face face, int light) {
		vertices(buffer, pose, face, light, 0xFFFFFFFF);
	}

	private static void vertices(VertexConsumer buffer, PoseStack.Pose pose, ModelData.Face face, int light, int color) {
		Vec n = face.normal();
		// the render type draws quads: a triangle repeats its last corner
		for (int i = 0; i < 4; i++) {
			int corner = Math.min(i, face.corners().length - 1);
			Vec p = face.corners()[corner];
			buffer.addVertex(pose, (float) p.x(), (float) p.y(), (float) p.z())
					.setColor(color)
					.setUv(color == 0xFFFFFFFF ? face.uv()[corner * 2] : 0.5f, color == 0xFFFFFFFF ? face.uv()[corner * 2 + 1] : 0.5f)
					.setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(light)
					.setNormal(pose, (float) n.x(), (float) n.y(), (float) n.z());
		}
	}

	/** A bogie: like render(), but its wheels have turned for 'rolled' metres. */
	static boolean renderBogie(Path pack, RtmVehicle.Part part, double rolled, PoseStack matrices,
			MultiBufferSource consumers, int light) {
		var batches = MODELS.computeIfAbsent(new Key(pack, part), PackModels::load);
		if (batches.isEmpty()) {
			return false;
		}
		float[] flat = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0};
		for (Batch batch : batches.get()) {
			List<Wheels.Wheel> wheels = WHEELS.computeIfAbsent(batch, bt -> {
				List<Wheels.Wheel> found = Wheels.find(bt.faces());
				Set<ModelData.Face> turning = Collections.newSetFromMap(new IdentityHashMap<>());
				found.forEach(w -> turning.addAll(w.faces()));
				// filed beside the model's own parts, so that they can be baked like them
				bt.objects().put("@still", bt.faces().stream().filter(face -> !turning.contains(face)).toList());
				for (int i = 0; i < found.size(); i++) {
					bt.objects().put("@wheel" + i, List.copyOf(found.get(i).faces()));
				}
				return found;
			});
			RenderType type = RenderType.entityCutoutNoCull(batch.solid());
			boolean baked = !bakingFailed && drawBaked(batch, "@still", matrices, flat, light, type);
			if (!baked) {
				VertexConsumer solid = consumers.getBuffer(type);
				batch.objects().get("@still").forEach(face -> vertices(solid, matrices.last(), face, light));
			}
			for (int i = 0; i < wheels.size(); i++) {
				Wheels.Wheel wheel = wheels.get(i);
				matrices.pushPose();
				matrices.translate(0, wheel.y(), wheel.z());
				matrices.mulPose(Axis.XP.rotation((float) (rolled / wheel.radius() % (Math.PI * 2))));
				matrices.translate(0, -wheel.y(), -wheel.z());
				if (bakingFailed || !drawBaked(batch, "@wheel" + i, matrices, flat, light, type)) {
					VertexConsumer solid = consumers.getBuffer(type);
					wheel.faces().forEach(face -> vertices(solid, matrices.last(), face, light));
				}
				matrices.popPose();
			}
		}
		return true;
	}

	/** The selected row of the destination sign on each of its panels. */
	static void renderSign(Path pack, Rollsign sign, int selected, PoseStack matrices, MultiBufferSource consumers,
			int light) {
		if (sign.names().isEmpty() || sign.panels().isEmpty()) {
			return;
		}
		ResourceLocation texture = plain(pack, sign.texture());
		if (texture == null) {
			return;
		}
		int row = Math.floorMod(selected, sign.names().size());
		VertexConsumer buffer = consumers.getBuffer(RenderType.entityCutoutNoCull(texture));
		var pose = matrices.last();
		for (Rollsign.Panel panel : sign.panels()) {
			float height = (panel.v1() - panel.v0()) / sign.names().size();
			float top = panel.v0() + height * row;
			float[][] uv = {{panel.u1(), top}, {panel.u1(), top + height}, {panel.u0(), top + height}, {panel.u0(), top}};
			Vec[] c = panel.corners();
			Vec n = c[1].sub(c[0]).normalize();
			Vec across = c[3].sub(c[0]).normalize();
			Vec normal = new Vec(n.y() * across.z() - n.z() * across.y(), n.z() * across.x() - n.x() * across.z(),
					n.x() * across.y() - n.y() * across.x());
			// outwards from the car, and lifted a little so it does not flicker against the body
			if (normal.x() * c[0].x() + normal.z() * c[0].z() < 0) {
				normal = normal.scale(-1);
			}
			for (int i = 0; i < 4; i++) {
				Vec p = c[i].add(normal.scale(0.012));
				buffer.addVertex(pose, (float) p.x(), (float) p.y(), (float) p.z())
						.setColor(0xFFFFFFFF)
						.setUv(uv[i][0], uv[i][1])
						.setOverlay(OverlayTexture.NO_OVERLAY)
						.setLight(light)
						.setNormal(pose, (float) normal.x(), (float) normal.y(), (float) normal.z());
			}
		}
	}

	/** A failure is remembered, so a broken model is reported once and not retried. */
	private static Optional<List<Batch>> load(Key key) {
		RtmVehicle.Part part = key.part();
		try {
			String text = PackFiles.text(PackFiles.read(key.pack(), part.modelFile()));
			ModelData model = part.modelFile().toLowerCase().endsWith(".obj")
					? ObjParser.parse(text) : MqoParser.parse(text);
			Map<String, List<ModelData.Face>> byMaterial = new LinkedHashMap<>();
			model.faces().forEach(f -> byMaterial.computeIfAbsent(f.material(), m -> new ArrayList<>()).add(f));

			List<Batch> batches = new ArrayList<>();
			for (var entry : byMaterial.entrySet()) {
				// machine packs name one texture "default" for every material
				RtmVehicle.Texture texture = part.textures().getOrDefault(entry.getKey(), part.textures().get("default"));
				if (texture == null && entry.getKey().isEmpty() && !part.textures().isEmpty()) {
					// faces without a material take the first texture
					texture = part.textures().values().iterator().next();
				}
				if (texture == null) {
					RailMod.LOGGER.warn("{}: no texture for material {}", part.modelFile(), entry.getKey());
					continue;
				}
				Map<String, List<ModelData.Face>> objects = new HashMap<>();
				entry.getValue().forEach(f -> objects.computeIfAbsent(f.object(), o -> new ArrayList<>()).add(f));
				boolean blend = texture.translucent();
				batches.add(new Batch(texture(key.pack(), texture.file(), blend ? 250 : 0, 255),
						blend ? layer(key.pack(), texture.file(), 1, 249) : null, entry.getValue(),
						objects, lights(key.pack(), texture.file()),
						blend ? seeThrough(key.pack(), texture.file(), objects) : Map.of()));
			}
			return Optional.of(batches);
		} catch (IOException | RuntimeException e) {
			RailMod.LOGGER.warn("Cannot load model {}: {}", part.modelFile(), e.toString());
			return Optional.empty();
		}
	}

	/**
	 * The faces whose part of the texture has pixels that are partly see-through. A car is mostly solid paint, and
	 * drawing all of it a second time for the sake of its windows cost most of its drawing time.
	 */
	private static Map<String, List<ModelData.Face>> seeThrough(Path pack, String file,
			Map<String, List<ModelData.Face>> objects) throws IOException {
		Map<String, List<ModelData.Face>> seen = new HashMap<>();
		try (NativeImage image = NativeImage.read(PackFiles.read(pack, file))) {
			int width = image.getWidth();
			int height = image.getHeight();
			// how many partly see-through pixels lie above and left of each point
			int[] sum = new int[(width + 1) * (height + 1)];
			for (int y = 0; y < height; y++) {
				int row = 0;
				for (int x = 0; x < width; x++) {
					int alpha = image.getPixel(x, y) >>> 24;
					row += alpha > 0 && alpha < 250 ? 1 : 0;
					sum[(y + 1) * (width + 1) + x + 1] = sum[y * (width + 1) + x + 1] + row;
				}
			}
			objects.forEach((object, faces) -> {
				List<ModelData.Face> through = faces.stream().filter(face -> {
					float u0 = 1e9f, v0 = 1e9f, u1 = -1e9f, v1 = -1e9f;
					for (int i = 0; i < face.corners().length; i++) {
						u0 = Math.min(u0, face.uv()[i * 2]);
						u1 = Math.max(u1, face.uv()[i * 2]);
						v0 = Math.min(v0, face.uv()[i * 2 + 1]);
						v1 = Math.max(v1, face.uv()[i * 2 + 1]);
					}
					if (u0 < -0.001f || v0 < -0.001f || u1 > 1.001f || v1 > 1.001f) {
						// a repeated texture: keep it
						return sum[sum.length - 1] > 0;
					}
					int x0 = Math.max(0, Math.min(width - 1, (int) (u0 * width)));
					int y0 = Math.max(0, Math.min(height - 1, (int) (v0 * height)));
					int x1 = Math.max(x0 + 1, Math.min(width, (int) Math.ceil(u1 * width)));
					int y1 = Math.max(y0 + 1, Math.min(height, (int) Math.ceil(v1 * height)));
					return sum[y1 * (width + 1) + x1] - sum[y0 * (width + 1) + x1] - sum[y1 * (width + 1) + x0]
							+ sum[y0 * (width + 1) + x0] > 0;
				}).toList();
				if (!through.isEmpty()) {
					seen.put(object, through);
				}
			});
		}
		return seen;
	}

	/** Each picture is on the graphics card once, however many cars and layers use it. */
	private static final Map<String, Optional<ResourceLocation>> LOADED = new HashMap<>();

	/**
	 * The texture with only the pixels whose opacity is in [min, max]. Blended materials
	 * are split into the solid body and the see-through glass, drawn separately.
	 */
	static ResourceLocation texture(Path pack, String file, int min, int max) throws IOException {
		ResourceLocation id = load(pack, file, min, max, false);
		if (id == null) {
			throw new IOException("no such texture: " + file);
		}
		return id;
	}

	/** The same for a layer that may not be there: null when the file is missing or nothing of it is left. */
	private static ResourceLocation layer(Path pack, String file, int min, int max) {
		try {
			return load(pack, file, min, max, true);
		} catch (IOException e) {
			return null;
		}
	}

	private static ResourceLocation load(Path pack, String file, int min, int max, boolean optional) throws IOException {
		String key = pack + "|" + file + "|" + min + "|" + max + "|" + optional;
		var known = LOADED.get(key);
		if (known != null) {
			return known.orElse(null);
		}
		NativeImage image;
		try {
			image = NativeImage.read(PackFiles.read(pack, file));
		} catch (IOException e) {
			LOADED.put(key, Optional.empty());
			throw e;
		}
		boolean any = min == 0 && max >= 255;
		if (!any) {
			for (int y = 0; y < image.getHeight(); y++) {
				for (int x = 0; x < image.getWidth(); x++) {
					int alpha = image.getPixel(x, y) >>> 24;
					if (alpha < min || alpha > max) {
						image.setPixel(x, y, 0);
					} else if (alpha > 0) {
						any = true;
					}
				}
			}
		}
		if (optional && !any) {
			image.close();
			LOADED.put(key, Optional.empty());
			return null;
		}
		ResourceLocation id = ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "rtm/" + next++);
		DynamicTexture texture = new DynamicTexture(image);
		Minecraft.getInstance().getTextureManager().register(id, texture);
		// it is on the graphics card now: the copy in main memory is not needed again
		texture.setPixels(null);
		TEXTURES.add(id);
		LOADED.put(key, Optional.of(id));
		return id;
	}
}
