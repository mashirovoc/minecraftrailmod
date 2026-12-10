package msr3.railmod.client.road;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import msr3.railmod.road.RoadData;
import msr3.railmod.road.RoadItem;
import msr3.railmod.road.RoadMarker;
import msr3.railmod.road.RoadSyncPayload;
import msr3.railmod.road.Roads;
import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** The client's copy of the roads; their lines and markers are drawn while a road tool is held. */
public final class RoadClient {
	static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
	private static final TrackNetwork LINES = new TrackNetwork();
	private static final Map<UUID, RoadMarker> MARKERS = new LinkedHashMap<>();

	private RoadClient() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(RoadSyncPayload.TYPE, (payload, context) -> {
			clear();
			RoadData.read(payload.data(), LINES, MARKERS);
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
		EntityRendererRegistry.register(Roads.CAR, RoadCarRenderer::new);
		WorldRenderEvents.BEFORE_ENTITIES.register(RoadClient::render);
	}

	private static void clear() {
		LINES.clear();
		MARKERS.clear();
	}

	private static void render(WorldRenderContext context) {
		Minecraft client = Minecraft.getInstance();
		MultiBufferSource consumers = context.consumers();
		if (consumers == null || client.player == null || !(client.player.getMainHandItem().getItem() instanceof RoadItem)) {
			return;
		}
		PoseStack matrices = context.matrixStack() != null ? context.matrixStack() : new PoseStack();
		var camera = context.camera().getPosition();
		matrices.pushPose();
		matrices.translate(-camera.x, -camera.y, -camera.z);
		VertexConsumer buffer = consumers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
		for (var segment : LINES.segments()) {
			TrackCurve curve = LINES.curve(segment.id());
			Vec start = curve.position(0);
			if (camera.distanceToSqr(start.x(), start.y(), start.z()) > 200 * 200) {
				continue;
			}
			for (double s = 0; s < curve.length(); s += 1) {
				stripe(buffer, matrices, curve.position(s), curve.position(Math.min(curve.length(), s + 1)), 0.08, 0xFF40C0FF);
			}
			// arrow heads show which way traffic runs
			for (double s = Math.min(2, curve.length() / 2); s < curve.length(); s += 4) {
				Vec tip = curve.position(s);
				Vec ahead = curve.tangent(s);
				Vec back = ahead.scale(-0.8);
				Vec side = new Vec(-ahead.z(), 0, ahead.x()).scale(0.5);
				stripe(buffer, matrices, tip, tip.add(back).add(side), 0.1, 0xFFFFFFFF);
				stripe(buffer, matrices, tip, tip.add(back).sub(side), 0.1, 0xFFFFFFFF);
			}
		}
		for (RoadMarker marker : MARKERS.values()) {
			int colour = marker.kind() == RoadMarker.Kind.SPAWN ? 0xFF30E060 : 0xFFF04040;
			Vec base = marker.position();
			stripe(buffer, matrices, base.add(new Vec(-0.5, 1.5, 0)), base.add(new Vec(0.5, 1.5, 0)), 0.3, colour);
			stripe(buffer, matrices, base.add(new Vec(0, 1.5, -0.5)), base.add(new Vec(0, 1.5, 0.5)), 0.3, colour);
		}
		matrices.popPose();
	}

	/** A flat bar from one point to another, just above them. */
	private static void stripe(VertexConsumer buffer, PoseStack matrices, Vec a, Vec b, double half, int colour) {
		Vec along = b.sub(a);
		double length = Math.hypot(along.x(), along.z());
		if (length < 1e-6) {
			return;
		}
		Vec side = new Vec(-along.z() / length * half, 0, along.x() / length * half);
		Vec lift = new Vec(0, 0.05, 0);
		Vec[] corners = {a.add(side).add(lift), b.add(side).add(lift), b.sub(side).add(lift), a.sub(side).add(lift)};
		var pose = matrices.last();
		for (int i = 0; i < 4; i++) {
			buffer.addVertex(pose, (float) corners[i].x(), (float) corners[i].y(), (float) corners[i].z()).setColor(colour)
					.setUv(i == 1 || i == 2 ? 1 : 0, i > 1 ? 1 : 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0)
					.setNormal(pose, 0, 1, 0);
		}
	}
}
