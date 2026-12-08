package msr3.railmod.rtm;

import msr3.railmod.track.Vec;

import java.util.List;

/** A parsed model: faces in metres, grouped by material name. */
public record ModelData(List<Face> faces) {
	/** Three or four corners; uv holds one pair per corner with v running downwards. */
	public record Face(String object, String material, Vec[] corners, float[] uv, Vec normal) {
	}

	static final int MAX_FACES = 300_000;

	static Vec normal(Vec a, Vec b, Vec c) {
		Vec u = b.sub(a);
		Vec v = c.sub(a);
		return new Vec(u.y() * v.z() - u.z() * v.y(), u.z() * v.x() - u.x() * v.z(), u.x() * v.y() - u.y() * v.x())
				.normalize();
	}
}
