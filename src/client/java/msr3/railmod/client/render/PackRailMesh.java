package msr3.railmod.client.render;

import msr3.railmod.RailMod;
import msr3.railmod.rtm.ModelData;
import msr3.railmod.rtm.MqoParser;
import msr3.railmod.rtm.ObjParser;
import msr3.railmod.rtm.PackFiles;
import msr3.railmod.rtm.RtmRail;
import msr3.railmod.rtm.ScriptHost;
import msr3.railmod.track.TrackCurve;
import msr3.railmod.track.Vec;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Track drawn with a pack rail: the model's pieces are repeated every 0.625 m, bent to
 * the curve, and the rail's script picks the objects of each piece.
 */
final class PackRailMesh {
	private static final double PIECE = 0.625;
	private static final double CHUNK = 32;

	/** The parsed model and, for 16 successive pieces, which objects to use. */
	private record Model(ResourceLocation texture, List<List<ModelData.Face>> pattern) {
	}

	record Quad(Vec[] corners, float[] uv, Vec normal, BlockPos light) {
	}

	record Chunk(AABB bounds, List<Quad> quads) {
	}

	private static final Map<RtmRail, Optional<Model>> MODELS = new HashMap<>();

	final ResourceLocation texture;
	final List<Chunk> chunks = new ArrayList<>();

	private PackRailMesh(ResourceLocation texture) {
		this.texture = texture;
	}

	static void clear() {
		MODELS.clear();
	}

	/** Null if the rail cannot be loaded; the built-in rail is drawn then. */
	static PackRailMesh of(TrackCurve curve, RtmRail rail) {
		Model model = MODELS.computeIfAbsent(rail, PackRailMesh::load).orElse(null);
		if (model == null) {
			return null;
		}
		PackRailMesh mesh = new PackRailMesh(model.texture());
		int pieces = Math.max(1, (int) Math.round(curve.length() / PIECE));
		double step = curve.length() / pieces;
		List<Quad> quads = new ArrayList<>();
		AABB bounds = null;
		for (int i = 0; i < pieces; i++) {
			double s = (i + 0.5) * step;
			Vec origin = curve.position(s);
			Vec forward = curve.tangent(s);
			// +x of a model is the left side when looking along +z
			Vec left = forward.side().scale(-1);
			Vec up = new Vec(-forward.x() * forward.y(), 1 - forward.y() * forward.y(), -forward.z() * forward.y())
					.normalize();
			BlockPos light = BlockPos.containing(origin.x(), origin.y() + 0.5, origin.z());
			double stretch = step / PIECE;
			for (ModelData.Face face : model.pattern().get(i % 16)) {
				Vec[] corners = new Vec[face.corners().length];
				for (int c = 0; c < corners.length; c++) {
					Vec p = face.corners()[c];
					corners[c] = origin.add(left.scale(p.x())).add(up.scale(p.y())).add(forward.scale(p.z() * stretch));
				}
				Vec n = face.normal();
				quads.add(new Quad(corners, face.uv(), left.scale(n.x()).add(up.scale(n.y())).add(forward.scale(n.z())),
						light));
			}
			AABB piece = new AABB(origin.x() - 3.6, origin.y() - 1.1, origin.z() - 3.6,
					origin.x() + 3.6, origin.y() + 0.5, origin.z() + 3.6);
			bounds = bounds == null ? piece : bounds.minmax(piece);
			if (i == pieces - 1 || (int) (i * step / CHUNK) != (int) ((i + 1) * step / CHUNK)) {
				mesh.chunks.add(new Chunk(bounds, quads));
				quads = new ArrayList<>();
				bounds = null;
			}
		}
		return mesh;
	}

	private static Optional<Model> load(RtmRail rail) {
		try {
			String file = rail.model().modelFile();
			String text = PackFiles.text(PackFiles.read(rail.pack(), file));
			ModelData data = file.toLowerCase().endsWith(".obj") ? ObjParser.parse(text) : MqoParser.parse(text);
			Map<String, List<ModelData.Face>> objects = new LinkedHashMap<>();
			data.faces().forEach(f -> objects.computeIfAbsent(f.object(), o -> new ArrayList<>()).add(f));

			ScriptHost script = rail.renderScript().isEmpty() ? null
					: new ScriptHost(PackFiles.text(PackFiles.read(rail.pack(), rail.renderScript())));
			List<List<ModelData.Face>> pattern = new ArrayList<>();
			for (int position = 0; position < 16; position++) {
				List<String> names = script == null ? null : script.railObjects(List.copyOf(objects.keySet()), position);
				if (names == null) {
					// no usable script: everything except the moving parts of switches
					names = objects.keySet().stream()
							.filter(n -> !Set.of("L0", "L1", "R0", "R1").contains(n) && !n.contains("point")).toList();
				}
				pattern.add(names.stream().flatMap(n -> objects.get(n).stream()).toList());
			}
			var texture = rail.model().textures().values().iterator().next();
			return Optional.of(new Model(PackModels.texture(rail.pack(), texture.file(), 0, 255), pattern));
		} catch (IOException | RuntimeException e) {
			RailMod.LOGGER.warn("Cannot load rail {}: {}", rail.id(), e.toString());
			return Optional.empty();
		}
	}
}
