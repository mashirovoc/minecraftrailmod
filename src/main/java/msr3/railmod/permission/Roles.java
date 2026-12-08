package msr3.railmod.permission;

import com.mojang.authlib.GameProfile;
import msr3.railmod.RailMod;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Who has been made a builder, saved with the world. */
public final class Roles extends SavedData {
	private static final String NAME = RailMod.MOD_ID + "_roles";
	private static final SavedData.Factory<Roles> FACTORY = new SavedData.Factory<>(Roles::new, Roles::load, null);

	private final Set<UUID> builders = new HashSet<>();

	private static Roles load(CompoundTag tag, HolderLookup.Provider registries) {
		Roles roles = new Roles();
		CompoundTag list = tag.getCompound("builders");
		list.getAllKeys().forEach(key -> roles.builders.add(UUID.fromString(key)));
		return roles;
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		CompoundTag list = new CompoundTag();
		builders.forEach(id -> list.putBoolean(id.toString(), true));
		tag.put("builders", list);
		return tag;
	}

	private static Roles get(MinecraftServer server) {
		return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
	}

	public static Role of(MinecraftServer server, GameProfile profile) {
		if (server.getPlayerList().isOp(profile) || server.isSingleplayerOwner(profile)) {
			return Role.ADMIN;
		}
		return get(server).builders.contains(profile.getId()) ? Role.BUILDER : Role.VISITOR;
	}

	public static void setBuilder(MinecraftServer server, UUID player, boolean builder) {
		Roles roles = get(server);
		if (builder ? roles.builders.add(player) : roles.builders.remove(player)) {
			roles.setDirty();
		}
	}
}
