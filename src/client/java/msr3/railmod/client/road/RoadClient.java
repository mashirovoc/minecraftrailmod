package msr3.railmod.client.road;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import msr3.railmod.road.BusDeparture;
import msr3.railmod.road.BusRoute;
import msr3.railmod.road.BusUnit;
import msr3.railmod.road.RoadData;
import msr3.railmod.road.RoadItem;
import msr3.railmod.road.RoadMarker;
import msr3.railmod.road.RoadStatePayload;
import msr3.railmod.road.RoadSyncPayload;
import msr3.railmod.road.Roads;
import msr3.railmod.road.Signals;
import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.Vec;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The client's copy of the roads. Signals, crosswalks, barriers and signs are always drawn; the lines and the
 * unseen markers only while a road tool is held.
 */
public final class RoadClient {
	static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
	private static final TrackNetwork LINES = new TrackNetwork();
	private static final Map<UUID, RoadMarker> MARKERS = new LinkedHashMap<>();
	private static final Map<UUID, BusRoute> ROUTES = new LinkedHashMap<>();
	private static final Map<UUID, BusUnit> BUSES = new LinkedHashMap<>();
	private static final Map<UUID, BusDeparture> DEPARTURES = new LinkedHashMap<>();

	static Map<UUID, BusUnit> buses() {
		return BUSES;
	}

	static Map<UUID, BusDeparture> departures() {
		return DEPARTURES;
	}

	static Map<UUID, BusRoute> routes() {
		return ROUTES;
	}

	static Map<UUID, RoadMarker> markers() {
		return MARKERS;
	}

	/** Each marker with the way traffic passes it. */
	private record Placed(RoadMarker marker, Vec at, Vec ahead) {
	}

	private static final List<Placed> PLACED = new ArrayList<>();
	private static final Set<UUID> CLOSED = new HashSet<>();
	/** How far each barrier has come down, 0 to 1. */
	private static final Map<UUID, Float> ARMS = new java.util.HashMap<>();
	private static long armTime;
	private static final Map<UUID, Long> CLOSED_SINCE = new java.util.HashMap<>();

	private RoadClient() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(RoadSyncPayload.TYPE, (payload, context) -> {
			LINES.clear();
			MARKERS.clear();
			ROUTES.clear();
			PLACED.clear();
			RoadData.read(payload.data(), LINES, MARKERS, ROUTES);
			BUSES.clear();
			DEPARTURES.clear();
			RoadData.readBuses(payload.data(), BUSES, DEPARTURES);
			if (Minecraft.getInstance().screen instanceof BusScreen screen) {
				screen.refresh();
			}
			for (RoadMarker marker : MARKERS.values()) {
				var hit = LINES.nearestSegment(marker.position(), 2);
				if (hit != null) {
					Vec ahead = LINES.curve(hit.segment()).tangent(hit.s());
					double length = Math.max(1e-6, Math.hypot(ahead.x(), ahead.z()));
					PLACED.add(new Placed(marker, marker.position(), new Vec(ahead.x() / length, 0, ahead.z() / length)));
				}
			}
		});
		ClientPlayNetworking.registerGlobalReceiver(RoadStatePayload.TYPE, (payload, context) -> {
			CLOSED.clear();
			CLOSED.addAll(payload.closed());
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			LINES.clear();
			MARKERS.clear();
			PLACED.clear();
			CLOSED.clear();
			ARMS.clear();
		});
		ClientPlayNetworking.registerGlobalReceiver(msr3.railmod.road.BusScreenPayload.TYPE,
				(payload, context) -> context.client().setScreen(new BusScreen()));
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.level == null || client.player == null || client.level.getGameTime() % 12 != 0) {
				return;
			}
			for (Placed placed : PLACED) {
				if (placed.marker().kind() == RoadMarker.Kind.CROSSING && CLOSED.contains(placed.marker().id())) {
					Vec at = placed.at();
					msr3.railmod.client.audio.CrossingBell.ring(new net.minecraft.world.phys.Vec3(at.x(), at.y() + 3, at.z()));
				}
			}
		});
		EntityRendererRegistry.register(Roads.CAR, RoadCarRenderer::new);
		WorldRenderEvents.BEFORE_ENTITIES.register(RoadClient::render);
	}

	private static void render(WorldRenderContext context) {
		Minecraft client = Minecraft.getInstance();
		MultiBufferSource consumers = context.consumers();
		if (consumers == null || client.player == null || client.level == null || LINES.segments().isEmpty()) {
			return;
		}
		PoseStack matrices = context.matrixStack() != null ? context.matrixStack() : new PoseStack();
		var camera = context.camera().getPosition();
		boolean editing = client.player.getMainHandItem().getItem() instanceof RoadItem;
		long ticks = client.level.getGameTime();
		float seconds = Math.min(5, (ticks - armTime) / 20f);
		armTime = ticks;
		matrices.pushPose();
		matrices.translate(-camera.x, -camera.y, -camera.z);
		for (Placed placed : PLACED) {
			Vec at = placed.at();
			if (camera.distanceToSqr(at.x(), at.y(), at.z()) > 160 * 160) {
				continue;
			}
			int light = LevelRenderer.getLightColor(context.world(), BlockPos.containing(at.x(), at.y() + 1.5, at.z()));
			furniture(consumers, matrices, placed, light, ticks, seconds);
			if (editing) {
				mark(consumers.getBuffer(RenderType.entityCutoutNoCull(WHITE)), matrices, placed);
			}
			if (placed.marker().kind() == RoadMarker.Kind.BUS_STOP || placed.marker().kind() == RoadMarker.Kind.BUS_DEPOT) {
				name(client, consumers, matrices, placed);
			}
		}
		if (editing) {
			lines(consumers.getBuffer(RenderType.entityCutoutNoCull(WHITE)), matrices, camera);
		}
		matrices.popPose();
	}

	private static void lines(VertexConsumer buffer, PoseStack matrices, net.minecraft.world.phys.Vec3 camera) {
		for (var segment : LINES.segments()) {
			TrackCurve curve = LINES.curve(segment.id());
			Vec start = curve.position(0);
			if (camera.distanceToSqr(start.x(), start.y(), start.z()) > 200 * 200) {
				continue;
			}
			for (double s = 0; s < curve.length(); s += 1) {
				stripe(buffer, matrices, curve.position(s), curve.position(Math.min(curve.length(), s + 1)), 0.08, 0.05, 0xFF40C0FF, 0xF000F0);
			}
			// arrow heads show which way traffic runs
			for (double s = Math.min(2, curve.length() / 2); s < curve.length(); s += 4) {
				Vec tip = curve.position(s);
				Vec ahead = curve.tangent(s);
				Vec back = ahead.scale(-0.8);
				Vec side = new Vec(-ahead.z(), 0, ahead.x()).scale(0.5);
				stripe(buffer, matrices, tip, tip.add(back).add(side), 0.1, 0.06, 0xFFFFFFFF, 0xF000F0);
				stripe(buffer, matrices, tip, tip.add(back).sub(side), 0.1, 0.06, 0xFFFFFFFF, 0xF000F0);
			}
		}
	}

	/** A coloured cross floating over each marker while editing. */
	private static void mark(VertexConsumer buffer, PoseStack matrices, Placed placed) {
		int colour = switch (placed.marker().kind()) {
			case SPAWN -> 0xFF30E060;
			case DESPAWN -> 0xFFF04040;
			case SPEED -> 0xFFF0F0F0;
			case STOP -> 0xFFC00000;
			case PRIORITY -> 0xFFFFC000;
			case SIGNAL -> 0xFF20C0A0;
			case CROSSWALK -> 0xFF8080FF;
			case CROSSING -> 0xFFFF8000;
			case BUS_STOP -> 0xFF2060FF;
			case BUS_DEPOT -> 0xFF107040;
			case CROSSING_STOP -> 0xFFFFE0C0;
		};
		Vec base = placed.at();
		stripe(buffer, matrices, base.add(new Vec(-0.4, 4.2, 0)), base.add(new Vec(0.4, 4.2, 0)), 0.2, 0, colour, 0xF000F0);
		stripe(buffer, matrices, base.add(new Vec(0, 4.2, -0.4)), base.add(new Vec(0, 4.2, 0.4)), 0.2, 0, colour, 0xF000F0);
	}

	/** What is really there: paint, poles, lamps and barriers. Traffic keeps left, so signs stand on the left. */
	private static void furniture(MultiBufferSource consumers, PoseStack matrices, Placed placed, int light, long ticks,
			float seconds) {
		VertexConsumer buffer = consumers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
		Vec at = placed.at();
		Vec ahead = placed.ahead();
		Vec left = new Vec(ahead.z(), 0, -ahead.x());
		Vec foot = at.add(left.scale(2.2));
		switch (placed.marker().kind()) {
			case SIGNAL -> {
				Signals.Colour colour = Signals.colour(placed.marker().value(), ticks);
				if (msr3.railmod.road.RoadPacks.signal() != null) {
					box(buffer, matrices, foot, left, ahead, 0, 0, 0, 0.09, 4.9, 0.09, 0xFFB8BCC0, light);
					box(buffer, matrices, foot, left, ahead, -0.8, 4.72, 0, 0.8, 0.09, 0.05, 0xFFB8BCC0, light);
					// the head's lamps face the cars that come
					model(matrices, foot.add(left.scale(-1.3)).add(new Vec(0, 4.15, 0)).add(ahead.scale(-0.12)), ahead.scale(-1),
							() -> msr3.railmod.client.render.RoadModels.signal(colour.ordinal(), matrices, consumers, light));
					break;
				}
				box(buffer, matrices, foot, left, ahead, 0, 0, 0, 0.08, 3.6, 0.08, 0xFF707478, light);
				// the head hangs over the road, lamps facing the cars that come: green, yellow, red from the left
				box(buffer, matrices, foot, left, ahead, -0.65, 3.2, 0, 0.62, 0.45, 0.12, 0xFF303438, light);
				int[] on = {0xFF20FFB0, 0xFFFFC020, 0xFFFF3020};
				for (int i = 0; i < 3; i++) {
					boolean lit = colour.ordinal() == i;
					box(buffer, matrices, foot, left, ahead, -0.25 - i * 0.4, 3.28, -0.13, 0.14, 0.28, 0.02,
							lit ? on[i] : 0xFF181818, lit ? 0xF000F0 : light);
				}
			}
			case CROSSWALK -> {
				for (double across = -1.8; across <= 1.81; across += 0.9) {
					Vec middle = at.add(left.scale(across));
					stripe(buffer, matrices, middle.add(ahead.scale(-1.5)), middle.add(ahead.scale(1.5)), 0.22, 0.012, 0xFFF0F0F0, light);
				}
			}
			case STOP -> {
				stripe(buffer, matrices, at.add(left.scale(-1.7)), at.add(left.scale(1.7)), 0.15, 0.012, 0xFFF0F0F0, light);
				box(buffer, matrices, foot, left, ahead, 0, 0, 0, 0.05, 2.0, 0.05, 0xFF909498, light);
				// the red downward triangle, in steps
				for (int i = 0; i < 4; i++) {
					box(buffer, matrices, foot, left, ahead, 0, 2.0 + i * 0.14, 0, 0.1 + i * 0.12, 0.14, 0.04, 0xFFD01818, light);
				}
			}
			case SPEED, PRIORITY -> {
				boolean speed = placed.marker().kind() == RoadMarker.Kind.SPEED;
				box(buffer, matrices, foot, left, ahead, 0, 0, 0, 0.05, 2.0, 0.05, 0xFF909498, light);
				box(buffer, matrices, foot, left, ahead, 0, 2.0, 0, 0.34, 0.68, 0.03, speed ? 0xFFD01818 : 0xFF202020, light);
				box(buffer, matrices, foot, left, ahead, 0, 2.07, -0.035, 0.27, 0.54, 0.01, speed ? 0xFFF4F4F4 : 0xFFFFC000, light);
				if (speed) {
					var font = Minecraft.getInstance().font;
					text(font, consumers, matrices, foot.add(new Vec(0, 2.34, 0)).add(ahead.scale(-0.06)), ahead,
							Integer.toString(placed.marker().value()), 0.03f, 0xFF1040A0, light);
				}
			}
			case BUS_STOP -> {
				box(buffer, matrices, foot, left, ahead, 0, 0, 0, 0.05, 2.3, 0.05, 0xFFB0B4B8, light);
				box(buffer, matrices, foot, left, ahead, 0, 2.3, 0, 0.3, 0.5, 0.04, 0xFF1858C0, light);
				box(buffer, matrices, foot, left, ahead, 0, 0, 0, 0.22, 0.12, 0.22, 0xFF505458, light);
			}
			case BUS_DEPOT -> {
				box(buffer, matrices, foot, left, ahead, 0, 0, 0, 0.08, 2.4, 0.08, 0xFFB0B4B8, light);
				box(buffer, matrices, foot, left, ahead, 0, 2.4, 0, 0.6, 0.45, 0.05, 0xFF107040, light);
			}
			case CROSSING -> crossing(consumers, matrices, placed, left, light, ticks, seconds);
			case CROSSING_STOP -> stripe(buffer, matrices, at.add(left.scale(-1.9)), at.add(left.scale(1.9)), 0.2, 0.012, 0xFFF0F0F0, light);
			default -> {
			}
		}
	}

	/** Draws a pack model standing at a point with its +z turned to 'facing'. */
	private static void model(PoseStack matrices, Vec at, Vec facing, Runnable draw) {
		matrices.pushPose();
		matrices.translate(at.x(), at.y(), at.z());
		matrices.mulPose(com.mojang.math.Axis.YP.rotation((float) Math.atan2(facing.x(), facing.z())));
		draw.run();
		matrices.popPose();
	}

	/**
	 * A level crossing's alarms and barriers, well clear of the rails on both sides: lamps and bell first, the
	 * arms a few seconds later. Where the other lane has its own marker, each lane closes its own way in.
	 */
	private static void crossing(MultiBufferSource consumers, PoseStack matrices, Placed placed, Vec left, int light,
			long ticks, float seconds) {
		UUID id = placed.marker().id();
		boolean closed = CLOSED.contains(id);
		long since = closed ? CLOSED_SINCE.computeIfAbsent(id, k -> ticks) : 0;
		if (!closed) {
			CLOSED_SINCE.remove(id);
		}
		float down = ARMS.getOrDefault(id, 0f);
		down = Math.max(0, Math.min(1, down + (closed ? ticks - since > 60 ? seconds / 4 : 0 : -seconds / 4)));
		ARMS.put(id, down);
		Vec ahead = placed.ahead();
		// how far the outer tracks are from the middle
		double half = placed.marker().value() / 10.0;
		boolean paired = PLACED.stream().anyMatch(o -> o != placed && o.marker().kind() == RoadMarker.Kind.CROSSING
				&& o.at().distance(placed.at()) < 12 && o.ahead().x() * ahead.x() + o.ahead().z() * ahead.z() < -0.5);
		// the stop line, unless one was placed
		boolean marked = PLACED.stream().anyMatch(o -> o.marker().kind() == RoadMarker.Kind.CROSSING_STOP
				&& o.at().distance(placed.at()) < half + 15);
		if (!marked) {
			Vec line = placed.at().add(ahead.scale(-half - 5.5));
			stripe(consumers.getBuffer(RenderType.entityCutoutNoCull(WHITE)), matrices, line.add(left.scale(-1.9)),
					line.add(left.scale(1.9)), 0.2, 0.012, 0xFFF0F0F0, light);
		}
		int lamp = closed ? (int) (ticks / 10 % 2) : -1;
		for (int end : new int[] {-1, 1}) {
			if (end == 1 && paired) {
				continue;
			}
			// on the way in the post stands on the left, on the way out on the other side
			Vec side = left.scale(-end);
			Vec post = placed.at().add(ahead.scale(end * (half + 4.3))).add(side.scale(2.9));
			Vec facing = ahead.scale(end);
			boolean[] drawn = {false};
			model(matrices, post, facing,
					() -> drawn[0] = msr3.railmod.client.render.RoadModels.alarm(lamp, matrices, consumers, light));
			VertexConsumer buffer = consumers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
			if (!drawn[0]) {
				box(buffer, matrices, post, left, ahead, 0, 0, 0, 0.1, 2.6, 0.1, 0xFFE8C020, light);
				for (int i = 0; i < 2; i++) {
					box(buffer, matrices, post, left, ahead, i * 0.45 - 0.22, 2.2, end * 0.14, 0.14, 0.28, 0.03,
							lamp == i ? 0xFFFF2020 : 0xFF401010, lamp == i ? 0xF000F0 : light);
				}
			}
			// the barrier machine and its arm, striped, swinging from upright down across the lane
			Vec foot = placed.at().add(ahead.scale(end * (half + 3.6))).add(side.scale(2.7));
			box(buffer, matrices, foot, left, ahead, 0, 0, 0, 0.2, 1.05, 0.2, 0xFF3A3E42, light);
			double angle = (1 - down) * Math.PI / 2 * 0.95;
			Vec pivot = foot.add(new Vec(0, 0.95, 0));
			Vec reach = side.scale(-Math.cos(angle)).add(new Vec(0, Math.sin(angle), 0));
			Vec tall = side.scale(Math.sin(angle)).add(new Vec(0, Math.cos(angle), 0)).scale(0.06);
			for (int i = 0; i < 10; i++) {
				Vec from = pivot.add(reach.scale(i * 0.45));
				Vec to = pivot.add(reach.scale((i + 1) * 0.45));
				int colour = i % 2 == 0 ? 0xFFF0C418 : 0xFF181818;
				for (double face : new double[] {-0.05, 0.05}) {
					Vec off = ahead.scale(face);
					quad(buffer, matrices, from.sub(tall).add(off), to.sub(tall).add(off), to.add(tall).add(off),
							from.add(tall).add(off), colour, light);
				}
				Vec deep = ahead.scale(0.05);
				quad(buffer, matrices, from.add(tall).sub(deep), to.add(tall).sub(deep), to.add(tall).add(deep),
						from.add(tall).add(deep), colour, light);
			}
		}
	}

	private static void name(Minecraft client, MultiBufferSource consumers, PoseStack matrices, Placed placed) {
		Vec left = new Vec(placed.ahead().z(), 0, -placed.ahead().x());
		List<String> through = ROUTES.values().stream().filter(r -> r.stops().contains(placed.marker().id()))
				.map(BusRoute::name).toList();
		Vec top = placed.at().add(left.scale(2.2)).add(new Vec(0, 3.2, 0));
		text(client.font, consumers, matrices, top, placed.ahead(), placed.marker().name(), 0.025f, 0xFFFFFFFF, 0xF000F0);
		if (!through.isEmpty()) {
			text(client.font, consumers, matrices, top.add(new Vec(0, -0.25, 0)), placed.ahead(),
					String.join(" ", through), 0.018f, 0xFFFFE080, 0xF000F0);
		}
	}

	/** Centred text facing the traffic that comes along 'ahead'. */
	private static void text(Font font, MultiBufferSource consumers, PoseStack matrices, Vec at, Vec ahead, String words,
			float size, int colour, int light) {
		matrices.pushPose();
		matrices.translate(at.x(), at.y(), at.z());
		matrices.mulPose(com.mojang.math.Axis.YP.rotation((float) Math.atan2(-ahead.x(), -ahead.z())));
		matrices.scale(size, -size, size);
		font.drawInBatch(words, -font.width(words) / 2f, -4, colour, false, matrices.last().pose(), consumers,
				Font.DisplayMode.NORMAL, 0, light);
		matrices.popPose();
	}

	/** A box standing on 'foot', moved 'side' to the left and 'forward' along the road; half widths and height. */
	private static void box(VertexConsumer buffer, PoseStack matrices, Vec foot, Vec left, Vec ahead, double side,
			double up, double forward, double halfWide, double high, double halfDeep, int colour, int light) {
		Vec c = foot.add(left.scale(side)).add(ahead.scale(forward)).add(new Vec(0, up, 0));
		Vec x = left.scale(halfWide);
		Vec z = ahead.scale(halfDeep);
		Vec[] low = {c.add(x).add(z), c.sub(x).add(z), c.sub(x).sub(z), c.add(x).sub(z)};
		Vec h = new Vec(0, high, 0);
		quad(buffer, matrices, low[0].add(h), low[1].add(h), low[2].add(h), low[3].add(h), colour, light);
		for (int i = 0; i < 4; i++) {
			Vec a = low[i], b = low[(i + 1) % 4];
			quad(buffer, matrices, a, b, b.add(h), a.add(h), colour, light);
		}
	}

	/** A flat bar from one point to another, 'lift' above them. */
	private static void stripe(VertexConsumer buffer, PoseStack matrices, Vec a, Vec b, double half, double lift,
			int colour, int light) {
		Vec along = b.sub(a);
		double length = Math.hypot(along.x(), along.z());
		if (length < 1e-6) {
			return;
		}
		Vec side = new Vec(-along.z() / length * half, 0, along.x() / length * half);
		Vec up = new Vec(0, lift, 0);
		quad(buffer, matrices, a.add(side).add(up), b.add(side).add(up), b.sub(side).add(up), a.sub(side).add(up), colour, light);
	}

	private static void quad(VertexConsumer buffer, PoseStack matrices, Vec a, Vec b, Vec c, Vec d, int colour, int light) {
		Vec[] corners = {a, b, c, d};
		var pose = matrices.last();
		for (int i = 0; i < 4; i++) {
			buffer.addVertex(pose, (float) corners[i].x(), (float) corners[i].y(), (float) corners[i].z()).setColor(colour)
					.setUv(i == 1 || i == 2 ? 1 : 0, i > 1 ? 1 : 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
					.setNormal(pose, 0, 1, 0);
		}
	}
}
