package msr3.railmod.rtm;

import msr3.railmod.track.Vec;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads text-format Metasequoia (.mqo) models. RTM models use 100 units per metre. */
public final class MqoParser {
	private static final double SCALE = 0.01;
	private static final Pattern FACE = Pattern.compile("^(\\d+)\\s+V\\(([^)]*)\\)");
	private static final Pattern MATERIAL = Pattern.compile("\\bM\\((\\d+)\\)");
	private static final Pattern UV = Pattern.compile("\\bUV\\(([^)]*)\\)");

	private MqoParser() {
	}

	public static ModelData parse(String text) throws IOException {
		List<String> materials = new ArrayList<>();
		List<ModelData.Face> faces = new ArrayList<>();
		List<Vec> vertices = new ArrayList<>();
		String block = "";
		try {
			for (String raw : text.split("\n")) {
				String line = raw.strip();
				if (line.startsWith("Material ")) {
					block = "material";
				} else if (line.startsWith("Object ")) {
					vertices = new ArrayList<>();
				} else if (line.startsWith("vertex ")) {
					block = "vertex";
				} else if (line.startsWith("BVertex")) {
					throw new IOException("binary vertex blocks are not supported");
				} else if (line.startsWith("face ")) {
					block = "face";
				} else if (line.equals("}")) {
					block = "";
				} else if (block.equals("material") && line.startsWith("\"")) {
					materials.add(line.substring(1, line.indexOf('"', 1)));
				} else if (block.equals("vertex")) {
					String[] p = line.split("\\s+");
					vertices.add(new Vec(Double.parseDouble(p[0]) * SCALE, Double.parseDouble(p[1]) * SCALE,
							Double.parseDouble(p[2]) * SCALE));
				} else if (block.equals("face")) {
					face(line, materials, vertices, faces);
					if (faces.size() > ModelData.MAX_FACES) {
						throw new IOException("model has too many faces");
					}
				}
			}
		} catch (RuntimeException e) {
			throw new IOException("malformed mqo: " + e);
		}
		return new ModelData(List.copyOf(faces));
	}

	private static void face(String line, List<String> materials, List<Vec> vertices, List<ModelData.Face> faces) {
		Matcher face = FACE.matcher(line);
		if (!face.find()) {
			return;
		}
		int count = Integer.parseInt(face.group(1));
		if (count < 3 || count > 4) {
			return;
		}
		String[] indices = face.group(2).strip().split("\\s+");
		Vec[] corners = new Vec[count];
		for (int i = 0; i < count; i++) {
			corners[i] = vertices.get(Integer.parseInt(indices[i]));
		}
		float[] uv = new float[count * 2];
		Matcher uvs = UV.matcher(line);
		if (uvs.find()) {
			String[] values = uvs.group(1).strip().split("\\s+");
			for (int i = 0; i < uv.length && i < values.length; i++) {
				uv[i] = Float.parseFloat(values[i]);
			}
		}
		Matcher material = MATERIAL.matcher(line);
		int index = material.find() ? Integer.parseInt(material.group(1)) : -1;
		String name = index >= 0 && index < materials.size() ? materials.get(index) : "";
		// mqo faces wind clockwise seen from the front
		faces.add(new ModelData.Face(name, corners, uv, ModelData.normal(corners[0], corners[2], corners[1])));
	}
}
