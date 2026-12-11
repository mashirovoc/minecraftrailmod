package msr3.railmod.command;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import msr3.railmod.permission.Roles;
import net.minecraft.commands.arguments.GameProfileArgument;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import msr3.railmod.RailMod;
import msr3.railmod.net.RailNetworking;
import msr3.railmod.net.ReloadPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import msr3.railmod.permission.RailPermissions;
import msr3.railmod.sim.Demo;
import msr3.railmod.sim.Train;
import msr3.railmod.sim.TrainManager;
import msr3.railmod.track.NetworkData;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import msr3.railmod.web.WebServer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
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
				.then(Commands.literal("train")
						.requires(RailPermissions.require(RailPermissions.DEPOT_MANAGE))
						.then(Commands.literal("list").executes(context -> trains(context.getSource())))
						.then(Commands.literal("stop")
								.then(Commands.argument("name", StringArgumentType.greedyString())
										.executes(context -> stop(context.getSource(),
												StringArgumentType.getString(context, "name"))))))
				.then(Commands.literal("web")
						.executes(context -> webCode(context.getSource()))
						.then(Commands.literal("logout").executes(context -> revoke(context.getSource(),
								List.of(context.getSource().getPlayerOrException().getGameProfile()))))
						.then(Commands.literal("revoke")
								.requires(RailPermissions.require(RailPermissions.ADMIN))
								.then(Commands.argument("player", GameProfileArgument.gameProfile())
										.executes(context -> revoke(context.getSource(),
												GameProfileArgument.getGameProfiles(context, "player"))))))
				.then(Commands.literal("fare")
						.executes(context -> showFare(context.getSource()))
						.then(Commands.literal("set")
								.requires(RailPermissions.require(RailPermissions.ADMIN))
								.then(Commands.argument("first", IntegerArgumentType.integer(0, 100000))
										.then(Commands.argument("step", IntegerArgumentType.integer(0, 100000))
												.then(Commands.argument("metres", IntegerArgumentType.integer(1, 1000000))
														.executes(context -> setFare(context.getSource(),
																IntegerArgumentType.getInteger(context, "first"),
																IntegerArgumentType.getInteger(context, "step"),
																IntegerArgumentType.getInteger(context, "metres"))))))))
				.then(Commands.literal("role")
						.executes(context -> {
							var player = context.getSource().getPlayerOrException();
							showRole(context.getSource(), player.getGameProfile());
							return 1;
						})
						.then(Commands.argument("player", GameProfileArgument.gameProfile())
								.requires(RailPermissions.require(RailPermissions.ADMIN))
								.then(Commands.literal("builder").executes(context -> setRole(context, true)))
								.then(Commands.literal("visitor").executes(context -> setRole(context, false)))))
				.then(Commands.literal("demo")
						.requires(RailPermissions.require(RailPermissions.ADMIN))
						.then(Commands.literal("keikyu").executes(context -> {
							Demo.keikyu(context.getSource().getPlayerOrException());
							return 1;
						}))
						.then(Commands.literal("shinmachi").executes(context -> {
							Demo.shinmachi(context.getSource().getPlayerOrException());
							return 1;
						}))
						.then(Commands.literal("keisei").executes(context -> {
							Demo.keisei(context.getSource().getPlayerOrException());
							return 1;
						}))
						.executes(context -> {
							Demo.start(context.getSource().getPlayerOrException());
							return 1;
						}))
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
		RailMod.loadPacks();
		WebServer.forgetModels();
		source.getServer().getPlayerList().getPlayers()
				.forEach(player -> ServerPlayNetworking.send(player, new ReloadPayload()));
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

	private static int trains(CommandSourceStack source) {
		var trains = TrainManager.trains(source.getLevel());
		source.sendSuccess(() -> Component.translatable("msr3railmod.command.train.count", trains.size()), false);
		for (Train train : trains) {
			source.sendSuccess(() -> Component.literal("- " + train.formation().name() + " " + train.phase()
					+ " " + Math.round(train.speed() * 3.6) + " km/h +" + Math.round(train.delay()) + "s"), false);
		}
		return trains.size();
	}

	private static int stop(CommandSourceStack source, String name) {
		for (Train train : TrainManager.trains(source.getLevel())) {
			if (train.formation().name().equals(name)) {
				train.halt();
				source.sendSuccess(() -> Component.translatable("msr3railmod.command.train.stopped", name), true);
				return 1;
			}
		}
		source.sendFailure(Component.translatable("msr3railmod.depot.error.no_formation"));
		return 0;
	}

	private static void showRole(CommandSourceStack source, GameProfile profile) {
		var role = Roles.of(source.getServer(), profile);
		source.sendSuccess(() -> Component.translatable("msr3railmod.role.is", profile.getName(),
				Component.translatable("msr3railmod.role." + role.name().toLowerCase(java.util.Locale.ROOT))), false);
	}

	private static int setRole(CommandContext<CommandSourceStack> context, boolean builder)
			throws CommandSyntaxException {
		for (GameProfile profile : GameProfileArgument.getGameProfiles(context, "player")) {
			Roles.setBuilder(context.getSource().getServer(), profile.getId(), builder);
			showRole(context.getSource(), profile);
		}
		return 1;
	}

	/** Gives the player their own one-time web login code, with a link that logs in directly. */
	private static int webCode(CommandSourceStack source) throws CommandSyntaxException {
		var player = source.getPlayerOrException();
		String url = WebServer.url();
		if (url == null) {
			source.sendFailure(Component.translatable("msr3railmod.web.off"));
			return 0;
		}
		String name = player.getGameProfile().getName();
		String code = WebServer.AUTH.issue(player.getUUID(), name);
		String link = url + "#login=" + java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8)
				+ ":" + code;
		source.sendSuccess(() -> Component.translatable("msr3railmod.web.code", name, code), false);
		source.sendSuccess(() -> Component.translatable("msr3railmod.web.open", url)
				.withStyle(style -> style.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, link))
						.withUnderlined(true).withColor(0x55CCFF)), false);
		return 1;
	}

	/** Ends the web sessions of the players, e.g. after a lost phone or a shared screen. */
	private static int revoke(CommandSourceStack source, Collection<GameProfile> players) {
		for (GameProfile profile : players) {
			int ended = WebServer.AUTH.revoke(profile.getId());
			source.sendSuccess(() -> Component.translatable("msr3railmod.web.revoked", profile.getName(), ended), false);
		}
		return 1;
	}

	private static int showFare(CommandSourceStack source) {
		var fare = RailMod.config().fare;
		source.sendSuccess(() -> Component.translatable("msr3railmod.fare.is", fare.firstFare, fare.stepMeters,
				fare.stepYen), false);
		return 1;
	}

	/** Changes the fare and writes it to the config file. */
	private static int setFare(CommandSourceStack source, int first, int step, int metres) {
		var fare = RailMod.config().fare;
		fare.firstFare = first;
		fare.stepYen = step;
		fare.stepMeters = metres;
		try {
			RailMod.config().save(RailMod.configFile());
		} catch (IOException e) {
			RailMod.LOGGER.warn("Cannot save the config", e);
		}
		return showFare(source);
	}
}
