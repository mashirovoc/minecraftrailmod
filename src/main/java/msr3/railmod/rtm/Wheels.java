package msr3.railmod.rtm;

import msr3.railmod.track.Vec;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the wheels of a bogie model, which packs often store as one object: connected
 * pieces that are thin across the car and as long as they are tall.
 */
public final class Wheels {
	/** The axle position in the y-z plane, the radius, and the faces that turn. */
	public record Wheel(double y, double z, double radius, List<ModelData.Face> faces) {
	}

	private Wheels() {
	}

	public static List<Wheel> find(List<ModelData.Face> faces) {
		Map<Vec, Integer> ids = new HashMap<>();
		List<Integer> parent = new ArrayList<>();
		for (ModelData.Face face : faces) {
			int first = -1;
			for (Vec corner : face.corners()) {
				int id = ids.computeIfAbsent(corner, k -> {
					parent.add(parent.size());
					return parent.size() - 1;
				});
				if (first < 0) {
					first = id;
				} else {
					parent.set(root(parent, id), root(parent, first));
				}
			}
		}
		Map<Integer, List<ModelData.Face>> pieces = new HashMap<>();
		for (ModelData.Face face : faces) {
			pieces.computeIfAbsent(root(parent, ids.get(face.corners()[0])), k -> new ArrayList<>()).add(face);
		}
		// faces of one wheel are often not welded (tyre, disc): join pieces sharing an axle
		Map<String, double[]> boxes = new HashMap<>();
		Map<String, List<ModelData.Face>> wheels = new HashMap<>();
		for (List<ModelData.Face> piece : pieces.values()) {
			double[] b = bounds(piece);
			double height = b[3] - b[2];
			if (height < 0.5 || height > 1.3 || Math.abs(height - (b[5] - b[4])) > 0.05 || b[1] - b[0] > 0.3) {
				continue;
			}
			String axle = Math.round((b[2] + b[3]) * 5) + ":" + Math.round((b[4] + b[5]) * 5) + ":" + (b[0] + b[1] > 0);
			boxes.put(axle, b);
			wheels.computeIfAbsent(axle, k -> new ArrayList<>()).addAll(piece);
		}
		List<Wheel> result = new ArrayList<>();
		wheels.forEach((axle, list) -> {
			double[] b = boxes.get(axle);
			result.add(new Wheel((b[2] + b[3]) / 2, (b[4] + b[5]) / 2, (b[3] - b[2]) / 2, list));
		});
		return result;
	}

	private static double[] bounds(List<ModelData.Face> faces) {
		double[] b = {1e9, -1e9, 1e9, -1e9, 1e9, -1e9};
		for (ModelData.Face face : faces) {
			for (Vec c : face.corners()) {
				b[0] = Math.min(b[0], c.x());
				b[1] = Math.max(b[1], c.x());
				b[2] = Math.min(b[2], c.y());
				b[3] = Math.max(b[3], c.y());
				b[4] = Math.min(b[4], c.z());
				b[5] = Math.max(b[5], c.z());
			}
		}
		return b;
	}

	private static int root(List<Integer> parent, int i) {
		while (parent.get(i) != i) {
			parent.set(i, parent.get(parent.get(i)));
			i = parent.get(i);
		}
		return i;
	}
}
