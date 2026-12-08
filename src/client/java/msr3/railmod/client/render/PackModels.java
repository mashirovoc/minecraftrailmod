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
	private record Batch(ResourceLocation texture, boolean translucent, List<ModelData.Face> faces) {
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
		}
		return true;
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
				batches.add(new Batch(texture(key.pack(), texture.file()), texture.translucent(), entry.getValue()));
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
