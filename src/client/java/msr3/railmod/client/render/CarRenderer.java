package msr3.railmod.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import msr3.railmod.client.audio.CarEffects;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.rtm.RtmVehicle;
import msr3.railmod.vehicle.CarEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;

/** The built-in box-shaped car, with open windows and sliding doors. */
public final class CarRenderer extends EntityRenderer<CarEntity, CarRenderer.State> {
	public static final class State extends EntityRenderState {
		float yaw;
		float pitch;
		float length;
		float leftOpen;
		int entity;
		float rightOpen;
		String model = "";
		boolean reversed;
		int end;
		boolean lead;
		int sign;
		boolean lights = true;
		boolean pantograph = true;
		double rolled;
	}

	private static final ResourceLocation TEXTURE =
			ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
	private static final int BODY = 0xFFD8DDE0;
	private static final int BAND = 0xFF1F7A4D;
	private static final int DOOR = 0xFFAEB6BC;
	private static final int FLOOR = 0xFF6B6258;
	private static final int ROOF = 0xFF8A9095;
	private static final int UNDER = 0xFF2B2B2B;

	public CarRenderer(EntityRendererProvider.Context context) {
		super(context);
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(CarEntity car, State state, float partialTick) {
		super.extractRenderState(car, state, partialTick);
		state.yaw = Mth.rotLerp(partialTick, car.yRotO, car.getYRot());
		state.pitch = Mth.lerp(partialTick, car.xRotO, car.getXRot());
		state.length = car.carLength();
		state.entity = car.getId();
		state.leftOpen = car.doorProgress(true, partialTick);
		state.rightOpen = car.doorProgress(false, partialTick);
		state.model = car.model();
		state.reversed = car.reversed();
		state.end = car.end();
		state.lead = car.lead();
		state.sign = car.sign();
		state.lights = car.lights();
		state.pantograph = car.pantographUp();
		state.rolled = car.rolled(partialTick);
	}

	@Override
	protected AABB getBoundingBoxForCulling(CarEntity car) {
		return super.getBoundingBoxForCulling(car).inflate(car.carLength() / 2);
	}

	@Override
	public void render(State state, PoseStack matrices, MultiBufferSource consumers, int light) {
		matrices.pushPose();
		matrices.mulPose(Axis.YP.rotationDegrees(-state.yaw));
		matrices.mulPose(Axis.XP.rotationDegrees(state.pitch));
		if (renderPack(state, matrices, consumers, light)) {
			matrices.popPose();
			super.render(state, matrices, consumers, light);
			return;
		}
		drawBox(state, matrices, consumers, light);
		matrices.popPose();
		super.render(state, matrices, consumers, light);
	}

	/** A still picture of a car for the formation builder: model coordinates, +z forward. */
	public static void preview(String model, PoseStack matrices, MultiBufferSource consumers) {
		State state = new State();
		state.model = model;
		var vehicle = RtmPacks.vehicles().get(model);
		state.length = (float) (vehicle == null ? 20 : vehicle.spec().carLength());
		if (!renderPack(state, matrices, consumers, 0xF000F0)) {
			drawBox(state, matrices, consumers, 0xF000F0);
		}
	}

	private static void drawBox(State state, PoseStack matrices, MultiBufferSource consumers, int light) {
		VertexConsumer buffer = consumers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
		float half = state.length / 2 - 0.25f;

		box(buffer, matrices, light, FLOOR, -1.45f, 0.95f, -half, 1.45f, 1.15f, half);
		box(buffer, matrices, light, ROOF, -1.45f, 3.5f, -half, 1.45f, 3.7f, half);
		for (float centre : new float[] {-state.length * 0.35f, state.length * 0.35f}) {
			box(buffer, matrices, light, UNDER, -0.55f, 0.45f, centre - 1.5f, 0.55f, 0.95f, centre + 1.5f);
			for (float axle : new float[] {centre - 1.0f, centre + 1.0f}) {
				wheels(buffer, matrices, light, axle, state.rolled);
			}
		}
		for (float end : new float[] {-half, half - 0.12f}) {
			box(buffer, matrices, light, BODY, -1.45f, 1.15f, end, 1.45f, 2.0f, end + 0.12f);
			box(buffer, matrices, light, BODY, -1.45f, 2.9f, end, 1.45f, 3.5f, end + 0.12f);
			box(buffer, matrices, light, BODY, -1.45f, 2.0f, end, -1.15f, 2.9f, end + 0.12f);
			box(buffer, matrices, light, BODY, 1.15f, 2.0f, end, 1.45f, 2.9f, end + 0.12f);
		}

		// +x is the left side when looking along +z
		for (int sign : new int[] {1, -1}) {
			float open = sign > 0 ? state.leftOpen : state.rightOpen;
			float outer = sign * 1.45f;
			float inner = sign * 1.35f;
			float x0 = Math.min(outer, inner);
			float x1 = Math.max(outer, inner);
			float doorHalf = 0.65f;
			float previous = -half;
			for (int door = 0; door < 4; door++) {
				float centre = -half + (2 * half) * (door + 0.5f) / 4;
				wall(buffer, matrices, light, x0, x1, previous, centre - doorHalf);
				previous = centre + doorHalf;
				box(buffer, matrices, light, BODY, x0, 3.2f, centre - doorHalf, x1, 3.5f, centre + doorHalf);
				float slide = open * (doorHalf - 0.05f);
				float dx = sign * -0.04f;
				for (int leaf : new int[] {-1, 1}) {
					float a = centre + leaf * slide;
					float b = centre + leaf * (doorHalf + slide);
					box(buffer, matrices, light, DOOR, x0 + dx, 1.15f, Math.min(a, b), x1 + dx, 3.2f, Math.max(a, b));
				}
			}
			wall(buffer, matrices, light, x0, x1, previous, half);
		}
		// end cars show white lamps when leading and red ones when trailing
		if (state.end != 0) {
			float face = state.end * (half + 0.01f);
			for (float x : new float[] {-0.95f, 0.75f}) {
				box(buffer, matrices, 0xF000F0, state.lead ? 0xFFFFF6D0 : 0xFFFF2020, x, 1.4f, face - 0.03f,
						x + 0.2f, 1.6f, face + 0.03f);
			}
			// the same lamps again as glowing, which shader packs light up
			VertexConsumer glow = consumers.getBuffer(RenderType.eyes(TEXTURE));
			for (float x : new float[] {-0.95f, 0.75f}) {
				box(glow, matrices, 0xF000F0, state.lead ? 0xFFFFF6D0 : 0xFFFF2020, x, 1.4f, face - 0.03f,
						x + 0.2f, 1.6f, face + 0.03f);
			}
			// ask for the body's buffer again: switching types ends the batch
			buffer = consumers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
		}
	}

	/** A pair of wheels: two crossed bars each, so that the turning shows. */
	private static void wheels(VertexConsumer buffer, PoseStack matrices, int light, float z, double rolled) {
		float radius = 0.43f;
		matrices.pushPose();
		matrices.translate(0, 0.25f + radius, z);
		matrices.mulPose(Axis.XP.rotation((float) (rolled / radius % (Math.PI * 2))));
		for (float x : new float[] {-0.8f, 0.68f}) {
			for (int spoke = 0; spoke < 4; spoke++) {
				matrices.pushPose();
				matrices.mulPose(Axis.XP.rotationDegrees(45 * spoke));
				box(buffer, matrices, light, spoke == 0 ? DOOR : ROOF, x, -radius * 0.92f, -radius * 0.38f,
						x + 0.12f, radius * 0.92f, radius * 0.38f);
				matrices.popPose();
			}
		}
		matrices.popPose();
	}

	/** How much of the car to draw by its distance; all of it for the one the player is in. */
	private static int detail(State state) {
		var client = net.minecraft.client.Minecraft.getInstance();
		if (client.player == null || client.level == null || client.level.getEntity(state.entity) == null
				|| client.player.getVehicle() != null && client.player.getVehicle().getId() == state.entity) {
			return 0;
		}
		double distance = client.gameRenderer.getMainCamera().getPosition()
				.distanceToSqr(client.level.getEntity(state.entity).position());
		// the inside is only left out far away: parts are baked now, and nothing is dropped from the outside
		return distance > 50 * 50 ? 1 : 0;
	}

	/** The pack vehicle, if the entity has one and this client has its pack. */
	private static boolean renderPack(State state, PoseStack matrices, MultiBufferSource consumers, int light) {
		RtmVehicle vehicle = RtmPacks.vehicles().get(state.model);
		if (vehicle == null) {
			return false;
		}
		matrices.pushPose();
		if (state.reversed) {
			matrices.mulPose(Axis.YP.rotationDegrees(180));
		}
		matrices.translate(0, CarEntity.MODEL_HEIGHT, 0);
		var draws = CarEffects.draws(state.entity);
		PackModels.interiorLit = state.lights;
		PackModels.pantographUp = state.pantograph;
		PackModels.end = state.end == 0 ? 0 : state.lead ? 1 : 2;
		boolean drawn = draws == null ? PackModels.render(vehicle.pack(), vehicle.body(), matrices, consumers, light)
				: PackModels.render(vehicle.pack(), vehicle.body(), draws, matrices, consumers, light, detail(state));
		if (drawn) {
			PackModels.renderSign(vehicle.pack(), vehicle.rollsign(), state.sign, matrices, consumers, light);
			for (RtmVehicle.Bogie bogie : vehicle.bogies()) {
				matrices.pushPose();
				matrices.translate(bogie.position().x(), bogie.position().y(), bogie.position().z());
				PackModels.renderBogie(vehicle.pack(), bogie.part(), state.reversed ? -state.rolled : state.rolled,
						matrices, consumers, light);
				matrices.popPose();
			}
		}
		matrices.popPose();
		return drawn;
	}

	/** A wall section between doors: lower panel, band, window gap with posts, upper panel. */
	private static void wall(VertexConsumer buffer, PoseStack matrices, int light, float x0, float x1, float z0, float z1) {
		box(buffer, matrices, light, BODY, x0, 1.15f, z0, x1, 1.75f, z1);
		box(buffer, matrices, light, BAND, x0, 1.75f, z0, x1, 2.05f, z1);
		box(buffer, matrices, light, BODY, x0, 3.05f, z0, x1, 3.5f, z1);
		box(buffer, matrices, light, BODY, x0, 2.05f, z0, x1, 3.05f, Math.min(z1, z0 + 0.2f));
		box(buffer, matrices, light, BODY, x0, 2.05f, Math.max(z0, z1 - 0.2f), x1, 3.05f, z1);
	}

	private static void box(VertexConsumer buffer, PoseStack matrices, int light, int color,
			float x0, float y0, float z0, float x1, float y1, float z1) {
		var pose = matrices.last();
		float[][][] faces = {
				{{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}},
				{{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}},
				{{x0, y0, z0}, {x0, y1, z0}, {x1, y1, z0}, {x1, y0, z0}},
				{{x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}},
				{{x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}},
				{{x1, y0, z0}, {x1, y1, z0}, {x1, y1, z1}, {x1, y0, z1}},
		};
		float[][] normals = {{0, 1, 0}, {0, -1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
		float[][] uvs = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
		for (int f = 0; f < faces.length; f++) {
			for (int v = 0; v < 4; v++) {
				float[] p = faces[f][v];
				buffer.addVertex(pose, p[0], p[1], p[2])
						.setColor(color)
						.setUv(uvs[v][0], uvs[v][1])
						.setOverlay(OverlayTexture.NO_OVERLAY)
						.setLight(light)
						.setNormal(pose, normals[f][0], normals[f][1], normals[f][2]);
			}
		}
	}
}
