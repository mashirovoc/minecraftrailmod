package msr3.railmod.client.lift;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import msr3.railmod.lift.LiftCar;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** The cab: a floor, a ceiling with its light, and a corner post at each corner. */
public final class LiftCarRenderer extends EntityRenderer<LiftCar, EntityRenderState> {
	private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");

	public LiftCarRenderer(EntityRendererProvider.Context context) {
		super(context);
	}

	@Override
	public EntityRenderState createRenderState() {
		return new EntityRenderState();
	}

	@Override
	public void render(EntityRenderState state, PoseStack matrices, MultiBufferSource consumers, int light) {
		VertexConsumer buffer = consumers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
		var pose = matrices.last();
		box(buffer, pose, light, 0xFF8A9096, -0.7f, -0.08f, -0.7f, 0.7f, 0, 0.7f);
		box(buffer, pose, light, 0xFFB8BEC4, -0.7f, 2.3f, -0.7f, 0.7f, 2.4f, 0.7f);
		box(buffer, pose, 0xF000F0, 0xFFFFF6D8, -0.3f, 2.29f, -0.3f, 0.3f, 2.3f, 0.3f);
		for (float x : new float[] {-0.7f, 0.62f}) {
			for (float z : new float[] {-0.7f, 0.62f}) {
				box(buffer, pose, light, 0xFF6A7076, x, 0, z, x + 0.08f, 2.3f, z + 0.08f);
			}
		}
		super.render(state, matrices, consumers, light);
	}

	private static void box(VertexConsumer buffer, PoseStack.Pose pose, int light, int colour,
			float x0, float y0, float z0, float x1, float y1, float z1) {
		float[][][] faces = {
				{{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}}, {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}},
				{{x0, y0, z0}, {x0, y1, z0}, {x1, y1, z0}, {x1, y0, z0}}, {{x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}},
				{{x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}}, {{x1, y0, z0}, {x1, y1, z0}, {x1, y1, z1}, {x1, y0, z1}}};
		float[][] normals = {{0, 1, 0}, {0, -1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
		for (int f = 0; f < 6; f++) {
			for (float[] p : faces[f]) {
				buffer.addVertex(pose, p[0], p[1], p[2]).setColor(colour).setUv(0.5f, 0.5f)
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
						.setNormal(pose, normals[f][0], normals[f][1], normals[f][2]);
			}
		}
	}
}
