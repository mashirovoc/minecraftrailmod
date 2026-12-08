package msr3.railmod.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import msr3.railmod.RailMod;
import msr3.railmod.rtm.ModelData;
import msr3.railmod.rtm.MqoParser;
import msr3.railmod.rtm.ObjParser;
import msr3.railmod.rtm.PackFiles;
import msr3.railmod.rtm.RtmVehicle;
import msr3.railmod.rtm.ScriptHost;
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
	private record Batch(ResourceLocation texture, boolean translucent, List<ModelData.Face> faces,
			Map<String, List<ModelData.Face>> objects) {
	}

	private record Key(Path pack, RtmVehicle.Part part) {
	}

	private static final Map<Key, Optional<List<Batch>>> MODELS = new HashMap<>();
	private static final List<ResourceLocation> TEXTURES = new ArrayList<>();
	private static int next;

	private PackModels() {
	}

	public static void clear() {
		TEXTURES.forEach(Minecraft.getInstance().getTextureManager()::release);
		TEXTURES.clear();
		MODELS.clear();
	}

	/** Draws the part at the current pose; false if it cannot be loaded. */
	static boolean render(Path pack, RtmVehicle.Part part, PoseStack matrices, MultiBufferSource consumers, int light) {
		var batches = MODELS.computeIfAbsent(new Key(pack, part), PackModels::load);
		if (batches.isEmpty()) {
			return false;
		}
		var pose = matrices.last();
		for (Batch batch : batches.get()) {
			VertexConsumer buffer = consumers.getBuffer(batch.translucent()
					? RenderType.entityTranslucent(batch.texture()) : RenderType.entityCutoutNoCull(batch.texture()));
			for (ModelData.Face face : batch.faces()) {
				vertices(buffer, pose, face, light);
			}
		}
		return true;
	}

	/** Draws only what a render script asked for, each with its transform (door movement). */
	static boolean render(Path pack, RtmVehicle.Part part, List<ScriptHost.Draw> draws, PoseStack matrices,
			MultiBufferSource consumers, int light) {
		var batches = MODELS.computeIfAbsent(new Key(pack, part), PackModels::load);
		if (batches.isEmpty()) {
			return false;
		}
		for (Batch batch : batches.get()) {
			// pass 0 is the solid pass, pass 1 the see-through one
			for (int pass = 0; pass <= (batch.translucent() ? 1 : 0); pass++) {
				VertexConsumer buffer = consumers.getBuffer(pass == 0 ? RenderType.entityCutoutNoCull(batch.texture())
						: RenderType.entityTranslucent(batch.texture()));
				for (ScriptHost.Draw draw : draws) {
					if (draw.pass() != pass) {
						continue;
					}
					float[] m = draw.matrix();
					matrices.pushPose();
					matrices.mulPose(new Matrix4f(m[0], m[4], m[8], 0, m[1], m[5], m[9], 0, m[2], m[6], m[10], 0,
							m[3], m[7], m[11], 1));
					for (String object : draw.objects()) {
						for (ModelData.Face face : batch.objects().getOrDefault(object, List.of())) {
							vertices(buffer, matrices.last(), face, draw.fullBright() ? 0xF000F0 : light);
						}
					}
					matrices.popPose();
				}
			}
		}
		return true;
	}

	private static void vertices(VertexConsumer buffer, PoseStack.Pose pose, ModelData.Face face, int light) {
		Vec n = face.normal();
		// the render type draws quads: a triangle repeats its last corner
		for (int i = 0; i < 4; i++) {
			int corner = Math.min(i, face.corners().length - 1);
			Vec p = face.corners()[corner];
			buffer.addVertex(pose, (float) p.x(), (float) p.y(), (float) p.z())
					.setColor(0xFFFFFFFF)
					.setUv(face.uv()[corner * 2], face.uv()[corner * 2 + 1])
					.setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(light)
					.setNormal(pose, (float) n.x(), (float) n.y(), (float) n.z());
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
				RtmVehicle.Texture texture = part.textures().get(entry.getKey());
				if (texture == null) {
					RailMod.LOGGER.warn("{}: no texture for material {}", part.modelFile(), entry.getKey());
					continue;
				}
				Map<String, List<ModelData.Face>> objects = new HashMap<>();
				entry.getValue().forEach(f -> objects.computeIfAbsent(f.object(), o -> new ArrayList<>()).add(f));
				batches.add(new Batch(texture(key.pack(), texture.file()), texture.translucent(), entry.getValue(),
						objects));
			}
			return Optional.of(batches);
		} catch (IOException | RuntimeException e) {
			RailMod.LOGGER.warn("Cannot load model {}: {}", part.modelFile(), e.toString());
			return Optional.empty();
		}
	}

	private static ResourceLocation texture(Path pack, String file) throws IOException {
		NativeImage image = NativeImage.read(PackFiles.read(pack, file));
		ResourceLocation id = ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "rtm/" + next++);
		Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
		TEXTURES.add(id);
		return id;
	}
}
