package msr3.railmod.client.render;

import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.Vec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/** Cached geometry of one segment: ballast, sleepers and rails. */
final class TrackMesh {
	static final int BALLAST = 0;
	static final int SLEEPER = 1;
	static final int RAIL = 2;

	record Quad(Vec a, Vec b, Vec c, Vec d, Vec normal, float u, float v, BlockPos light) {
	}

	@SuppressWarnings("unchecked")
	final List<Quad>[] quads = new List[] {new ArrayList<>(), new ArrayList<>(), new ArrayList<>()};
	final AABB bounds;

	private static final Vec UP = new Vec(0, 1, 0);

	TrackMesh(TrackCurve curve, double gauge) {
		double length = curve.length();
		AABB box = null;

		int pieces = Math.max(1, (int) Math.ceil(length));
		for (int i = 0; i < pieces; i++) {
			double s0 = length * i / pieces;
			double s1 = length * (i + 1) / pieces;
			Vec p0 = curve.position(s0);
			Vec p1 = curve.position(s1);
			Vec side0 = curve.tangent(s0).side();
			Vec side1 = curve.tangent(s1).side();
			BlockPos light = BlockPos.containing(p0.x(), p0.y() + 0.5, p0.z());

			strip(BALLAST, p0, side0, p1, side1, -1.2, 1.2, 0.08, light);
			for (int sign : new int[] {-1, 1}) {
				double center = sign * gauge / 2;
				strip(RAIL, p0, side0, p1, side1, center - 0.04, center + 0.04, 0.3, light);
				for (double edge : new double[] {center - 0.04, center + 0.04}) {
					Vec a = p0.add(side0.scale(edge));
					Vec b = p1.add(side1.scale(edge));
					quads[RAIL].add(new Quad(a.add(UP.scale(0.16)), b.add(UP.scale(0.16)),
							b.add(UP.scale(0.3)), a.add(UP.scale(0.3)), side0, 0.2f, 1, light));
				}
			}
			AABB piece = new AABB(p0.x(), p0.y(), p0.z(), p1.x(), p1.y(), p1.z()).inflate(1.5);
			box = box == null ? piece : box.minmax(piece);
		}

		int sleepers = Math.max(1, (int) (length / 0.65));
		for (int i = 0; i < sleepers; i++) {
			double s = length * (i + 0.5) / sleepers;
			Vec p = curve.position(s);
			Vec forward = curve.tangent(s);
			Vec side = forward.side();
			BlockPos light = BlockPos.containing(p.x(), p.y() + 0.5, p.z());
			Vec back = forward.scale(-0.12);
			Vec front = forward.scale(0.12);
			Vec left = side.scale(-0.95);
			Vec right = side.scale(0.95);
			Vec top = p.add(UP.scale(0.16));
			quads[SLEEPER].add(new Quad(top.add(left).add(back), top.add(left).add(front),
					top.add(right).add(front), top.add(right).add(back), UP, 0.25f, 1, light));
			for (Vec face : new Vec[] {back, front}) {
				Vec low = p.add(UP.scale(0.08)).add(face);
				Vec high = top.add(face);
				quads[SLEEPER].add(new Quad(low.add(left), low.add(right), high.add(right), high.add(left),
						face.normalize(), 1, 0.1f, light));
			}
		}
		bounds = box;
	}

	private void strip(int layer, Vec p0, Vec side0, Vec p1, Vec side1, double from, double to, double height,
			BlockPos light) {
		Vec lift = UP.scale(height);
		quads[layer].add(new Quad(
				p0.add(side0.scale(from)).add(lift), p1.add(side1.scale(from)).add(lift),
				p1.add(side1.scale(to)).add(lift), p0.add(side0.scale(to)).add(lift),
				UP, layer == BALLAST ? 1 : 0.2f, 1, light));
	}
}
