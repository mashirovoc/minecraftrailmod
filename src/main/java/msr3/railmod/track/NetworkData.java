package msr3.railmod.track;

import msr3.railmod.RailMod;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Per-dimension rail network (SPEC §3.2). Empty until Phase 1. */
public final class NetworkData extends SavedData {
	private static final String NAME = RailMod.MOD_ID + "_network";
	public static final int DATA_VERSION = 1;
	private static final String VERSION_KEY = "railDataVersion";

	private static final SavedData.Factory<NetworkData> FACTORY =
			new SavedData.Factory<>(NetworkData::createNew, NetworkData::load, null);

	private static NetworkData createNew() {
		NetworkData data = new NetworkData();
		data.setDirty();
		return data;
	}

	private static NetworkData load(CompoundTag tag, HolderLookup.Provider registries) {
		int version = tag.getInt(VERSION_KEY);
		if (version < 1 || version > DATA_VERSION) {
			throw new IllegalStateException("Unsupported rail data version: " + version);
		}
		return new NetworkData();
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		tag.putInt(VERSION_KEY, DATA_VERSION);
		return tag;
	}

	/**
	 * Vanilla only logs a failed read and then creates fresh data, which would overwrite
	 * the old file. Refuse to continue instead (SPEC §17), and keep a backup of the last
	 * file that loaded.
	 */
	public static NetworkData get(ServerLevel level) {
		Path file = DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT))
				.resolve("data").resolve(NAME + ".dat");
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

	public static void backup(ServerLevel level) {
		Path file = DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT))
				.resolve("data").resolve(NAME + ".dat");
		if (Files.exists(file)) {
			try {
				Files.copy(file, file.resolveSibling(NAME + ".dat.bak"), StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException e) {
				throw new UncheckedIOException("Cannot back up " + file, e);
			}
		}
	}
}
