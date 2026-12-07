package msr3.railmod.track;

/**
 * Cubic curve (Hermite in Bezier form) with a precomputed arc-length table,
 * so position and direction can be looked up by distance s (SPEC §5.2).
 */
public final class TrackCurve {
	private static final int STEPS = 128;

	private final Vec p0;
	private final Vec p1;
	private final Vec p2;
	private final Vec p3;
	private final double[] lengths = new double[STEPS + 1];

	public TrackCurve(Vec p0, Vec p1, Vec p2, Vec p3) {
		this.p0 = p0;
		this.p1 = p1;
		this.p2 = p2;
		this.p3 = p3;
		Vec previous = p0;
		for (int i = 1; i <= STEPS; i++) {
			Vec point = point((double) i / STEPS);
			lengths[i] = lengths[i - 1] + point.distance(previous);
			previous = point;
		}
	}

	public double length() {
		return lengths[STEPS];
	}

	public Vec[] controlPoints() {
		return new Vec[] {p0, p1, p2, p3};
	}

	private Vec point(double t) {
		double u = 1 - t;
		return p0.scale(u * u * u).add(p1.scale(3 * u * u * t)).add(p2.scale(3 * u * t * t)).add(p3.scale(t * t * t));
	}

	private Vec derivative(double t) {
		double u = 1 - t;
		return p1.sub(p0).scale(3 * u * u).add(p2.sub(p1).scale(6 * u * t)).add(p3.sub(p2).scale(3 * t * t));
	}

	private Vec secondDerivative(double t) {
		double u = 1 - t;
		return p2.sub(p1.scale(2)).add(p0).scale(6 * u).add(p3.sub(p2.scale(2)).add(p1).scale(6 * t));
	}

	/** Curve parameter t at distance s from the start. */
	public double parameterAt(double s) {
		if (s <= 0) {
			return 0;
		}
		if (s >= length()) {
			return 1;
		}
		int low = 0;
		int high = STEPS;
		while (high - low > 1) {
			int mid = (low + high) / 2;
			if (lengths[mid] <= s) {
				low = mid;
			} else {
				high = mid;
			}
		}
		double part = lengths[high] - lengths[low];
		double fraction = part < 1e-12 ? 0 : (s - lengths[low]) / part;
		return (low + fraction) / STEPS;
	}

	public Vec position(double s) {
		return point(parameterAt(s));
	}

	/** Unit direction of travel from start to end. */
	public Vec tangent(double s) {
		return derivative(parameterAt(s)).normalize();
	}

	/** Distance along the curve of the point closest to the target. */
	public double closest(Vec target) {
		double best = 0;
		double bestDistance = Double.MAX_VALUE;
		for (int i = 0; i <= STEPS; i++) {
			double s = lengths[i];
			double d = position(s).distance(target);
			if (d < bestDistance) {
				bestDistance = d;
				best = s;
			}
		}
		double step = length() / STEPS;
		while (step > 1e-4) {
			step /= 2;
			for (double s : new double[] {best - step, best + step}) {
				double clamped = Math.max(0, Math.min(length(), s));
				double d = position(clamped).distance(target);
				if (d < bestDistance) {
					bestDistance = d;
					best = clamped;
				}
			}
		}
		return best;
	}

	/** Horizontal radius of curvature at distance s; infinite where straight. */
	public double radiusAt(double s) {
		double t = parameterAt(s);
		Vec d = derivative(t);
		Vec dd = secondDerivative(t);
		double speed = Math.hypot(d.x(), d.z());
		double cross = Math.abs(d.x() * dd.z() - d.z() * dd.x());
		return cross < 1e-9 ? Double.POSITIVE_INFINITY : speed * speed * speed / cross;
	}

	/** Smallest horizontal radius of curvature; infinite for a straight line. */
	public double minRadius() {
		double min = Double.POSITIVE_INFINITY;
		for (int i = 0; i <= STEPS; i++) {
			double t = (double) i / STEPS;
			Vec d = derivative(t);
			Vec dd = secondDerivative(t);
			double speed = Math.hypot(d.x(), d.z());
			double cross = Math.abs(d.x() * dd.z() - d.z() * dd.x());
			if (speed < 1e-6) {
				return 0;
			}
			if (cross > 1e-9) {
				min = Math.min(min, speed * speed * speed / cross);
			}
		}
		return min;
	}

	/** Steepest gradient in permille. */
	public double maxGradePermille() {
		double max = 0;
		for (int i = 0; i <= STEPS; i++) {
			Vec d = derivative((double) i / STEPS);
			double run = Math.hypot(d.x(), d.z());
			if (run > 1e-6) {
				max = Math.max(max, Math.abs(d.y()) / run * 1000);
			}
		}
		return max;
	}
}
