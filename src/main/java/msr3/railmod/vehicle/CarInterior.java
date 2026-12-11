package msr3.railmod.vehicle;

import msr3.railmod.rtm.ModelData;
import msr3.railmod.track.Vec;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Where a rider can stand in a car, seen from above: a grid of what is in the way between
 * knee and shoulder height, plus the doorways. In model coordinates, metres.
 */
public final class CarInterior {
	private static final double CELL = 0.05;
	private static final double HALF_WIDTH = 1.6;
	/** How close a rider's middle may come to anything. */
	private static final double BODY = 0.16;
	/** Beyond this distance from the middle a rider in an open doorway is outside. */
	public static final double OUTSIDE = 1.32;
	private static final double DOOR_PLANE = 1.12;

	private final double halfLength;
	private final boolean[][] solid;
	/** Doorways as {z from, z to}. */
	private final List<double[]> doors;

	private CarInterior(double halfLength, List<double[]> doors) {
		this.halfLength = halfLength;
		this.doors = doors;
		this.solid = new boolean[(int) (HALF_WIDTH * 2 / CELL) + 1][(int) (halfLength * 2 / CELL) + 1];
	}

	/** From a pack model; floor is the floor's height in model coordinates. */
	public static CarInterior of(ModelData model, double floor, double length) {
		List<double[]> spans = new ArrayList<>();
		for (ModelData.Face face : model.faces()) {
			if (face.object().toLowerCase(Locale.ROOT).startsWith("door") && face.corners()[0].x() > 0) {
				double low = Double.MAX_VALUE;
				double high = -Double.MAX_VALUE;
				for (Vec c : face.corners()) {
					low = Math.min(low, c.z());
					high = Math.max(high, c.z());
				}
				spans.add(new double[] {low, high});
			}
		}
		CarInterior interior = new CarInterior(length / 2, merge(spans));
		for (ModelData.Face face : model.faces()) {
			String name = face.object().toLowerCase(Locale.ROOT);
			// doors open, and only one of the two turnable seat sets is there at a time
			if (!name.startsWith("door") && !name.startsWith("reversibleseat1")) {
				Vec[] c = face.corners();
				for (int i = 1; i + 1 < c.length; i++) {
					interior.fill(c[0], c[i], c[i + 1], floor + 0.3, floor + 1.4);
				}
			}
		}
		return interior;
	}

	/** The built-in car: plain side walls with four doors each side. */
	public static CarInterior builtIn(double length) {
		double half = length / 2 - 0.25;
		List<double[]> doors = new ArrayList<>();
		for (int door = 0; door < 4; door++) {
			double centre = -half + 2 * half * (door + 0.5) / 4;
			doors.add(new double[] {centre - 0.65, centre + 0.65});
		}
		CarInterior interior = new CarInterior(length / 2, doors);
		for (double x : new double[] {-1.4, 1.4}) {
			for (double z = -half; z <= half; z += CELL) {
				if (!interior.inDoorway(z, 0)) {
					interior.mark(x, z);
				}
			}
		}
		return interior;
	}

	private static List<double[]> merge(List<double[]> spans) {
		spans.sort((a, b) -> Double.compare(a[0], b[0]));
		List<double[]> merged = new ArrayList<>();
		for (double[] span : spans) {
			double[] last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
			if (last != null && span[0] <= last[1] + 0.2) {
				last[1] = Math.max(last[1], span[1]);
			} else {
				merged.add(span.clone());
			}
		}
		// slivers are not doorways
		merged.removeIf(s -> s[1] - s[0] < 0.6);
		return merged;
	}

	private void fill(Vec a, Vec b, Vec c, double low, double high) {
		if (Math.max(a.y(), Math.max(b.y(), c.y())) < low || Math.min(a.y(), Math.min(b.y(), c.y())) > high) {
			return;
		}
		int steps = (int) Math.ceil(Math.max(a.distance(b), Math.max(a.distance(c), b.distance(c))) / CELL) + 1;
		steps = Math.min(steps, 600);
		for (int i = 0; i <= steps; i++) {
			for (int j = 0; j <= steps - i; j++) {
				Vec p = a.add(b.sub(a).scale((double) i / steps)).add(c.sub(a).scale((double) j / steps));
				if (p.y() >= low && p.y() <= high) {
					mark(p.x(), p.z());
				}
			}
		}
	}

	private void mark(double x, double z) {
		int i = (int) Math.round((x + HALF_WIDTH) / CELL);
		int j = (int) Math.round((z + halfLength) / CELL);
		if (i >= 0 && i < solid.length && j >= 0 && j < solid[0].length) {
			solid[i][j] = true;
		}
	}

	/** Whether z is in a doorway, 'margin' metres inside its frame. */
	public boolean inDoorway(double z, double margin) {
		return doors.stream().anyMatch(d -> z >= d[0] + margin && z <= d[1] - margin);
	}

	public List<double[]> doors() {
		return doors;
	}

	/** Whether a rider can be at (x, z); openPlus and openMinus are the doors on the +x and -x sides. */
	public boolean free(double x, double z, boolean openPlus, boolean openMinus) {
		if (Math.abs(x) > DOOR_PLANE && inDoorway(z, 0) && !(x > 0 ? openPlus : openMinus)) {
			return false;
		}
		// the gangway is open whatever the model shows there
		if (Math.abs(x) < 0.3 && Math.abs(z) > halfLength - 1.1) {
			return true;
		}
		int reach = (int) Math.round(BODY / CELL);
		int ci = (int) Math.round((x + HALF_WIDTH) / CELL);
		int cj = (int) Math.round((z + halfLength) / CELL);
		for (int i = ci - reach; i <= ci + reach; i++) {
			for (int j = cj - reach; j <= cj + reach; j++) {
				if (i >= 0 && i < solid.length && j >= 0 && j < solid[0].length && solid[i][j]
						&& (i - ci) * (i - ci) + (j - cj) * (j - cj) <= reach * reach) {
					return false;
				}
			}
		}
		return Math.abs(x) <= HALF_WIDTH - 0.1;
	}

	/** The free place nearest to (x, z), with the doors shut. */
	public double[] nearestFree(double x, double z) {
		for (double r = 0; r <= 4; r += 0.1) {
			for (int a = 0; a < 16; a++) {
				double nx = x + r * Math.cos(a * Math.PI / 8);
				double nz = z + r * Math.sin(a * Math.PI / 8);
				if (Math.abs(nx) < DOOR_PLANE && Math.abs(nz) < halfLength - 0.3 && free(nx, nz, false, false)) {
					return new double[] {nx, nz};
				}
			}
		}
		return new double[] {0, 0};
	}

	/**
	 * The height of the floor in the model: the highest level surface of any size along the aisle between 5 cm and
	 * 60 cm up (below that is the top of the underframe). NaN when the model shows none.
	 */
	static double floor(msr3.railmod.rtm.ModelData model) {
		java.util.Map<Integer, Double> area = new java.util.HashMap<>();
		for (var face : model.faces()) {
			var c = face.corners();
			if (Math.abs(face.normal().y()) < 0.95) {
				continue;
			}
			double x = 0, y = 0, z = 0;
			for (var p : c) {
				x += p.x();
				y += p.y();
				z += p.z();
			}
			x /= c.length;
			y /= c.length;
			z /= c.length;
			if (Math.abs(x) > 0.7 || Math.abs(z) > 7 || y < -0.5 || y > 0.6) {
				continue;
			}
			double size = 0;
			for (int i = 1; i + 1 < c.length; i++) {
				var u = c[i].sub(c[0]);
				var w = c[i + 1].sub(c[0]);
				size += Math.abs(u.x() * w.z() - u.z() * w.x()) / 2;
			}
			area.merge((int) Math.round(y * 100), size, Double::sum);
		}
		double largest = area.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
		return area.entrySet().stream().filter(e -> e.getKey() >= 5 && e.getValue() >= largest * 0.2)
				.mapToInt(java.util.Map.Entry::getKey).max().stream().mapToDouble(h -> h / 100.0).findAny().orElse(Double.NaN);
	}
}
