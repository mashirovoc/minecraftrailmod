package msr3.railmod;

import msr3.railmod.command.RailCommand;
import msr3.railmod.config.RailConfig;
import msr3.railmod.fare.FareBlocks;
import msr3.railmod.fare.FareItems;
import msr3.railmod.fare.Shop;
import msr3.railmod.item.RailItems;
import msr3.railmod.net.RailNetworking;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.sim.Daylight;
import msr3.railmod.sim.Demo;
import msr3.railmod.web.WebServer;
import msr3.railmod.sim.ScheduleRunner;
import msr3.railmod.sim.TrainManager;
import msr3.railmod.track.NetworkData;
import msr3.railmod.vehicle.RailEntities;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

public final class RailMod implements ModInitializer {
	public static final String MOD_ID = "msr3railmod";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static volatile RailConfig config;

	public static RailConfig config() {
		return config;
	}

	/** Vehicle packs live in config/msr3railmod/rtm-packs (SPEC §10.2). */
	public static void loadPacks() {
		msr3.railmod.sound.SoundPacks.load(FabricLoader.getInstance().getConfigDir().resolve(MOD_ID).resolve("sound-packs"));
		msr3.railmod.vehicle.CarEntity.forgetInteriors();
		msr3.railmod.road.RoadPacks.load(FabricLoader.getInstance().getConfigDir().resolve(MOD_ID).resolve("road-packs"));
		RtmPacks.load(FabricLoader.getInstance().getConfigDir().resolve(MOD_ID).resolve("rtm-packs"));
	}

	/** Keeps the current config if the file cannot be read or is invalid. */
	public static Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve(MOD_ID).resolve("config.json");
	}

	public static void reloadConfig() throws IOException {
		Path file = configFile();
		config = RailConfig.load(file);
	}

	@Override
	public void onInitialize() {
		try {
			reloadConfig();
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot load " + MOD_ID + " config", e);
		}

		loadPacks();
		RailEntities.register();
		TrainManager.register();
		ScheduleRunner.register();
		Daylight.register();
		Demo.register();
		WebServer.register();
		RailItems.register();
		FareItems.register();
		FareBlocks.register();
		Shop.register();
		msr3.railmod.station.StationBlocks.register();
		msr3.railmod.sound.Speakers.register();
		msr3.railmod.build.Building.register();
		msr3.railmod.road.Roads.register();
		msr3.railmod.people.People.register();
		msr3.railmod.lift.Lifts.register();
		msr3.railmod.signal.SignalBlocks.register();
		msr3.railmod.vehicle.Walking.register();
		RailNetworking.register();
		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> RailCommand.register(dispatcher));

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			for (ServerLevel level : server.getAllLevels()) {
				NetworkData.get(level);
				NetworkData.backup(level);
			}
		});
	}
}
