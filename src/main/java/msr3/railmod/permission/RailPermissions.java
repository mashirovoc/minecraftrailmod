package msr3.railmod.permission;

import me.lucko.fabric.api.permissions.v0.Permissions;
import msr3.railmod.RailMod;
import net.minecraft.commands.CommandSourceStack;

import java.util.function.Predicate;

/** Permission nodes (SPEC §15). Without a permissions mod, op level 2 is required. */
public final class RailPermissions {
	public static final String ADMIN = RailMod.MOD_ID + ".admin";
	public static final String TRACK_EDIT = RailMod.MOD_ID + ".track.edit";
	public static final String SCHEDULE_EDIT = RailMod.MOD_ID + ".schedule.edit";
	public static final String DEPOT_MANAGE = RailMod.MOD_ID + ".depot.manage";
	public static final String WEB_EDIT = RailMod.MOD_ID + ".web.edit";

	private RailPermissions() {
	}

	public static Predicate<CommandSourceStack> require(String node) {
		return source -> Permissions.check(source, node, 2);
	}
}
