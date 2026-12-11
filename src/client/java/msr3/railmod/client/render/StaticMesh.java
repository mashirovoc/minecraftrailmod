package msr3.railmod.client.render;

import com.mojang.blaze3d.buffers.BufferUsage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import msr3.railmod.track.Vec;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Scenery that does not move, such as track: kept on the graphics card a stretch at a time, so that a frame
 * sends a draw call per stretch instead of every vertex again. The shape is worked out only when a stretch is
 * put there and then forgotten, and stretches left far behind are freed: nothing grows with the length of a line
 * but the little that says where each stretch is. A stretch is made again when its light changes.
 */
final class StaticMesh {
	/** Ticks between looks at whether a stretch's light has changed. */
	private static final int LOOK = 40;
	/** Metres beyond the draw distance before a stretch is freed. */
	private static final double KEEP = 64;

	/** Where a stretch's shape goes while it is made. A null light means it shines by itself. */
	interface Sink {
		/** Four corners (a triangle repeats its last) with a texture coordinate pair for each. */
		void add(ResourceLocation texture, Vec[] corners, float[] uv, Vec normal, int color, BlockPos light);
	}

	private record Quad(Vec[] corners, float[] uv, Vec normal, int color, BlockPos light) {
	}

	private static final class Part {
		final AABB bounds;
		final List<BlockPos> samples;
		final Consumer<Sink> shape;
		final Map<ResourceLocation, VertexBuffer> buffers = new LinkedHashMap<>();
		boolean built;
		int light;
		long looked;

		Part(AABB bounds, List<BlockPos> samples, Consumer<Sink> shape) {
			this.bounds = bounds;
			this.samples = samples;
			this.shape = shape;
		}

		void free() {
			buffers.values().forEach(VertexBuffer::close);
			buffers.clear();
			built = false;
		}
	}

	private final List<Part> parts = new ArrayList<>();

	/** samples are places whose light tells whether the stretch needs making again. */
	void add(AABB bounds, List<BlockPos> samples, Consumer<Sink> shape) {
		parts.add(new Part(bounds, samples, shape));
	}

	void draw(WorldRenderContext context, PoseStack matrices, Vec3 camera, double range) {
		long now = context.world().getGameTime();
		for (Part part : parts) {
			double distance = part.bounds.distanceToSqr(camera);
			if (distance > range * range) {
				if (part.built && distance > (range + KEEP) * (range + KEEP)) {
					part.free();
				}
				continue;
			}
			if (!context.frustum().isVisible(part.bounds)) {
				continue;
			}
			if (!part.built || now - part.looked >= LOOK) {
				int light = light(context, part);
				// stretches take turns, so they are not all looked at in one frame
				part.looked = now - Math.floorMod((int) (part.bounds.minX + part.bounds.minZ), 10);
				if (!part.built || light != part.light) {
					part.light = light;
					build(context, part);
				}
			}
			var stack = RenderSystem.getModelViewStack();
			part.buffers.forEach((texture, buffer) -> {
				stack.pushMatrix();
				stack.mul(matrices.last().pose());
				stack.translate((float) part.bounds.minX, (float) part.bounds.minY, (float) part.bounds.minZ);
				buffer.bind();
				buffer.drawWithRenderType(RenderType.entityCutoutNoCull(texture));
				VertexBuffer.unbind();
				stack.popMatrix();
			});
		}
	}

	private static int light(WorldRenderContext context, Part part) {
		int hash = 1;
		for (BlockPos pos : part.samples) {
			hash = hash * 31 + LevelRenderer.getLightColor(context.world(), pos);
		}
		return hash;
	}

	private static void build(WorldRenderContext context, Part part) {
		part.free();
		Map<ResourceLocation, List<Quad>> quads = new LinkedHashMap<>();
		part.shape.accept((texture, corners, uv, normal, color, light) -> quads
				.computeIfAbsent(texture, k -> new ArrayList<>()).add(new Quad(corners, uv, normal, color, light)));
		var pose = new PoseStack().last();
		// the corners are kept relative to the stretch, where single precision is enough
		double ox = part.bounds.minX;
		double oy = part.bounds.minY;
		double oz = part.bounds.minZ;
		quads.forEach((texture, list) -> {
			BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
			for (Quad quad : list) {
				int light = quad.light() == null ? 0xF000F0 : LevelRenderer.getLightColor(context.world(), quad.light());
				for (int i = 0; i < 4; i++) {
					int corner = Math.min(i, quad.corners().length - 1);
					Vec p = quad.corners()[corner];
					builder.addVertex(pose, (float) (p.x() - ox), (float) (p.y() - oy), (float) (p.z() - oz))
							.setColor(quad.color()).setUv(quad.uv()[corner * 2], quad.uv()[corner * 2 + 1])
							.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, (float) quad.normal().x(),
									(float) quad.normal().y(), (float) quad.normal().z());
				}
			}
			VertexBuffer buffer = new VertexBuffer(BufferUsage.STATIC_WRITE);
			buffer.bind();
			buffer.upload(builder.buildOrThrow());
			VertexBuffer.unbind();
			part.buffers.put(texture, buffer);
		});
		part.built = true;
	}

	void close() {
		parts.forEach(Part::free);
		parts.clear();
	}
}
