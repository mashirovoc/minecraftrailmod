package msr3.railmod.track;

/** Immutable 3D vector, independent of Minecraft so the track code can be unit tested. */
public record Vec(double x, double y, double z) {
	public Vec add(Vec o) {
		return new Vec(x + o.x, y + o.y, z + o.z);
	}

	public Vec sub(Vec o) {
		return new Vec(x - o.x, y - o.y, z - o.z);
	}

	public Vec scale(double k) {
		return new Vec(x * k, y * k, z * k);
	}

	public double dot(Vec o) {
		return x * o.x + y * o.y + z * o.z;
	}

	public double length() {
		return Math.sqrt(dot(this));
	}

	public double distance(Vec o) {
		return sub(o).length();
	}

	public Vec normalize() {
		double len = length();
		return len < 1e-9 ? new Vec(1, 0, 0) : scale(1 / len);
	}

	/** Horizontal unit vector to the side of this direction. */
	public Vec side() {
		return new Vec(-z, 0, x).normalize();
	}

	public Vec lerp(Vec o, double t) {
		return add(o.sub(this).scale(t));
	}

	/** Horizontal heading for a Minecraft yaw in degrees (0 = +Z, 90 = -X). */
	public static Vec fromYaw(double degrees) {
		double r = Math.toRadians(degrees);
		return new Vec(-Math.sin(r), 0, Math.cos(r));
	}
}
