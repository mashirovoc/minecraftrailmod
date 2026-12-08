package msr3.railmod.permission;

import me.lucko.fabric.api.permissions.v0.Permissions;
import msr3.railmod.RailMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Predicate;

/**
 * Permission nodes (SPEC §15). Without a permissions mod the role decides: track editing
 * needs a builder, everything else an admin.
 */
public final class RailPermissions {
	public static final String ADMIN = RailMod.MOD_ID + ".admin";
	public static final String TRACK_EDIT = RailMod.MOD_ID + ".track.edit";
	public static final String SCHEDULE_EDIT = RailMod.MOD_ID + ".schedule.edit";
	public static final String DEPOT_MANAGE = RailMod.MOD_ID + ".depot.manage";
	public static final String WEB_EDIT = RailMod.MOD_ID + ".web.edit";

	private RailPermissions() {
	}

	public static Role needed(String node) {
		return TRACK_EDIT.equals(node) ? Role.BUILDER : Role.ADMIN;
	}

	public static boolean can(ServerPlayer player, String node) {
		boolean byRole = Roles.of(player.server, player.getGameProfile()).atLeast(needed(node));
		return Permissions.check(player, node, byRole);
	}

	public static Predicate<CommandSourceStack> require(String node) {
		return source -> source.getPlayer() != null ? can(source.getPlayer(), node) : source.hasPermission(2);
	}
}
