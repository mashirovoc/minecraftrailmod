package msr3.railmod.track;

import msr3.railmod.RailMod;
import msr3.railmod.schedule.Line;
import msr3.railmod.schedule.ScheduleNbt;
import msr3.railmod.schedule.Service;
import msr3.railmod.vehicle.Formation;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Per-dimension rail network (SPEC §3.2). Call setDirty() after editing it. */
public final class NetworkData extends SavedData {
	private static final String NAME = RailMod.MOD_ID + "_network";
	/** 1: empty. 2: track and speed markers. 3: station and depot markers, formations. 4: lines and services. 5: signals. 6: route points. */
	public static final int DATA_VERSION = 6;
	private static final String VERSION_KEY = "railDataVersion";

	private static final SavedData.Factory<NetworkData> FACTORY =
			new SavedData.Factory<>(NetworkData::createNew, NetworkData::load, null);

	private final TrackNetwork network = new TrackNetwork();

	private final Map<UUID, Formation> formations = new LinkedHashMap<>();

	private final Map<UUID, Line> lines = new LinkedHashMap<>();
	private final Map<UUID, Service> services = new LinkedHashMap<>();

	public Map<UUID, Line> lines() {
		return lines;
	}

	public Map<UUID, Service> services() {
		return services;
	}

	public Map<UUID, Formation> formations() {
		return formations;
	}

	private long revision;

	/** Grows with every change, for caches. */
	public long revision() {
		return revision;
	}

	@Override
	public void setDirty() {
		revision++;
		super.setDirty();
	}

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
		NetworkNbt.read(tag, data.network, data.formations);
		for (Tag entry : tag.getList("lines", Tag.TAG_COMPOUND)) {
			Line line = ScheduleNbt.readLine((CompoundTag) entry);
			data.lines.put(line.id(), line);
		}
		for (Tag entry : tag.getList("services", Tag.TAG_COMPOUND)) {
			Service service = ScheduleNbt.readService((CompoundTag) entry);
			data.services.put(service.id(), service);
		}
		return data;
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		tag.putInt(VERSION_KEY, DATA_VERSION);
		NetworkNbt.write(tag, network, formations);
		ListTag lineList = new ListTag();
		lines.values().forEach(line -> lineList.add(ScheduleNbt.write(line)));
		tag.put("lines", lineList);
		ListTag serviceList = new ListTag();
		services.values().forEach(service -> serviceList.add(ScheduleNbt.write(service)));
		tag.put("services", serviceList);
		return tag;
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
		NetworkData data = level.getDataStorage().get(FACTORY, NAME);
		if (data != null) {
			return data;
		}
		// checked only after a failed lookup: this method runs every tick
		Path file = file(level);
		if (Files.exists(file)) {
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
