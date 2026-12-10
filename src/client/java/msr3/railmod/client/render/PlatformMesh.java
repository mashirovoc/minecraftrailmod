package msr3.railmod.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import msr3.railmod.client.ClientTrack;
import msr3.railmod.track.PlatformStrip;
import msr3.railmod.track.Vec;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Draws the platforms laid along the track: the paving, the face by the track and the back, and the lines on top. */
final class PlatformMesh {
	private static final ResourceLocation STONE = ResourceLocation.withDefaultNamespace("textures/block/smooth_stone.png");
	private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");

	private PlatformMesh() {
	}

	static void render(WorldRenderContext context, PoseStack matrices, MultiBufferSource consumers, Vec3 camera, double range) {
		for (PlatformStrip strip : ClientTrack.PLATFORMS) {
			Vec first = strip.inner().get(0);
			Vec last = strip.inner().get(strip.inner().size() - 1);
			double reach = range + first.distance(last);
			if (camera.distanceToSqr(first.x(), first.y(), first.z()) > reach * reach) {
				continue;
			}
			draw(context, matrices, consumers.getBuffer(RenderType.entityCutoutNoCull(STONE)), strip, false);
			draw(context, matrices, consumers.getBuffer(RenderType.entityCutoutNoCull(WHITE)), strip, true);
		}
	}

	private static void draw(WorldRenderContext context, PoseStack matrices, VertexConsumer buffer, PlatformStrip strip,
			boolean lines) {
		double h = strip.height();
		float along = 0;
		int count = strip.inner().size();
		for (int i = 0; i + 1 < count; i++) {
			Vec a = strip.inner().get(i), b = strip.inner().get(i + 1), c = strip.outer().get(i), d = strip.outer().get(i + 1);
			Vec up = new Vec(0, h, 0);
			int light = LevelRenderer.getLightColor(context.world(), BlockPos.containing((a.x() + d.x()) / 2,
					a.y() + h + 0.3, (a.z() + d.z()) / 2));
			float next = along + (float) a.distance(b);
			double width = a.distance(c);
			if (lines) {
				// the white edge, and the yellow tactile paving a pace back from it
				band(buffer, matrices, a.add(up), b.add(up), c.add(up), d.add(up), 0.02 / width, 0.14 / width, 0xFFF0F0F0, light);
				if (width > 1.4) {
					band(buffer, matrices, a.add(up), b.add(up), c.add(up), d.add(up), 0.8 / width, 1.1 / width, 0xFFE8C020, light);
				}
			} else {
				float w = (float) width;
				quad(buffer, matrices, a.add(up), b.add(up), d.add(up), c.add(up), along, next, 0, w, 0, 1, 0, 0xFFFFFFFF, light);
				Vec out = c.sub(a).scale(1 / width);
				quad(buffer, matrices, a, b, b.add(up), a.add(up), along, next, (float) h, 0, -out.x(), 0, -out.z(), 0xFF909090, light);
				quad(buffer, matrices, c, d, d.add(up), c.add(up), along, next, (float) h, 0, out.x(), 0, out.z(), 0xFFB0B0B0, light);
				if (i == 0) {
					quad(buffer, matrices, a, c, c.add(up), a.add(up), 0, w, (float) h, 0, 0, 0, 1, 0xFFA0A0A0, light);
				}
				if (i + 2 == count) {
					quad(buffer, matrices, b, d, d.add(up), b.add(up), 0, w, (float) h, 0, 0, 0, 1, 0xFFA0A0A0, light);
				}
			}
			along = next;
		}
	}

	/** A strip of paint on the top, from fraction 'from' to 'to' of the way from the track edge to the back. */
	private static void band(VertexConsumer buffer, PoseStack matrices, Vec a, Vec b, Vec c, Vec d, double from, double to,
			int color, int light) {
		Vec lift = new Vec(0, 0.004, 0);
		quad(buffer, matrices, a.add(c.sub(a).scale(from)).add(lift), b.add(d.sub(b).scale(from)).add(lift),
				b.add(d.sub(b).scale(to)).add(lift), a.add(c.sub(a).scale(to)).add(lift), 0, 1, 0, 1, 0, 1, 0, color, light);
	}

	private static void quad(VertexConsumer buffer, PoseStack matrices, Vec p0, Vec p1, Vec p2, Vec p3, float u0, float u1,
			float v0, float v1, double nx, double ny, double nz, int color, int light) {
		Vec[] points = {p0, p1, p2, p3};
		float[][] uv = {{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}};
		var pose = matrices.last();
		for (int i = 0; i < 4; i++) {
			buffer.addVertex(pose, (float) points[i].x(), (float) points[i].y(), (float) points[i].z())
					.setColor(color).setUv(uv[i][0], uv[i][1]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
					.setNormal(pose, (float) nx, (float) ny, (float) nz);
		}
	}
}
