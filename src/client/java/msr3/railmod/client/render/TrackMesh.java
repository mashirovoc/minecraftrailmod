package msr3.railmod.client.render;

import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.Vec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * Geometry of a stretch of a segment: ballast with sloped shoulders, concrete sleepers every
 * 0.5 m with fastenings, and rails with a foot, web and head.
 */
final class TrackMesh {
	static final int BALLAST = 0;
	static final int SLEEPER = 1;
	static final int FASTENING = 2;
	static final int RAIL_SIDE = 3;
	static final int RAIL_TOP = 4;
	static final int LAYERS = 5;

	record Quad(Vec a, Vec b, Vec c, Vec d, Vec normal, float u, float v, BlockPos light) {
	}

	@SuppressWarnings("unchecked")
	final List<Quad>[] quads = new List[LAYERS];
	final AABB bounds;

	private static final Vec UP = new Vec(0, 1, 0);
	private static final double BED = 0.04;
	private static final double SLEEPER_TOP = 0.11;
	private static final double RAIL_HEIGHT = 0.25;
	private static final double SLEEPER_SPACING = 0.5;

	TrackMesh(TrackCurve curve, double gauge, double from, double to) {
		for (int i = 0; i < LAYERS; i++) {
			quads[i] = new ArrayList<>();
		}
		double length = curve.length();
		double railCentre = gauge / 2 + 0.033;
		AABB box = null;
		// ballast and sleepers are wider on standard gauge
		double wider = Math.max(0, gauge - 1.067) / 2;

		int pieces = Math.max(1, (int) Math.ceil(length));
		for (int i = 0; i < pieces; i++) {
			double s0 = length * i / pieces;
			double s1 = length * (i + 1) / pieces;
			if (s0 < from || s0 >= to) {
				continue;
			}
			Frame f0 = Frame.at(curve, s0);
			Frame f1 = Frame.at(curve, s1);
			BlockPos light = lightAt(f0.position);

			strip(BALLAST, f0, f1, -1.2 - wider, BED, 1.2 + wider, BED, 1, light);
			strip(BALLAST, f0, f1, -1.6 - wider, 0.005, -1.2 - wider, BED, 0.4f, light);
			strip(BALLAST, f0, f1, 1.2 + wider, BED, 1.6 + wider, 0.005, 0.4f, light);
			for (int sign : new int[] {-1, 1}) {
				double c = sign * railCentre;
				// foot, web and head
				for (double edge : new double[] {-1, 1}) {
					strip(RAIL_SIDE, f0, f1, c + edge * 0.065, SLEEPER_TOP, c + edge * 0.065, SLEEPER_TOP + 0.025, 0.2f, light);
					strip(RAIL_SIDE, f0, f1, c + edge * 0.016, SLEEPER_TOP + 0.025, c + edge * 0.016, RAIL_HEIGHT - 0.04,
							0.3f, light);
					strip(RAIL_SIDE, f0, f1, c + edge * 0.033, RAIL_HEIGHT - 0.04, c + edge * 0.033, RAIL_HEIGHT, 0.2f, light);
				}
				strip(RAIL_SIDE, f0, f1, c - 0.065, SLEEPER_TOP + 0.025, c + 0.065, SLEEPER_TOP + 0.025, 0.2f, light);
				strip(RAIL_TOP, f0, f1, c - 0.033, RAIL_HEIGHT, c + 0.033, RAIL_HEIGHT, 0.15f, light);
			}
			Vec p0 = f0.position;
			Vec p1 = f1.position;
			AABB piece = new AABB(p0.x(), p0.y(), p0.z(), p1.x(), p1.y(), p1.z()).inflate(1.7);
			box = box == null ? piece : box.minmax(piece);
		}

		int sleepers = Math.max(1, (int) Math.round(length / SLEEPER_SPACING));
		for (int i = 0; i < sleepers; i++) {
			double s = length * (i + 0.5) / sleepers;
			if (s < from || s >= to) {
				continue;
			}
			Frame f = Frame.at(curve, s);
			BlockPos light = lightAt(f.position);
			box(SLEEPER, f, -1.0 - wider, 1.0 + wider, BED, SLEEPER_TOP, 0.12, light);
			for (int sign : new int[] {-1, 1}) {
				double c = sign * railCentre;
				box(FASTENING, f, c - 0.12, c + 0.12, SLEEPER_TOP, SLEEPER_TOP + 0.015, 0.07, light);
			}
		}
		bounds = box;
	}

	/** Position and axes of the track at one distance. */
	private record Frame(Vec position, Vec forward, Vec side) {
		static Frame at(TrackCurve curve, double s) {
			Vec forward = curve.tangent(s);
			return new Frame(curve.position(s), forward, forward.side());
		}

		Vec point(double across, double height) {
			return position.add(side.scale(across)).add(UP.scale(height));
		}
	}

	private static BlockPos lightAt(Vec p) {
		return BlockPos.containing(p.x(), p.y() + 0.5, p.z());
	}

	/** A band between two frames, from (a0, h0) to (a1, h1) across the track. */
	private void strip(int layer, Frame f0, Frame f1, double a0, double h0, double a1, double h1, float u,
			BlockPos light) {
		boolean flat = Math.abs(h1 - h0) < Math.abs(a1 - a0);
		quads[layer].add(new Quad(f0.point(a0, h0), f1.point(a0, h0), f1.point(a1, h1), f0.point(a1, h1),
				flat ? UP : f0.side, u, 1, light));
	}

	/** A block across the track: top, the two long faces and the two ends. */
	private void box(int layer, Frame f, double from, double to, double bottom, double top, double halfDepth,
			BlockPos light) {
		Vec back = f.forward.scale(-halfDepth);
		Vec front = f.forward.scale(halfDepth);
		Vec lowLeft = f.point(from, bottom);
		Vec lowRight = f.point(to, bottom);
		Vec highLeft = f.point(from, top);
		Vec highRight = f.point(to, top);
		float width = (float) Math.min(1, to - from);
		quads[layer].add(new Quad(highLeft.add(back), highLeft.add(front), highRight.add(front), highRight.add(back),
				UP, 0.25f, width, light));
		for (Vec face : new Vec[] {back, front}) {
			quads[layer].add(new Quad(lowLeft.add(face), lowRight.add(face), highRight.add(face), highLeft.add(face),
					face.normalize(), width, 0.1f, light));
		}
		quads[layer].add(new Quad(lowLeft.add(back), lowLeft.add(front), highLeft.add(front), highLeft.add(back),
				f.side.scale(-1), 0.25f, 0.1f, light));
		quads[layer].add(new Quad(lowRight.add(back), lowRight.add(front), highRight.add(front), highRight.add(back),
				f.side, 0.25f, 0.1f, light));
	}
}
