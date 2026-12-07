package msr3.railmod.track;

import msr3.railmod.RailMod;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Per-dimension rail network (SPEC §3.2). Call setDirty() after editing it. */
public final class NetworkData extends SavedData {
	private static final String NAME = RailMod.MOD_ID + "_network";
	/** 1: empty skeleton. 2: nodes, segments, speed markers. */
	public static final int DATA_VERSION = 2;
	private static final String VERSION_KEY = "railDataVersion";

	private static final SavedData.Factory<NetworkData> FACTORY =
			new SavedData.Factory<>(NetworkData::createNew, NetworkData::load, null);

	private final TrackNetwork network = new TrackNetwork();

	public TrackNetwork network() {
		return network;
	}

	private static NetworkData createNew() {
		NetworkData data = new NetworkData();
		data.setDirty();
		return data;
	}

	static NetworkData load(CompoundTag tag, HolderLookup.Provider registries) {
		int version = tag.getInt(VERSION_KEY);
		if (version < 1 || version > DATA_VERSION) {
			throw new IllegalStateException("Unsupported rail data version: " + version);
		}
		NetworkData data = new NetworkData();
		for (Tag entry : tag.getList("nodes", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			data.network.putNode(new TrackNode(t.getUUID("id"), getVec(t, "p"), getVec(t, "d")));
		}
		for (Tag entry : tag.getList("segments", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			data.network.putSegment(new TrackSegment(t.getUUID("id"),
					t.getUUID("a"), t.getInt("sideA"), t.getDouble("handleA"),
					t.getUUID("b"), t.getInt("sideB"), t.getDouble("handleB")));
		}
		for (Tag entry : tag.getList("speedMarkers", Tag.TAG_COMPOUND)) {
			CompoundTag t = (CompoundTag) entry;
			data.network.putMarker(new SpeedMarker(t.getUUID("id"), t.getUUID("segment"), t.getDouble("s"),
					MarkerDirection.valueOf(t.getString("direction")), t.getInt("kmh"),
					t.getUUID("creator"), t.getLong("createdAt"), t.getString("label")));
		}
		return data;
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		tag.putInt(VERSION_KEY, DATA_VERSION);
		ListTag nodes = new ListTag();
		for (TrackNode node : network.nodes()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", node.id());
			putVec(t, "p", node.position());
			putVec(t, "d", node.direction());
			nodes.add(t);
		}
		tag.put("nodes", nodes);
		ListTag segments = new ListTag();
		for (TrackSegment segment : network.segments()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", segment.id());
			t.putUUID("a", segment.a());
			t.putInt("sideA", segment.sideA());
			t.putDouble("handleA", segment.handleA());
			t.putUUID("b", segment.b());
			t.putInt("sideB", segment.sideB());
			t.putDouble("handleB", segment.handleB());
			segments.add(t);
		}
		tag.put("segments", segments);
		ListTag markers = new ListTag();
		for (SpeedMarker marker : network.markers()) {
			CompoundTag t = new CompoundTag();
			t.putUUID("id", marker.id());
			t.putUUID("segment", marker.segment());
			t.putDouble("s", marker.s());
			t.putString("direction", marker.direction().name());
			t.putInt("kmh", marker.kmh());
			t.putUUID("creator", marker.creator());
			t.putLong("createdAt", marker.createdAt());
			t.putString("label", marker.label());
			markers.add(t);
		}
		tag.put("speedMarkers", markers);
		return tag;
	}

	private static void putVec(CompoundTag tag, String key, Vec v) {
		tag.putDouble(key + "x", v.x());
		tag.putDouble(key + "y", v.y());
		tag.putDouble(key + "z", v.z());
	}

	private static Vec getVec(CompoundTag tag, String key) {
		return new Vec(tag.getDouble(key + "x"), tag.getDouble(key + "y"), tag.getDouble(key + "z"));
	}

	private static Path file(ServerLevel level) {
		return DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT))
				.resolve("data").resolve(NAME + ".dat");
	}

	/**
	 * Vanilla only logs a failed read and then creates fresh data, which would overwrite
	 * the old file. Refuse to continue instead (SPEC §17).
	 */
	public static NetworkData get(ServerLevel level) {
		Path file = file(level);
		boolean existed = Files.exists(file);

		NetworkData data = level.getDataStorage().get(FACTORY, NAME);
		if (data != null) {
			return data;
		}
		if (existed) {
			throw new IllegalStateException("Cannot read " + file + "; the file was left untouched");
		}
		return level.getDataStorage().computeIfAbsent(FACTORY, NAME);
	}

	/** Keeps a copy of the last file that loaded successfully. */
	public static void backup(ServerLevel level) {
		Path file = file(level);
		if (Files.exists(file)) {
			try {
				Files.copy(file, file.resolveSibling(NAME + ".dat.bak"), StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException e) {
				throw new UncheckedIOException("Cannot back up " + file, e);
			}
		}
	}
}
