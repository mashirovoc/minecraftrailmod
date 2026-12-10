package msr3.railmod.client.road;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import msr3.railmod.road.RoadCarEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/** A plain boxy car in one of a few colours, standing in until the car packs are read. */
final class RoadCarRenderer extends EntityRenderer<RoadCarEntity, RoadCarRenderer.State> {
	static final class State extends EntityRenderState {
		float yaw;
		float pitch;
		int paint;
		boolean bus;
		float length;
		String vehicle = "";
		float door;
		float front;
		boolean braking;
		int blink;
	}

	private static final int[] PAINTS = {0xFFE8E8E8, 0xFF202428, 0xFFC02020, 0xFF2050A0, 0xFF909498, 0xFFE0B020};

	RoadCarRenderer(EntityRendererProvider.Context context) {
		super(context);
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(RoadCarEntity car, State state, float partialTick) {
		super.extractRenderState(car, state, partialTick);
		state.yaw = Mth.rotLerp(partialTick, car.yRotO, car.getYRot());
		state.pitch = Mth.lerp(partialTick, car.xRotO, car.getXRot());
		state.paint = car.paint();
		state.bus = car.bus();
		state.length = car.length();
		state.vehicle = car.vehicle();
		state.door = car.doorProgress(partialTick);
		state.front = car.frontProgress(partialTick);
		state.braking = car.braking();
		state.blink = car.blink();
	}

	@Override
	public void render(State state, PoseStack matrices, MultiBufferSource consumers, int light) {
		matrices.pushPose();
		matrices.mulPose(Axis.YP.rotationDegrees(-state.yaw));
		matrices.mulPose(Axis.XP.rotationDegrees(state.pitch));
		if (msr3.railmod.client.render.RoadModels.render(state.vehicle, state.door, state.front, state.braking, matrices, consumers, light)) {
			if (state.bus && !msr3.railmod.client.render.RoadModels.scripted(state.vehicle)) {
				lamps(state, matrices, consumers);
			}
			indicators(state, matrices, consumers);
			matrices.popPose();
			super.render(state, matrices, consumers, light);
			return;
		}
		indicators(state, matrices, consumers);
		VertexConsumer buffer = consumers.getBuffer(RenderType.entityCutoutNoCull(RoadClient.WHITE));
		int paint = PAINTS[state.paint % PAINTS.length];
		if (state.bus) {
			float half = state.length / 2;
			box(buffer, matrices, light, paint, -1.2f, 0.45f, -half, 1.2f, 1.5f, half);
			box(buffer, matrices, light, 0xFF405868, -1.18f, 1.5f, -half + 0.05f, 1.18f, 2.5f, half - 0.05f);
			box(buffer, matrices, light, 0xFFE8E8E8, -1.2f, 2.5f, -half, 1.2f, 3.0f, half);
			for (float x : new float[] {-1.25f, 0.9f}) {
				for (float z : new float[] {-half + 1.6f, half - 2.4f}) {
					box(buffer, matrices, light, 0xFF101010, x, 0, z, x + 0.35f, 0.95f, z + 0.95f);
				}
			}
			for (float x : new float[] {-0.95f, 0.65f}) {
				box(buffer, matrices, 0xF000F0, 0xFFFFF4C8, x, 0.8f, half - 0.01f, x + 0.3f, 1.0f, half + 0.02f);
				box(buffer, matrices, 0xF000F0, 0xFFFF2020, x, 0.8f, -half - 0.02f, x + 0.3f, 1.0f, -half + 0.01f);
			}
			matrices.popPose();
			super.render(state, matrices, consumers, light);
			return;
		}
		box(buffer, matrices, light, paint, -0.9f, 0.35f, -2.1f, 0.9f, 0.95f, 2.1f);
		box(buffer, matrices, light, 0xFF405868, -0.82f, 0.95f, -1.2f, 0.82f, 1.45f, 0.8f);
		box(buffer, matrices, light, paint, -0.84f, 1.45f, -1.15f, 0.84f, 1.55f, 0.7f);
		for (float x : new float[] {-0.95f, 0.7f}) {
			for (float z : new float[] {-1.7f, 1.0f}) {
				box(buffer, matrices, light, 0xFF101010, x, 0, z, x + 0.25f, 0.65f, z + 0.65f);
			}
		}
		// lamps: white ahead (+z), red behind
		for (float x : new float[] {-0.75f, 0.45f}) {
			box(buffer, matrices, 0xF000F0, 0xFFFFF4C8, x, 0.65f, 2.09f, x + 0.3f, 0.82f, 2.12f);
			box(buffer, matrices, 0xF000F0, 0xFFFF2020, x, 0.65f, -2.12f, x + 0.3f, 0.82f, -2.09f);
		}
		matrices.popPose();
		super.render(state, matrices, consumers, light);
	}

	/** The blinking amber lamps at the corners of one side. */
	private static void indicators(State state, PoseStack matrices, MultiBufferSource consumers) {
		if (state.blink == 0 || (int) state.ageInTicks % 16 >= 8) {
			return;
		}
		var size = msr3.railmod.road.RoadPacks.size(state.vehicle);
		float half = state.length / 2;
		float wide = state.vehicle.isEmpty() ? state.bus ? 1.2f : 0.9f : (float) size.width() / 2;
		// the model's +x is its left
		float x = -state.blink * (wide - 0.22f);
		VertexConsumer glow = consumers.getBuffer(RenderType.eyes(RoadClient.WHITE));
		for (float z : new float[] {half + 0.03f, -half - 0.03f}) {
			box(glow, matrices, 0xF000F0, 0xFFFFA010, x - 0.11f, 0.72f, z - 0.03f, x + 0.11f, 0.88f, z + 0.03f);
		}
	}

	/** Head, tail and brake lamps where the bus's definition puts them. */
	private static void lamps(State state, PoseStack matrices, MultiBufferSource consumers) {
		var vehicle = msr3.railmod.road.RoadPacks.vehicles().get(state.vehicle);
		if (vehicle == null) {
			return;
		}
		var lamps = vehicle.lamps();
		if (lamps.isEmpty()) {
			float half = state.length / 2;
			lamps = java.util.List.of(new msr3.railmod.track.Vec(0.9, -0.5, half), new msr3.railmod.track.Vec(-0.9, -0.5, half),
					new msr3.railmod.track.Vec(0.9, -0.2, -half), new msr3.railmod.track.Vec(-0.9, -0.2, -half));
		}
		matrices.pushPose();
		matrices.translate(0, -msr3.railmod.road.RoadPacks.size(state.vehicle).floor(), 0);
		VertexConsumer glow = consumers.getBuffer(RenderType.eyes(RoadClient.WHITE));
		for (var lamp : lamps) {
			float x = (float) lamp.x();
			float y = (float) lamp.y();
			boolean rear = lamp.z() < 0;
			float z = (float) lamp.z() + (rear ? -0.14f : 0.14f);
			float wide = rear && state.braking ? 0.14f : 0.09f;
			float high = rear && state.braking ? 0.11f : 0.06f;
			int colour = !rear ? 0xFFFFF4D0 : state.braking ? 0xFFFF2818 : 0xFF801008;
			box(glow, matrices, 0xF000F0, colour, x - wide, y - high, z - 0.012f, x + wide, y + high, z + 0.012f);
		}
		matrices.popPose();
	}

	private static void box(VertexConsumer buffer, PoseStack matrices, int light, int colour,
			float x0, float y0, float z0, float x1, float y1, float z1) {
		float[][][] faces = {
				{{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}}, {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}},
				{{x0, y0, z0}, {x0, y1, z0}, {x1, y1, z0}, {x1, y0, z0}}, {{x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}},
				{{x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}}, {{x1, y0, z0}, {x1, y1, z0}, {x1, y1, z1}, {x1, y0, z1}}};
		float[][] normals = {{0, 1, 0}, {0, -1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
		var pose = matrices.last();
		for (int f = 0; f < 6; f++) {
			for (int i = 0; i < 4; i++) {
				float[] p = faces[f][i];
				buffer.addVertex(pose, p[0], p[1], p[2]).setColor(colour).setUv(i == 1 || i == 2 ? 1 : 0, i > 1 ? 1 : 0)
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
						.setNormal(pose, normals[f][0], normals[f][1], normals[f][2]);
			}
		}
	}
}
