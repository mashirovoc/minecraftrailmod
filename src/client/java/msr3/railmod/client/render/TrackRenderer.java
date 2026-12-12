package msr3.railmod.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import msr3.railmod.client.ClientTrack;
import msr3.railmod.item.RailItems;
import msr3.railmod.item.RailToolItem;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.rtm.RtmRail;
import msr3.railmod.track.RailStyle;
import msr3.railmod.track.Anchor;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.Marker;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.RouteMarker;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.SpotMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.TrackNode;
import msr3.railmod.track.TrackPlanner;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShapeRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Draws the track; nodes, markers and the preview only while a rail tool is held. */
public final class TrackRenderer {
	// by TrackMesh layer: ballast, sleeper, fastening, rail side, rail top (tinted vanilla textures)
	private static final ResourceLocation[] TEXTURES = {
			ResourceLocation.withDefaultNamespace("textures/block/gravel.png"),
			ResourceLocation.withDefaultNamespace("textures/block/smooth_stone.png"),
			ResourceLocation.withDefaultNamespace("textures/block/iron_block.png"),
			ResourceLocation.withDefaultNamespace("textures/block/iron_block.png"),
			ResourceLocation.withDefaultNamespace("textures/block/iron_block.png"),
	};
	private static final int[] TINTS = {0xFFB4ACA4, 0xFFE8E4DC, 0xFF504840, 0xFF8A6A58, 0xFFE8ECF0};
	private static final ResourceLocation WHITE =
			ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
	private static final int[] ASPECT_COLORS = {0xFFFF2020, 0xFFFFB000, 0xFFFFD820, 0xFFA8E830, 0xFF20F060, 0xFF20FFB8};

	private TrackRenderer() {
	}

	/** Reads pack rails again. */
	public static void reloadRails() {
		PackRailMesh.clear();
	}

	/** Each segment's track as kept on the graphics card. */
	private static final Map<UUID, StaticMesh> STATIC = new HashMap<>();

	private static final Map<UUID, StaticMesh> BUILT = new HashMap<>();

	/** For when the tunnels and wires are sent afresh. */
	public static void clearStructures() {
		BUILT.values().forEach(StaticMesh::close);
		BUILT.clear();
	}

	public static void invalidate() {
		clearStructures();
		STATIC.values().forEach(StaticMesh::close);
		STATIC.clear();
	}

	public static void render(WorldRenderContext context) {
		Minecraft client = Minecraft.getInstance();
		MultiBufferSource consumers = context.consumers();
		if (consumers == null || client.player == null) {
			return;
		}
		// not provided before the entities are drawn; the view rotation is already applied there
		PoseStack matrices = context.matrixStack() != null ? context.matrixStack() : new PoseStack();
		var camera = context.camera().getPosition();
		double range = client.options.getEffectiveRenderDistance() * 16.0;

		matrices.pushPose();
		matrices.translate(-camera.x, -camera.y, -camera.z);

		// kept for segments that are gone would never be drawn again
		STATIC.entrySet().removeIf(e -> {
			if (ClientTrack.NETWORK.segment(e.getKey()) != null) {
				return false;
			}
			e.getValue().close();
			return true;
		});
		for (TrackSegment segment : ClientTrack.NETWORK.segments()) {
			StaticMesh built = STATIC.get(segment.id());
			if (built == null) {
				built = build(segment);
				STATIC.put(segment.id(), built);
			}
			built.draw(context, matrices, camera, range);
		}

		for (var structure : ClientTrack.STRUCTURES) {
			BUILT.computeIfAbsent(structure.id(), id -> StructureMesh.of(structure)).draw(context, matrices, camera, range);
		}

		PlatformMesh.render(context, matrices, consumers, camera, range);

		Item held = client.player.getMainHandItem().getItem();
		if (!(held instanceof RailToolItem)) {
			held = client.player.getOffhandItem().getItem();
		}
		boolean tool = held instanceof RailToolItem;
		renderSignals(context, matrices, consumers);
		if (tool) {
			renderBands(matrices, consumers);
		}
		if (tool) {
			renderMarkers(context, matrices, consumers, true);
		}
		if (tool) {
			renderNodes(matrices, consumers);
			if (held == RailItems.TRACK_TOOL) {
				renderPreview(client, matrices, consumers);
			}
		}
		matrices.popPose();
	}

	private static void vertex(VertexConsumer buffer, PoseStack matrices, Vec p, Vec normal, float u, float v, int light,
			int color) {
		var pose = matrices.last();
		buffer.addVertex(pose, (float) p.x(), (float) p.y(), (float) p.z())
				.setColor(color)
				.setUv(u, v)
				.setOverlay(OverlayTexture.NO_OVERLAY)
				.setLight(light)
				.setNormal(pose, (float) normal.x(), (float) normal.y(), (float) normal.z());
	}

	private static void line(VertexConsumer buffer, PoseStack matrices, Vec from, Vec to, int argb) {
		var pose = matrices.last();
		Vec n = to.sub(from).normalize();
		for (Vec p : new Vec[] {from, to}) {
			buffer.addVertex(pose, (float) p.x(), (float) p.y(), (float) p.z())
					.setColor(argb)
					.setNormal(pose, (float) n.x(), (float) n.y(), (float) n.z());
		}
	}

	private static void box(PoseStack matrices, VertexConsumer buffer, Vec p, float r, float g, float b) {
		ShapeRenderer.renderLineBox(matrices, buffer, new AABB(p.x() - 0.3, p.y() + 0.3, p.z() - 0.3,
				p.x() + 0.3, p.y() + 0.9, p.z() + 0.3), r, g, b, 1);
	}

	private static void renderNodes(PoseStack matrices, MultiBufferSource consumers) {
		VertexConsumer lines = consumers.getBuffer(RenderType.lines());
		for (TrackNode node : ClientTrack.NETWORK.nodes()) {
			boolean junction = ClientTrack.NETWORK.segmentsAt(node.id()).size() >= 3;
			box(matrices, lines, node.position(), junction ? 1 : 0.2f, junction ? 0.6f : 0.8f, junction ? 0 : 1);
		}
	}

	/** Metres of track in one piece of the mesh. */
	private static final double STRETCH = 32;

	/** The segment's track, by its rail pack or else the mod's own look: its shape is made when first seen. */
	private static StaticMesh build(TrackSegment segment) {
		StaticMesh built = new StaticMesh();
		TrackCurve curve = ClientTrack.NETWORK.curve(segment.id());
		RtmRail rail = RtmPacks.rails().get(segment.rail());
		ResourceLocation packTexture = rail == null ? null : PackRailMesh.texture(rail);
		double gauge = RailStyle.gaugeMm(segment.rail()) / 1000.0;
		int stretches = Math.max(1, (int) Math.ceil(curve.length() / STRETCH));
		for (int i = 0; i < stretches; i++) {
			double from = curve.length() * i / stretches;
			double to = i + 1 == stretches ? curve.length() + 1 : curve.length() * (i + 1) / stretches;
			AABB bounds = null;
			List<BlockPos> samples = new ArrayList<>();
			for (double s = from; s < Math.min(to, curve.length()) + 4; s += 4) {
				Vec p = curve.position(Math.min(s, Math.min(to, curve.length())));
				AABB around = new AABB(p.x(), p.y(), p.z(), p.x(), p.y(), p.z()).inflate(3.6);
				bounds = bounds == null ? around : bounds.minmax(around);
				samples.add(BlockPos.containing(p.x(), p.y() + 0.5, p.z()));
			}
			built.add(bounds, samples, sink -> {
				if (packTexture != null) {
					for (PackRailMesh.Quad quad : PackRailMesh.quads(curve, rail, from, to)) {
						sink.add(packTexture, quad.corners(), quad.uv(), quad.normal(), 0xFFFFFFFF, quad.light());
					}
					return;
				}
				TrackMesh mesh = new TrackMesh(curve, gauge, from, to);
				for (int layer = 0; layer < TEXTURES.length; layer++) {
					for (TrackMesh.Quad quad : mesh.quads[layer]) {
						sink.add(TEXTURES[layer], new Vec[] {quad.a(), quad.b(), quad.c(), quad.d()},
								new float[] {0, 0, 0, quad.v(), quad.u(), quad.v(), quad.u(), 0}, quad.normal(), TINTS[layer],
								quad.light());
					}
				}
			});
		}
		return built;
	}

	/** Platforms and depots are bands as long as themselves, behind a one-way marker. */
	private static void renderBands(PoseStack matrices, MultiBufferSource consumers) {
		VertexConsumer buffer = consumers.getBuffer(RenderType.entityTranslucent(WHITE));
		for (Marker marker : ClientTrack.NETWORK.markers()) {
			double length;
			int color;
			if (marker instanceof StationMarker station) {
				length = station.length();
				color = station.stabling() ? 0x70A0A8B0 : 0x7040C0FF;
			} else if (marker instanceof DepotMarker depot) {
				length = Math.min(depot.length(), 200);
				color = 0x70E060E0;
			} else {
				continue;
			}
			TrackCurve curve = ClientTrack.NETWORK.curve(marker.segment());
			// within this segment only: a band is a hint, not a measurement
			double from = Math.max(0, marker.s()
					- (marker.direction() == MarkerDirection.FORWARD ? length : marker.direction() == MarkerDirection.BOTH ? length / 2 : 0));
			double to = Math.min(curve.length(), marker.s()
					+ (marker.direction() == MarkerDirection.BACKWARD ? length : marker.direction() == MarkerDirection.BOTH ? length / 2 : 0));
			int pieces = Math.max(1, (int) Math.ceil(to - from));
			Vec up = new Vec(0, 1, 0);
			for (int i = 0; i < pieces; i++) {
				double s0 = from + (to - from) * i / pieces;
				double s1 = from + (to - from) * (i + 1) / pieces;
				Vec a = curve.position(s0).add(up.scale(0.36));
				Vec b = curve.position(s1).add(up.scale(0.36));
				Vec sideA = curve.tangent(s0).side().scale(0.8);
				Vec sideB = curve.tangent(s1).side().scale(0.8);
				for (Vec p : new Vec[] {a.sub(sideA), b.sub(sideB), b.add(sideB), a.add(sideA)}) {
					vertex(buffer, matrices, p, up, 0.5f, 0.5f, 0xF000F0, color);
				}
			}
		}
	}

	/** A post with a lamp beside the track, on the left of the trains it faces. */
	private static void renderSignals(WorldRenderContext context, PoseStack matrices, MultiBufferSource consumers) {
		VertexConsumer buffer = consumers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
		for (Marker marker : ClientTrack.NETWORK.markers()) {
			if (!(marker instanceof SignalMarker)) {
				continue;
			}
			TrackCurve curve = ClientTrack.NETWORK.curve(marker.segment());
			int way = marker.direction() == MarkerDirection.BACKWARD ? -1 : 1;
			Vec base = curve.position(marker.s()).add(curve.tangent(marker.s()).side().scale(-2.2 * way));
			// a signal block of the world stands there instead
			if (HeadCheck.has(context.world(), marker.id(), base.x(), base.y(), base.z())) {
				continue;
			}
			int light = LevelRenderer.getLightColor(context.world(), BlockPos.containing(base.x(), base.y() + 1, base.z()));
			cuboid(buffer, matrices, base, 0.06, 0, 2.6, 0xFF505050, light);
			cuboid(buffer, matrices, base, 0.17, 2.6, 3.5, 0xFF181818, light);
			// three lamps, one above another: green, yellow, red from the top; the aspect lights one
			int aspect = ClientTrack.aspect(marker.id());
			int lit = aspect <= 0 ? 0 : aspect >= 4 ? 2 : 1;
			for (int lamp = 0; lamp < 3; lamp++) {
				cuboid(buffer, matrices, base, 0.18, 2.7 + lamp * 0.27, 2.86 + lamp * 0.27,
						lamp == lit ? ASPECT_COLORS[aspect] : 0xFF303030, lamp == lit ? 0xF000F0 : light);
			}
		}
	}

	private static void cuboid(VertexConsumer buffer, PoseStack matrices, Vec base, double half, double bottom,
			double top, int color, int light) {
		Vec[] corners = {new Vec(-half, 0, -half), new Vec(half, 0, -half), new Vec(half, 0, half),
				new Vec(-half, 0, half)};
		for (int i = 0; i < 4; i++) {
			Vec a = base.add(corners[i]);
			Vec b = base.add(corners[(i + 1) % 4]);
			Vec normal = corners[i].add(corners[(i + 1) % 4]).normalize();
			Vec[] face = {a.add(new Vec(0, bottom, 0)), b.add(new Vec(0, bottom, 0)), b.add(new Vec(0, top, 0)),
					a.add(new Vec(0, top, 0))};
			for (Vec p : face) {
				var pose = matrices.last();
				buffer.addVertex(pose, (float) p.x(), (float) p.y(), (float) p.z())
						.setColor(color)
						.setUv(0.5f, 0.5f)
						.setOverlay(OverlayTexture.NO_OVERLAY)
						.setLight(light)
						.setNormal(pose, (float) normal.x(), (float) normal.y(), (float) normal.z());
			}
		}
	}

	/** Markers are shown only with a building item in hand. */
	private static void renderMarkers(WorldRenderContext context, PoseStack matrices, MultiBufferSource consumers,
			boolean tool) {
		for (Marker marker : ClientTrack.NETWORK.markers()) {
			if (!tool && !(marker instanceof StationMarker)) {
				continue;
			}
			TrackCurve curve = ClientTrack.NETWORK.curve(marker.segment());
			Vec base = curve.position(marker.s());
			int color = switch (marker) {
				case SpeedMarker m -> 0xFFFFD000;
				case StationMarker m -> 0xFF60E0FF;
				case DepotMarker m -> 0xFFFF80FF;
				case SignalMarker m -> 0xFFFFFFFF;
				case SpotMarker m -> 0xFFFFA040;
				case RouteMarker m -> 0xFF80FF80;
				case msr3.railmod.track.DirectionMarker m -> 0xFFB0B0FF;
			};
			String text = switch (marker) {
				case SpeedMarker m -> Integer.toString(m.kmh());
				case StationMarker m -> m.station() + " " + m.platform();
				case DepotMarker m -> "[" + m.name() + "]";
				case SignalMarker m -> "S";
				case SpotMarker m -> "◎ " + m.name();
				case RouteMarker m -> "◇";
				case msr3.railmod.track.DirectionMarker m -> m.direction() == msr3.railmod.track.MarkerDirection.BACKWARD ? "◀" : "▶";
			};
			// signs stand beside the track so that trains do not hide them
			if (marker instanceof StationMarker) {
				base = base.add(curve.tangent(marker.s()).side().scale(2.4));
			}
			Vec top = base.add(new Vec(0, marker instanceof StationMarker ? 3.6 : 2, 0));
			if (tool) {
				VertexConsumer lines = consumers.getBuffer(RenderType.lines());
				line(lines, matrices, base, top, color);
				if (marker.direction() != MarkerDirection.BOTH) {
					Vec way = curve.tangent(marker.s()).scale(marker.direction() == MarkerDirection.FORWARD ? 1 : -1);
					Vec tip = top.add(way);
					line(lines, matrices, top, tip, color);
					line(lines, matrices, tip, tip.sub(way.scale(0.3)).add(way.side().scale(0.2)), color);
					line(lines, matrices, tip, tip.sub(way.scale(0.3)).sub(way.side().scale(0.2)), color);
				}
			}

			Font font = Minecraft.getInstance().font;
			matrices.pushPose();
			matrices.translate(top.x(), top.y() + 0.35, top.z());
			matrices.mulPose(context.camera().rotation());
			float size = marker instanceof StationMarker ? 0.07f : 0.05f;
			matrices.scale(size, -size, size);
			font.drawInBatch(text, -font.width(text) / 2f, 0, color, false, matrices.last().pose(), consumers,
					Font.DisplayMode.NORMAL, 0xA0000000, 0xF000F0);
			matrices.popPose();
		}
	}

	private static void renderPreview(Minecraft client, PoseStack matrices, MultiBufferSource consumers) {
		Vec aim = RailToolItem.aim(client.player);
		if (aim == null) {
			return;
		}
		Anchor end = TrackPlanner.anchor(ClientTrack.NETWORK, aim, client.player.getYRot());
		VertexConsumer lines = consumers.getBuffer(RenderType.lines());
		box(matrices, lines, end.position(), 1, 1, 1);

		Anchor start = ClientTrack.start();
		if (start == null) {
			// show which way a new node would point
			Vec at = end.position().add(new Vec(0, 0.6, 0));
			line(lines, matrices, at.sub(end.direction()), at.add(end.direction()), 0xFFFFFFFF);
			return;
		}
		box(matrices, lines, start.position(), 0.2f, 1, 0.2f);
		TrackPlanner.Plan plan = TrackPlanner.plan(start, end, ClientTrack.limits());
		int color = plan.error() == null ? 0xFF40FF40 : 0xFFFF4040;
		TrackCurve curve = plan.curve();
		int pieces = Math.max(1, (int) Math.ceil(curve.length()));
		Vec lift = new Vec(0, 0.4, 0);
		for (int i = 0; i < pieces; i++) {
			double s0 = curve.length() * i / pieces;
			double s1 = curve.length() * (i + 1) / pieces;
			for (int sign : new int[] {-1, 1}) {
				double offset = sign * ClientTrack.gauge() / 2;
				line(lines, matrices,
						curve.position(s0).add(curve.tangent(s0).side().scale(offset)).add(lift),
						curve.position(s1).add(curve.tangent(s1).side().scale(offset)).add(lift), color);
			}
		}
	}
}
