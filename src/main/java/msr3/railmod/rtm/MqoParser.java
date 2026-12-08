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
		String object = "";
		// mirrored objects store one half; axis bits are 1 = x, 2 = y, 4 = z
		boolean mirrored = false;
		int axis = 1;
		try {
			for (String raw : text.split("\n")) {
				String line = raw.strip();
				if (line.startsWith("Material ")) {
					block = "material";
				} else if (line.startsWith("Object ")) {
					int quote = line.indexOf('"');
					object = quote < 0 ? "" : line.substring(quote + 1, line.lastIndexOf('"'));
					vertices = new ArrayList<>();
					mirrored = false;
					axis = 1;
				} else if (line.startsWith("mirror ")) {
					mirrored = !line.endsWith(" 0");
				} else if (line.startsWith("mirror_axis ")) {
					axis = Integer.parseInt(line.substring(12).strip());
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
					int before = faces.size();
					face(line, object, materials, vertices, faces);
					if (mirrored && faces.size() > before) {
						mirror(faces, faces.get(before), axis);
					}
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

	/** Adds the reflections of a face for every axis of the mirror. */
	private static void mirror(List<ModelData.Face> faces, ModelData.Face original, int axis) {
		List<ModelData.Face> copies = new ArrayList<>(List.of(original));
		for (int bit = 1; bit <= 4; bit <<= 1) {
			if ((axis & bit) == 0) {
				continue;
			}
			for (ModelData.Face face : List.copyOf(copies)) {
				Vec[] corners = new Vec[face.corners().length];
				for (int i = 0; i < corners.length; i++) {
					corners[i] = flip(face.corners()[i], bit);
				}
				// a reflection turns the winding round, so turn it back
				ModelData.Face copy = reversed(face.object(), face.material(), corners, face.uv(), flip(face.normal(), bit));
				copies.add(copy);
				faces.add(copy);
			}
		}
	}

	private static Vec flip(Vec v, int bit) {
		return new Vec(bit == 1 ? -v.x() : v.x(), bit == 2 ? -v.y() : v.y(), bit == 4 ? -v.z() : v.z());
	}

	private static void face(String line, String object, List<String> materials, List<Vec> vertices, List<ModelData.Face> faces) {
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
		// mqo faces wind clockwise seen from the front; ModelData wants them anticlockwise
		faces.add(reversed(object, name, corners, uv, ModelData.normal(corners[0], corners[2], corners[1])));
	}

	/** The face with its corners (and their texture points) taken the other way round. */
	private static ModelData.Face reversed(String object, String material, Vec[] corners, float[] uv, Vec normal) {
		int n = corners.length;
		Vec[] turned = new Vec[n];
		float[] points = new float[n * 2];
		for (int i = 0; i < n; i++) {
			int from = (n - i) % n;
			turned[i] = corners[from];
			points[i * 2] = uv[from * 2];
			points[i * 2 + 1] = uv[from * 2 + 1];
		}
		return new ModelData.Face(object, material, turned, points, normal);
	}
}
