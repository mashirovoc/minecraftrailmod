package msr3.railmod.people;

import msr3.railmod.RailMod;
import msr3.railmod.track.Vec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.UUID;

/** The walking lines of one dimension. */
public final class WalkData extends SavedData {
	private static final SavedData.Factory<WalkData> FACTORY = new SavedData.Factory<>(WalkData::new, WalkData::load, null);
	private final WalkGraph graph = new WalkGraph();

	public WalkGraph graph() {
		return graph;
	}

	public static WalkData get(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(FACTORY, RailMod.MOD_ID + "_walk");
	}

	private static WalkData load(CompoundTag tag, HolderLookup.Provider registries) {
		WalkData data = new WalkData();
		for (Tag entry : tag.getList("nodes", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			data.graph.put(new WalkGraph.Node(t.getUUID("id"), new Vec(t.getDouble("x"), t.getDouble("y"), t.getDouble("z")),
					WalkGraph.Kind.valueOf(t.getString("kind")), t.getInt("rate")));
		}
		for (Tag entry : tag.getList("edges", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			data.graph.join(t.getUUID("a"), t.getUUID("b"));
		}
		return data;
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		ListTag nodes = new ListTag();
		ListTag edges = new ListTag();
		for (WalkGraph.Node node : graph.nodes().values()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", node.id());
			t.putDouble("x", node.position().x());
			t.putDouble("y", node.position().y());
			t.putDouble("z", node.position().z());
			t.putString("kind", node.kind().name());
			t.putInt("rate", node.rate());
			nodes.add(t);
			for (UUID other : graph.next(node.id())) {
				if (node.id().compareTo(other) < 0) {
					CompoundTag e = new CompoundTag();
					e.putUUID("a", node.id());
					e.putUUID("b", other);
					edges.add(e);
				}
			}
		}
		tag.put("nodes", nodes);
		tag.put("edges", edges);
		return tag;
	}
}
