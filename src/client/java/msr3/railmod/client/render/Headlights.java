package msr3.railmod.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import msr3.railmod.vehicle.CarEntity;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/**
 * The glow headlights throw on the track ahead when it is dark there. It is only drawn,
 * the world's light is not changed.
 */
public final class Headlights {
	private static final int PIECES = 10;
	private static final double REACH = 28;

	private Headlights() {
	}

	public static void render(WorldRenderContext context) {
		var level = context.world();
		var matrices = context.matrixStack();
		if (matrices == null || context.consumers() == null) {
			return;
		}
		Vec3 camera = context.camera().getPosition();
		for (var entity : level.entitiesForRendering()) {
			// the car with a cab that is leading
			if (!(entity instanceof CarEntity car) || car.end() == 0 || !car.lead()) {
				continue;
			}
			int way = car.end();
			double nose = way * car.carLength() / 2;
			Vec3 ahead = car.toWorld(0, 2, nose + way * 6);
			BlockPos pos = BlockPos.containing(ahead);
			// getSkyDarken(1) is the client's daylight factor, about 0.2 at night
			int light = Math.max(level.getBrightness(LightLayer.BLOCK, pos),
					Math.round(level.getBrightness(LightLayer.SKY, pos) * level.getSkyDarken(1)));
			if (light >= 9) {
				continue;
			}
			float strength = Math.min(1, (9 - light) / 6f);
			VertexConsumer buffer = context.consumers().getBuffer(RenderType.lightning());
			var pose = matrices.last();
			for (int i = 0; i < PIECES; i++) {
				double a = REACH * i / PIECES;
				double b = REACH * (i + 1) / PIECES;
				float near = 0.4f * strength * (1 - (float) i / PIECES);
				float far = 0.4f * strength * (1 - (float) (i + 1) / PIECES);
				double wa = 1.4 + a * 0.12;
				double wb = 1.4 + b * 0.12;
				// two halves, fading from the middle to nothing at the sides
				for (int side : new int[] {-1, 1}) {
					Vec3[] corners = {
							car.toWorld(0, 0.22, nose + way * a), car.toWorld(side * wa, 0.22, nose + way * a),
							car.toWorld(side * wb, 0.22, nose + way * b), car.toWorld(0, 0.22, nose + way * b)};
					float[] alpha = {near, 0, 0, far};
					// both windings, so that it shows whichever way the train faces
					for (int[] order : new int[][] {{0, 1, 2, 3}, {3, 2, 1, 0}}) {
						for (int k : order) {
							Vec3 p = corners[k].subtract(camera);
							buffer.addVertex(pose, (float) p.x, (float) p.y, (float) p.z)
									.setColor(1f, 0.95f, 0.78f, alpha[k]);
						}
					}
				}
			}
		}
	}
}
