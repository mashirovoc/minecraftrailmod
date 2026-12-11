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

/**
 * Scenery that does not move, such as track: kept on the graphics card in squares of ground, so that a frame
 * sends a draw call per square instead of every vertex again. A square is made again when its light changes.
 */
final class StaticMesh {
	private static final int CELL = 32;
	/** Ticks between looks at whether a square's light has changed. */
	private static final int LOOK = 40;

	private record Quad(Vec[] corners, float[] uv, Vec normal, int color, BlockPos light) {
	}

	private static final class Cell {
		final int x;
		final int z;
		final Map<ResourceLocation, List<Quad>> quads = new LinkedHashMap<>();
		final Map<ResourceLocation, VertexBuffer> buffers = new LinkedHashMap<>();
		AABB bounds;
		boolean built;
		int light;
		long looked;

		Cell(int x, int z) {
			this.x = x;
			this.z = z;
		}
	}

	private final Map<Long, Cell> cells = new LinkedHashMap<>();

	/** Four corners (a triangle repeats its last) with a texture coordinate pair for each. */
	void add(ResourceLocation texture, Vec[] corners, float[] uv, Vec normal, int color, BlockPos light) {
		int x = Math.floorDiv((int) Math.floor(corners[0].x()), CELL);
		int z = Math.floorDiv((int) Math.floor(corners[0].z()), CELL);
		Cell cell = cells.computeIfAbsent(((long) x << 32) | (z & 0xFFFFFFFFL), k -> new Cell(x, z));
		cell.quads.computeIfAbsent(texture, k -> new ArrayList<>()).add(new Quad(corners, uv, normal, color, light));
		for (Vec c : corners) {
			AABB point = new AABB(c.x(), c.y(), c.z(), c.x(), c.y(), c.z());
			cell.bounds = cell.bounds == null ? point : cell.bounds.minmax(point);
		}
	}

	void draw(WorldRenderContext context, PoseStack matrices, Vec3 camera, double range) {
		long now = context.world().getGameTime();
		for (Cell cell : cells.values()) {
			if (cell.bounds.distanceToSqr(camera) > range * range || !context.frustum().isVisible(cell.bounds)) {
				continue;
			}
			if (!cell.built || now - cell.looked >= LOOK) {
				int light = light(context, cell);
				// squares take turns, so they are not all looked at in one frame
				cell.looked = now - Math.floorMod(cell.x * 7 + cell.z, 10);
				if (!cell.built || light != cell.light) {
					cell.light = light;
					build(context, cell);
				}
			}
			var stack = RenderSystem.getModelViewStack();
			cell.buffers.forEach((texture, buffer) -> {
				stack.pushMatrix();
				stack.mul(matrices.last().pose());
				stack.translate(cell.x * (float) CELL, 0, cell.z * (float) CELL);
				buffer.bind();
				buffer.drawWithRenderType(RenderType.entityCutoutNoCull(texture));
				VertexBuffer.unbind();
				stack.popMatrix();
			});
		}
	}

	private static int light(WorldRenderContext context, Cell cell) {
		int hash = 1;
		for (List<Quad> list : cell.quads.values()) {
			for (int i = 0; i < list.size(); i += 16) {
				if (list.get(i).light() != null) {
					hash = hash * 31 + LevelRenderer.getLightColor(context.world(), list.get(i).light());
				}
			}
		}
		return hash;
	}

	private static void build(WorldRenderContext context, Cell cell) {
		cell.buffers.values().forEach(VertexBuffer::close);
		cell.buffers.clear();
		var pose = new PoseStack().last();
		// the corners are kept relative to the square, where single precision is enough
		double ox = cell.x * (double) CELL;
		double oz = cell.z * (double) CELL;
		cell.quads.forEach((texture, list) -> {
			BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
			for (Quad quad : list) {
				int light = quad.light() == null ? 0xF000F0 : LevelRenderer.getLightColor(context.world(), quad.light());
				for (int i = 0; i < 4; i++) {
					int corner = Math.min(i, quad.corners().length - 1);
					Vec p = quad.corners()[corner];
					builder.addVertex(pose, (float) (p.x() - ox), (float) p.y(), (float) (p.z() - oz)).setColor(quad.color())
							.setUv(quad.uv()[corner * 2], quad.uv()[corner * 2 + 1]).setOverlay(OverlayTexture.NO_OVERLAY)
							.setLight(light).setNormal(pose, (float) quad.normal().x(), (float) quad.normal().y(),
									(float) quad.normal().z());
				}
			}
			VertexBuffer buffer = new VertexBuffer(BufferUsage.STATIC_WRITE);
			buffer.bind();
			buffer.upload(builder.buildOrThrow());
			VertexBuffer.unbind();
			cell.buffers.put(texture, buffer);
		});
		cell.built = true;
	}

	void close() {
		cells.values().forEach(c -> c.buffers.values().forEach(VertexBuffer::close));
		cells.clear();
	}
}
