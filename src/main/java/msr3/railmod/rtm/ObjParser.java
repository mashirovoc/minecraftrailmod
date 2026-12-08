package msr3.railmod.rtm;

import msr3.railmod.track.Vec;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Reads Wavefront .obj models, in metres. Polygons are split into triangles. */
public final class ObjParser {
	private ObjParser() {
	}

	public static ModelData parse(String text) throws IOException {
		List<Vec> vertices = new ArrayList<>();
		List<float[]> uvs = new ArrayList<>();
		List<ModelData.Face> faces = new ArrayList<>();
		String material = "";
		String object = "";
		try {
			for (String raw : text.split("\n")) {
				String[] p = raw.strip().split("\\s+");
				switch (p[0]) {
					case "v" -> vertices.add(new Vec(Double.parseDouble(p[1]), Double.parseDouble(p[2]),
							Double.parseDouble(p[3])));
					case "vt" -> uvs.add(new float[] {Float.parseFloat(p[1]), 1 - Float.parseFloat(p[2])});
					case "usemtl" -> material = p.length > 1 ? p[1] : "";
					case "o", "g" -> object = p.length > 1 ? p[1] : "";
					case "f" -> {
						for (int i = 2; i + 1 < p.length; i++) {
							faces.add(triangle(object, material, vertices, uvs, p[1], p[i], p[i + 1]));
						}
						if (faces.size() > ModelData.MAX_FACES) {
							throw new IOException("model has too many faces");
						}
					}
					default -> {
					}
				}
			}
		} catch (RuntimeException e) {
			throw new IOException("malformed obj: " + e);
		}
		return new ModelData(List.copyOf(faces));
	}

	private static ModelData.Face triangle(String object, String material, List<Vec> vertices, List<float[]> uvs, String... refs) {
		Vec[] corners = new Vec[3];
		float[] uv = new float[6];
		for (int i = 0; i < 3; i++) {
			String[] parts = refs[i].split("/");
			int v = Integer.parseInt(parts[0]);
			corners[i] = vertices.get(v > 0 ? v - 1 : vertices.size() + v);
			if (parts.length > 1 && !parts[1].isEmpty()) {
				int t = Integer.parseInt(parts[1]);
				float[] pair = uvs.get(t > 0 ? t - 1 : uvs.size() + t);
				uv[i * 2] = pair[0];
				uv[i * 2 + 1] = pair[1];
			}
		}
		return new ModelData.Face(object, material, corners, uv, ModelData.normal(corners[0], corners[1], corners[2]));
	}
}
