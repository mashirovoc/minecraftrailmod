package msr3.railmod.command;

import com.mojang.brigadier.CommandDispatcher;
import msr3.railmod.RailMod;
import msr3.railmod.net.RailNetworking;
import msr3.railmod.permission.RailPermissions;
import msr3.railmod.track.NetworkData;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

public final class RailCommand {
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

	private RailCommand() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("rail")
				.then(Commands.literal("reload")
						.requires(RailPermissions.require(RailPermissions.ADMIN))
						.executes(context -> reload(context.getSource())))
				.then(Commands.literal("debug")
						.requires(RailPermissions.require(RailPermissions.ADMIN))
						.then(Commands.literal("info")
								.executes(context -> info(context.getSource())))));
	}

	private static int reload(CommandSourceStack source) {
		try {
			RailMod.reloadConfig();
		} catch (IOException e) {
			RailMod.LOGGER.warn("Config reload failed", e);
			source.sendFailure(Component.translatable("msr3railmod.command.reload.failure", e.getMessage()));
			return 0;
		}
		source.getServer().getAllLevels().forEach(RailNetworking::syncAll);
		source.sendSuccess(() -> Component.translatable("msr3railmod.command.reload.success"), true);
		return 1;
	}

	private static int info(CommandSourceStack source) {
		NetworkData.get(source.getLevel());
		String now = ZonedDateTime.now(RailMod.config().zone()).format(TIME);
		source.sendSuccess(() -> Component.translatable("msr3railmod.command.info",
				NetworkData.DATA_VERSION, now, RailMod.config().timezone), false);
		return 1;
	}
}
