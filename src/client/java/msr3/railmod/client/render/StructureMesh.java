package msr3.railmod.client.render;

import msr3.railmod.track.Structure;
import msr3.railmod.track.Vec;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Turns a tunnel lining or an overhead wire into quads for a StaticMesh. */
final class StructureMesh {
	private static final ResourceLocation CONCRETE =
			ResourceLocation.withDefaultNamespace("textures/block/smooth_stone.png");
	private static final ResourceLocation PAINT =
			ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");

	private StructureMesh() {
	}

	/** Points of the path in one piece of the mesh. */
	private static final int STRETCH = 32;
	private static final StaticMesh.Sink NOWHERE = (texture, corners, uv, normal, color, light) -> {
	};

	static StaticMesh of(Structure structure) {
		StaticMesh mesh = new StaticMesh();
		List<Vec> path = structure.path();
		for (int first = 0; first < path.size() - 1; first += STRETCH) {
			int from = first;
			int to = first + STRETCH >= path.size() - 1 ? path.size() : first + STRETCH;
			net.minecraft.world.phys.AABB bounds = null;
			List<BlockPos> samples = new java.util.ArrayList<>();
			for (int i = from; i <= Math.min(to, path.size() - 1); i++) {
				Vec p = path.get(i);
				double reach = structure.width() + 2;
				var around = new net.minecraft.world.phys.AABB(p.x() - reach, p.y() - 1, p.z() - reach, p.x() + reach,
						p.y() + structure.height() + 2, p.z() + reach);
				bounds = bounds == null ? around : bounds.minmax(around);
				if (i % 4 == 0) {
					samples.add(light(p.add(new Vec(0, 1, 0))));
				}
			}
			mesh.add(bounds, samples, sink -> {
				if (structure.kind() == Structure.Kind.TUNNEL) {
					tunnel(sink, structure, from, to);
				} else {
					wire(sink, structure, from, to);
				}
			});
		}
		return mesh;
	}

	/** The direction to the right of the way along, at point i. */
	private static Vec right(List<Vec> path, int i) {
		Vec step = path.get(Math.min(path.size() - 1, i + 1)).sub(path.get(Math.max(0, i - 1)));
		double flat = Math.max(1e-6, Math.hypot(step.x(), step.z()));
		return new Vec(-step.z() / flat, 0, step.x() / flat);
	}

	private static Vec at(Vec centre, Vec right, double across, double up) {
		return new Vec(centre.x() + right.x() * across, centre.y() + up, centre.z() + right.z() * across);
	}

	private static BlockPos light(Vec p) {
		return BlockPos.containing(p.x(), p.y(), p.z());
	}

	private static void tunnel(StaticMesh.Sink sink, Structure s, int from, int to) {
		double half = s.width() / 2;
		if (s.style() == Structure.SHIELD) {
			shield(sink, s, from, to);
			return;
		}
		// the inside face of the cross-section: up the left wall, over, and down the right
		int steps = s.style() == 1 ? 14 : 1;
		double[][] section = new double[steps + 3][];
		section[0] = new double[] {-half, 0};
		for (int i = 0; i <= steps; i++) {
			double across = s.style() == 1 ? -half * Math.cos(Math.PI * i / steps) : -half + 2 * half * i / steps;
			section[i + 1] = new double[] {across, s.ceiling(across)};
		}
		section[steps + 2] = new double[] {half, 0};
		double run = 0;
		double lamp = s.spacing() / 2.0;
		List<Vec> path = s.path();
		for (int i = 0; i + 1 < path.size(); i++) {
			// the whole way is walked, so that lamps and joints fall where they should; only this stretch is kept
			StaticMesh.Sink mesh = i >= from && i < to ? sink : NOWHERE;
			Vec a = path.get(i), b = path.get(i + 1);
			Vec ra = right(path, i), rb = right(path, i + 1);
			double length = a.distance(b);
			float u0 = (float) (run % 1), u1 = u0 + (float) length;
			double round = 0;
			for (int k = 0; k + 1 < section.length; k++) {
				double[] p = section[k], q = section[k + 1];
				double side = Math.hypot(q[0] - p[0], q[1] - p[1]);
				float v0 = (float) (round % 1), v1 = v0 + (float) side;
				Vec[] corners = {at(a, ra, p[0], p[1]), at(b, rb, p[0], p[1]), at(b, rb, q[0], q[1]), at(a, ra, q[0], q[1])};
				// facing inwards
				double nx = (q[1] - p[1]) / side, ny = -(q[0] - p[0]) / side;
				Vec normal = new Vec(ra.x() * nx, ny, ra.z() * nx);
				Vec lit = at(a, ra, (p[0] + q[0]) / 2 * 0.8, Math.max(0.5, (p[1] + q[1]) / 2 - 0.5));
				mesh.add(CONCRETE, corners, new float[] {u0, v0, u1, v0, u1, v1, u0, v1}, normal,
						k % 2 == 0 ? 0xFFC8C8C8 : 0xFFBEBEBE, light(lit));
				round += side;
			}
			// a lamp on the right wall now and then, always lit
			if (s.spacing() > 0) {
				lamp -= length;
				if (lamp <= 0) {
					lamp += s.spacing();
					double up = s.height() * 0.6;
					Vec[] corners = {at(a, ra, half - 0.03, up), at(b, rb, half - 0.03, up), at(b, rb, half - 0.03, up + 0.18),
							at(a, ra, half - 0.03, up + 0.18)};
					mesh.add(PAINT, corners, new float[] {0, 0, 1, 0, 1, 1, 0, 1}, ra.scale(-1), 0xFFFFF6D8, null);
				}
			}
			run += length;
		}
	}

	/**
	 * A shield-driven tunnel: a ring of concrete segments every 1.2 m, with dark joints round each ring and between
	 * the segments, which are staggered from one ring to the next, and bolt boxes beside them.
	 */
	private static void shield(StaticMesh.Sink sink, Structure s, int from, int to) {
		double radius = s.width() / 2;
		double centre = radius * Structure.CENTRE;
		// the floor cuts the circle this far below its centre
		double low = -Math.asin(Structure.CENTRE);
		double sweep = Math.PI - 2 * low;
		int faces = 30;
		int ringPieces = 5;
		List<Vec> path = s.path();
		double run = 0;
		double lamp = s.spacing() / 2.0;
		for (int i = 0; i + 1 < path.size(); i++) {
			StaticMesh.Sink mesh = i >= from && i < to ? sink : NOWHERE;
			Vec a = path.get(i), b = path.get(i + 1);
			Vec ra = right(path, i), rb = right(path, i + 1);
			double length = a.distance(b);
			// cut where a ring ends, so that the joint falls exactly there
			double done = 0;
			while (done < length - 1e-6) {
				int ring = (int) Math.floor((run + done) / 1.2 + 1e-6);
				double end = Math.min(length, (ring + 1) * 1.2 - run);
				Vec p0 = a.lerp(b, done / length), p1 = a.lerp(b, end / length);
				Vec r0 = ra.lerp(rb, done / length).normalize(), r1 = ra.lerp(rb, end / length).normalize();
				boolean joint = Math.abs((run + done) - ring * 1.2) < 1e-3;
				Vec gap = p1.sub(p0).normalize().scale(0.035);
				for (int k = 0; k < faces; k++) {
					double t0 = Math.PI - low - sweep * k / faces;
					double t1 = Math.PI - low - sweep * (k + 1) / faces;
					int shade = (ring + (k + ring % 2 * 3) / (faces / ringPieces)) % 2 == 0 ? 0xFFC4C4C0 : 0xFFB8B8B4;
					ringFace(mesh, p0, r0, p1, r1, radius, centre, t0, t1, shade);
					if (joint) {
						ringFace(mesh, p0, r0, p0.add(gap), r0, radius - 0.008, centre, t0, t1, 0xFF4A4A48);
					}
					// the joints between segments, half a segment further round on every other ring
					if ((k + ring % 2 * 3) % (faces / ringPieces) == 0 && k > 0) {
						double thin = 0.03 / radius;
						ringFace(mesh, p0, r0, p1, r1, radius - 0.01, centre, t0 + thin / 2, t0 - thin / 2, 0xFF4A4A48);
						if (joint) {
							Vec at = p0.add(p1.sub(p0).normalize().scale(0.2));
							ringFace(mesh, p0.add(gap), r0, at, r0, radius - 0.012, centre, t0 - thin, t0 - thin * 5, 0xFF6E6E6A);
						}
					}
				}
				done = end;
			}
			if (s.spacing() > 0) {
				lamp -= length;
				if (lamp <= 0) {
					lamp += s.spacing();
					double up = centre + radius * 0.25;
					double side = Math.sqrt(radius * radius - (up - centre) * (up - centre)) - 0.12;
					Vec[] corners = {at(a, ra, side, up), at(b, rb, side, up), at(b, rb, side - 0.04, up + 0.16),
							at(a, ra, side - 0.04, up + 0.16)};
					mesh.add(PAINT, corners, new float[] {0, 0, 1, 0, 1, 1, 0, 1}, ra.scale(-1), 0xFFFFF6D8, null);
				}
			}
			run += length;
		}
	}

	/** One flat face of a ring between two angles (0 to the right, a quarter turn up), seen from inside. */
	private static void ringFace(StaticMesh.Sink mesh, Vec p0, Vec r0, Vec p1, Vec r1, double radius, double centre,
			double t0, double t1, int colour) {
		double c0 = Math.cos(t0) * radius, h0 = centre + Math.sin(t0) * radius;
		double c1 = Math.cos(t1) * radius, h1 = centre + Math.sin(t1) * radius;
		Vec[] corners = {at(p0, r0, c0, h0), at(p1, r1, c0, h0), at(p1, r1, c1, h1), at(p0, r0, c1, h1)};
		double mid = (t0 + t1) / 2;
		Vec normal = new Vec(-r0.x() * Math.cos(mid), -Math.sin(mid), -r0.z() * Math.cos(mid));
		BlockPos lit = light(at(p0, r0, Math.cos(mid) * radius * 0.75, Math.max(0.5, centre + Math.sin(mid) * radius * 0.75)));
		mesh.add(CONCRETE, corners, new float[] {0, 0, 1, 0, 1, 1, 0, 1}, normal, colour, lit);
	}

	/** A bar of square section between two points, as thick as 'thick'. */
	private static void bar(StaticMesh.Sink mesh, Vec from, Vec to, double thick, int colour) {
		Vec along = to.sub(from);
		Vec side = Math.hypot(along.x(), along.z()) < 1e-6 ? new Vec(thick / 2, 0, 0)
				: new Vec(-along.z(), 0, along.x()).scale(thick / 2 / Math.hypot(along.x(), along.z()));
		Vec up = Math.hypot(along.x(), along.z()) < 1e-6 ? new Vec(0, 0, thick / 2) : new Vec(0, thick / 2, 0);
		Vec[][] faces = {
				{from.sub(side).add(up), to.sub(side).add(up), to.add(side).add(up), from.add(side).add(up)},
				{from.sub(side).sub(up), to.sub(side).sub(up), to.add(side).sub(up), from.add(side).sub(up)},
				{from.add(side).sub(up), to.add(side).sub(up), to.add(side).add(up), from.add(side).add(up)},
				{from.sub(side).sub(up), to.sub(side).sub(up), to.sub(side).add(up), from.sub(side).add(up)}};
		for (Vec[] face : faces) {
			mesh.add(PAINT, face, new float[] {0, 0, 1, 0, 1, 1, 0, 1}, new Vec(0, 1, 0), colour, light(from.add(new Vec(0, 0.3, 0))));
		}
	}

	private static void wire(StaticMesh.Sink sink, Structure s, int from, int to) {
		List<Vec> path = s.path();
		double h = s.height();
		int side = s.style() < 0 ? -1 : 1;
		double spacing = Math.max(10, s.spacing());
		double total = path.size() - 1;
		Vec before = null;
		Vec messengerBefore = null;
		for (int i = 0; i < path.size(); i++) {
			StaticMesh.Sink mesh = i >= from && i < to ? sink : NOWHERE;
			Vec right = right(path, i);
			double span = i % spacing / spacing;
			// the contact wire wanders from side to side, so as not to wear one groove into the pantograph
			double wander = (i / (int) spacing % 2 == 0 ? 1 : -1) * 0.2 * (1 - 2 * span);
			Vec contact = at(path.get(i), right, wander, h);
			// the messenger sags between the masts
			Vec messenger = at(path.get(i), right, wander, h + 0.9 - 0.7 * 4 * span * (1 - span));
			if (before != null) {
				bar(mesh, before, contact, 0.03, 0xFF3A3430);
				bar(mesh, messengerBefore, messenger, 0.025, 0xFF3A3430);
			}
			if (i % 5 == 0) {
				bar(mesh, contact, messenger, 0.015, 0xFF3A3430);
			}
			if (i % (int) spacing == 0 || i == total) {
				Vec foot = at(path.get(i), right, side * s.width(), 0);
				bar(mesh, foot, foot.add(new Vec(0, h + 1.3, 0)), 0.22, 0xFF8A9094);
				bar(mesh, foot.add(new Vec(0, h + 1.1, 0)), at(path.get(i), right, -side * 0.4, h + 1.1), 0.09, 0xFF8A9094);
				bar(mesh, foot.add(new Vec(0, h + 0.35, 0)), at(path.get(i), right, wander, h + 0.05), 0.05, 0xFF8A9094);
			}
			before = contact;
			messengerBefore = messenger;
		}
	}
}
