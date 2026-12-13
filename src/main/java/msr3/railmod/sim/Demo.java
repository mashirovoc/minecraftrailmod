package msr3.railmod.sim;

import msr3.railmod.RailMod;
import msr3.railmod.net.DriveInputPayload;
import msr3.railmod.net.RailNetworking;
import msr3.railmod.fare.MachineEntity;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.station.StationBlocks;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import msr3.railmod.schedule.ServiceTime;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import msr3.railmod.track.Anchor;
import msr3.railmod.track.DepotMarker;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.MarkerDirection;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.RailStyle;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.SpeedMarker;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.TrackException;
import msr3.railmod.track.TrackLimits;
import msr3.railmod.track.TrackNetwork;
import msr3.railmod.track.TrackSegment;
import msr3.railmod.track.Vec;
import msr3.railmod.vehicle.CarEntity;
import msr3.railmod.vehicle.Formation;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * "Just let me drive": lays a line with three stations, puts a train at the first one
 * and seats the player in its cab. Run by "gradlew runDemo", or automatically when the game
 * is started with -Dmsr3.demo=true.
 */
public final class Demo {
	private static final String NAME = "デモ";
	private static UUID pending;
	private static int waited;

	private Demo() {
	}

	public static void register() {
		String demo = System.getProperty("msr3.demo", "");
		if (demo.equals("true") || demo.equals("keikyu") || demo.equals("keisei") || demo.equals("shinmachi") || demo.equals("honsen")) {
			ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(() -> {
				if (demo.equals("keisei")) {
					keisei(handler.getPlayer());
				} else if (demo.equals("keikyu")) {
					keikyu(handler.getPlayer());
				} else if (demo.equals("honsen")) {
					honsen(handler.getPlayer());
				} else if (demo.equals("shinmachi")) {
					shinmachi(handler.getPlayer());
				} else {
					start(handler.getPlayer());
				}
			}));
		}
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (pending != null) {
				ServerPlayer player = server.getPlayerList().getPlayer(pending);
				if (player == null || board(player) || ++waited > 600) {
					pending = null;
				}
			}
		});
	}

	public static void start(ServerPlayer player) {
		ServerLevel level = player.serverLevel();
		NetworkData data = NetworkData.get(level);
		if (data.network().segments().isEmpty()) {
			try {
				build(data, player);
			} catch (TrackException e) {
				RailMod.LOGGER.error("Demo track could not be laid", e);
				return;
			}
		}
		List<UUID> stations = data.network().markers().stream()
				.filter(StationMarker.class::isInstance).map(StationMarker.class::cast)
				.sorted((a, b) -> a.platform().compareTo(b.platform())).map(StationMarker::id).toList();
		Formation formation = data.formations().values().stream().filter(f -> f.name().equals(NAME))
				.findFirst().orElse(null);
		if (formation == null || stations.size() < 3) {
			player.sendSystemMessage(Component.literal("このワールドには別の線路があります。新しいワールドで使ってください"));
			return;
		}
		TrainManager.recall(level, formation.id());

		List<Train.Call> calls = new ArrayList<>(stations.stream().map(Train.Call::at).toList());
		calls.add(Train.Call.at(formation.depot()));
		Train train = Train.dispatch(data.network(), formation, calls, TrainManager.settings());
		if (train == null) {
			RailMod.LOGGER.error("Demo train has no route");
			return;
		}
		// skip the run from the depot: start already standing at the first station
		double now = TrainManager.now();
		for (int i = 0; i < 600 && train.reached() == 0; i++) {
			train.fastForward(data.network(), now + i, now + i + 1);
		}
		TrainManager.add(level, train);
		RailNetworking.sync(player);

		StationMarker first = (StationMarker) data.network().marker(stations.get(0));
		Vec at = data.network().curve(first.segment()).position(first.s());
		player.setGameMode(GameType.CREATIVE);
		player.teleportTo(at.x(), at.y() + 1, at.z() + 5);
		player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, -1, 0, false, false));
		pending = player.getUUID();
		waited = 0;
	}

	/**
	 * The Keikyu demo: lays the line once, then writes its timetable around the present
	 * time, so the trains are already out and running. Opened by "gradlew runKeikyu".
	 */
	public static void keikyu(ServerPlayer player) {
		ServerLevel level = player.serverLevel();
		NetworkData data = NetworkData.get(level);
		if (data.network().segments().isEmpty()) {
			// the player arrives on the platform at Shinagawa
			int x = player.getBlockX() - 90;
			int y = player.getBlockY();
			int z = player.getBlockZ() - 8;
			try {
				KeikyuLayout.build(data.network(), data.formations(), data.lines(), data.services(),
						new Vec(x, y, z + 0.5), player.getUUID(),
						RtmPacks.rails().containsKey("baru1435mm") ? "baru1435mm" : RailStyle.STANDARD,
						RtmPacks.vehicles().containsKey(KeikyuLayout.TRAINS.get(0).head()));
			} catch (TrackException e) {
				RailMod.LOGGER.error("Keikyu demo track could not be laid", e);
				return;
			}
			for (KeikyuLayout.Platform p : KeikyuLayout.PLATFORMS) {
				platform(level, p, x, y, z);
			}
			guardThroughTracks(level, x, y, z);
			placeHeads(level, data, x, y, z, KeikyuLayout.PLATFORMS);
			data.setDirty();
		}
		StationMarker home = data.network().markers().stream()
				.filter(StationMarker.class::isInstance).map(StationMarker.class::cast)
				.filter(s -> s.station().equals("品川") && s.platform().equals("1")
						&& s.direction() == MarkerDirection.FORWARD)
				.findFirst().orElse(null);
		if (home == null || data.lines().values().stream().noneMatch(l -> l.name().equals("京急線"))) {
			player.sendSystemMessage(Component.literal("このワールドには別の線路があります。新しいワールドで使ってください"));
			return;
		}
		data.formations().keySet().forEach(id -> TrainManager.recall(level, id));
		ServiceTime clock = TrainManager.clock();
		// started 40 minutes ago: the schedule runner puts every train where it would be now
		int first = (int) clock.at(Instant.now()).seconds() - 2400;
		KeikyuLayout.timetable(data.network(), data.formations(), data.services(), first, first + 10 * 3600,
				ScheduleRunner.calculation());
		// nothing outside the service day
		data.services().replaceAll((id, service) -> service.withDepartures(service.departures().stream()
				.filter(d -> clock.normalize(d.time()) == d.time()).toList()));
		data.setDirty();
		RailNetworking.sync(player);

		// the origin of the line, found from the platform: its front is 130 m east of it
		Vec front = data.network().curve(home.segment()).position(home.s());
		double x = front.x() - 130;
		double y = front.y() + 1;
		double z = front.z();
		allowCommands(player);
		player.setGameMode(GameType.CREATIVE);
		player.teleportTo(level, x + 90, y, z + 8, Set.of(), -90, 10, true);
		player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, -1, 0, false, false));
		player.sendSystemMessage(Component.literal(
				"【京急デモ】普通は10分間隔、快特は20分間隔。横浜で普通が快特を待ちます。車両を右クリックで乗車"));
		var links = Component.literal("駅へ移動(クリック): ");
		for (var place : List.of(new Object[] {"[品川]", 90.0, 8.0}, new Object[] {"[横浜]", 3110.0, -4.0},
				new Object[] {"[三崎口]", KeikyuLayout.END - 90.0, 8.0})) {
			String command = String.format(java.util.Locale.ROOT, "/tp @s %.1f %.1f %.1f",
					x + (double) place[1], y, z + (double) place[2]);
			links.append(Component.literal((String) place[0] + " ").withStyle(style -> style
					.withColor(ChatFormatting.AQUA)
					.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))));
		}
		player.sendSystemMessage(links);
		player.sendSystemMessage(Component.literal("Webマップ: http://127.0.0.1:" + RailMod.config().web.port
				+ "  編集画面のログインは /rail web  /  ダイヤは起動のたびに今の時刻から作り直されます(デバッグ用)"));
		RailMod.LOGGER.info("Keikyu demo ready");
	}

	/**
	 * The Shinagawa - Yokohama demo (see ShinmachiLayout): lays the line and fits out the stations once, then
	 * writes its timetable around the present time. Opened by "gradlew runShinmachi".
	 */
	public static void shinmachi(ServerPlayer player) {
		ServerLevel level = player.serverLevel();
		NetworkData data = NetworkData.get(level);
		ServiceTime clock = TrainManager.clock();
		boolean fresh = data.network().segments().isEmpty();
		int x = player.getBlockX();
		int y = player.getBlockY();
		int z = player.getBlockZ() - 8;
		if (fresh) {
			try {
				ShinmachiLayout.build(data.network(), data.formations(), data.lines(), data.services(),
						new Vec(x, y, z + 0.5), player.getUUID(),
						RtmPacks.rails().containsKey("baru1435mm") ? "baru1435mm" : RailStyle.STANDARD,
						ShinmachiLayout.GROUPS.stream().allMatch(g -> RtmPacks.vehicles().keySet().containsAll(g.models())));
			} catch (TrackException e) {
				RailMod.LOGGER.error("Shinmachi demo track could not be laid", e);
				return;
			}
		}
		StationMarker home = data.network().markers().stream()
				.filter(StationMarker.class::isInstance).map(StationMarker.class::cast)
				.filter(s -> s.station().equals("品川") && s.platform().equals("1")).findFirst().orElse(null);
		if (home == null || data.lines().values().stream().noneMatch(l -> l.name().equals("京急本線"))) {
			player.sendSystemMessage(Component.literal("このワールドには別の線路があります。新しいワールドで使ってください"));
			return;
		}
		if (data.services().values().stream().noneMatch(sv -> sv.name().equals(ShinmachiLayout.SET_BACK))) {
			player.sendSystemMessage(Component.literal("このワールドは古い京急デモです(増結編成のルートがありません)。ワールドを作り直してください"));
			return;
		}
		ShinmachiLayout.mergeTerminalMarkers(data.network(), data.services());
		ShinmachiLayout.addMiddleMarkers(data.network(), data.services());
		ShinmachiLayout.markSetsDeadhead(data.services());
		// this is the debugging world, opened by "gradlew runShinmachi": its timetable is made again at every start, from
		// the present time (40 minutes ago, for 10 hours), so that the trains are running at once. In ordinary use a
		// timetable is made once and kept: it runs by the real clock, every day.
		data.formations().keySet().forEach(id -> TrainManager.recall(level, id));
		ShinmachiLayout.refitCars(data.formations(), ShinmachiLayout.GROUPS.stream().allMatch(g -> RtmPacks.vehicles().keySet().containsAll(g.models())));
		int first = (int) clock.at(Instant.now()).seconds() - 2400;
		ShinmachiLayout.timetable(data.network(), data.formations(), data.services(), first, first + 10 * 3600,
				ScheduleRunner.calculation());
		data.services().replaceAll((id, service) -> service.withDepartures(service.departures().stream()
				.filter(d -> clock.normalize(d.time()) == d.time()).toList()));
		if (fresh) {
			ShinmachiStations.build(level, x, y, z);
			placeHeads(level, data, x, y, z, ShinmachiLayout.PLATFORMS);
		}
		data.setDirty();
		RailNetworking.sync(player);

		// the origin of the line: Shinagawa's markers lie either side of it
		Vec sum = new Vec(0, 0, 0);
		int n = 0;
		for (var marker : data.network().markers()) {
			if (marker instanceof StationMarker s && s.station().equals("品川") && s.platform().equals("1")) {
				sum = sum.add(data.network().curve(s.segment()).position(s.s()));
				n++;
			}
		}
		double ox = sum.x() / n;
		double oy = sum.y() / n + 1;
		double oz = sum.z() / n;
		var server = player.getServer();
		if (server != null) {
			server.setDifficulty(net.minecraft.world.Difficulty.PEACEFUL, true);
		}
		ShinmachiStations.retune(level, (int) Math.round(ox), (int) Math.round(oy) - 1, (int) Math.floor(oz));
		ShinmachiStations.removeFixedDoors(level, (int) Math.round(ox), (int) Math.round(oy) - 1, (int) Math.floor(oz));
		allowCommands(player);
		player.setGameMode(GameType.CREATIVE);
		player.teleportTo(level, ox - 12, oy, oz + 8, Set.of(), -90, -4, true);
		player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, -1, 0, false, false));
		player.sendSystemMessage(Component.literal(
				"【京急デモ】普通6両・特急8+4両・快特8両、各12分間隔。特急は神奈川新町で4両を切り離して留置線へ入れ、上りで連結します。青物横丁で特急が、神奈川新町で快特が普通を追い越します。車両を右クリックで乗車"));
		var links = Component.literal("駅へ移動(クリック): ");
		for (int i = 0; i < ShinmachiLayout.NAMES.length; i++) {
			String command = String.format(java.util.Locale.ROOT, "/tp @s %.1f %.1f %.1f",
					ox + ShinmachiLayout.CENTRE[i], oy, oz + (i == 0 || i == 3 ? 8.0 : -4.0));
			links.append(Component.literal("[" + ShinmachiLayout.NAMES[i] + "] ").withStyle(style -> style
					.withColor(ChatFormatting.AQUA)
					.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))));
		}
		player.sendSystemMessage(links);
		player.sendSystemMessage(Component.literal("Webマップ: http://127.0.0.1:" + RailMod.config().web.port
				+ "  編集画面のログインは /rail web  /  ダイヤは起動のたびに今の時刻から作り直されます"));
		RailMod.LOGGER.info("Shinmachi demo ready");
	}

	/**
	 * The Keisei main line demo (Ueno to Takasago, see KeiseiLayout): lays the line once,
	 * then writes its timetable around the present time. Opened by "gradlew runKeisei".
	 */
	public static void keisei(ServerPlayer player) {
		ServerLevel level = player.serverLevel();
		NetworkData data = NetworkData.get(level);
		if (data.network().segments().isEmpty()) {
			int x = player.getBlockX();
			int y = player.getBlockY();
			int z = player.getBlockZ() - 8;
			try {
				KeiseiLayout.build(data.network(), data.formations(), data.lines(), data.services(),
						new Vec(x, y, z + 0.5), player.getUUID(),
						RtmPacks.rails().containsKey("baru1435mm") ? "baru1435mm" : RailStyle.STANDARD,
						RtmPacks.vehicles().containsKey(KeiseiLayout.GROUPS.get(3).head()) && RtmPacks.vehicles().containsKey(KeiseiLayout.GROUPS.get(1).head()));
			} catch (TrackException e) {
				RailMod.LOGGER.error("Keisei demo track could not be laid", e);
				return;
			}
			for (KeikyuLayout.Platform p : KeiseiLayout.PLATFORMS) {
				platform(level, p, x, y, z);
			}
			placeHeads(level, data, x, y, z, KeiseiLayout.PLATFORMS);
			data.setDirty();
		}
		StationMarker home = data.network().markers().stream()
				.filter(StationMarker.class::isInstance).map(StationMarker.class::cast)
				.filter(s -> s.station().equals("上野") && s.platform().equals("2"))
				.findFirst().orElse(null);
		if (home == null || data.lines().values().stream().noneMatch(l -> l.name().equals("京成本線"))) {
			player.sendSystemMessage(Component.literal("このワールドには別の線路があります。新しいワールドで使ってください"));
			return;
		}
		var server = player.getServer();
		if (server != null) {
			server.setDifficulty(net.minecraft.world.Difficulty.PEACEFUL, true);
		}
		data.formations().keySet().forEach(id -> TrainManager.recall(level, id));
		ServiceTime clock = TrainManager.clock();
		int first = (int) clock.at(Instant.now()).seconds() - 2400;
		KeiseiLayout.timetable(data.network(), data.formations(), data.services(), first, first + 10 * 3600,
				ScheduleRunner.calculation());
		data.services().replaceAll((id, service) -> service.withDepartures(service.departures().stream()
				.filter(d -> clock.normalize(d.time()) == d.time()).toList()));
		data.setDirty();
		RailNetworking.sync(player);

		// the middle of the Ueno platform, which is where the line is measured from: between its two markers
		Vec sum = new Vec(0, 0, 0);
		int n = 0;
		for (var marker : data.network().markers()) {
			if (marker instanceof StationMarker s && s.station().equals("上野") && s.platform().equals("2")) {
				sum = sum.add(data.network().curve(s.segment()).position(s.s()));
				n++;
			}
		}
		double x = sum.x() / n;
		double y = sum.y() / n + 1;
		double z = sum.z() / n;
		allowCommands(player);
		player.setGameMode(GameType.CREATIVE);
		player.teleportTo(level, x, y, z - 4, Set.of(), -90, 10, true);
		player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, -1, 0, false, false));
		player.sendSystemMessage(Component.literal(
				"【京成デモ】普通(青砥・高砂ゆき)・快速・特急が約17分間隔。千住大橋で特急が普通(青砥ゆき)を追い越し、待たない電車は中線を通ります。上野・青砥・高砂は2面4線。青砥止まりは留置線で待機。車両を右クリックで乗車"));
		var links = Component.literal("駅へ移動(クリック): ");
		for (int i = 0; i < KeiseiLayout.NAMES.length; i++) {
			String command = String.format(java.util.Locale.ROOT, "/tp @s %.1f %.1f %.1f",
					x + KeiseiLayout.CENTRE[i], y, z + (i == 0 || i == 4 || i == 8 || i == 9 ? -4.0 : 8.0));
			links.append(Component.literal("[" + KeiseiLayout.NAMES[i] + "] ").withStyle(style -> style
					.withColor(ChatFormatting.AQUA)
					.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))));
		}
		player.sendSystemMessage(links);
		player.sendSystemMessage(Component.literal("Webマップ: http://127.0.0.1:" + RailMod.config().web.port
				+ "  編集画面のログインは /rail web  /  ダイヤは起動のたびに今の時刻から作り直されます"));
		RailMod.LOGGER.info("Keisei demo ready");
	}

	/**
	 * The demos send the player round with /tp links, so whoever owns the single player world may use commands
	 * there. Never on a server: nobody gets rights from starting a demo.
	 */
	private static void allowCommands(ServerPlayer player) {
		var server = player.getServer();
		if (server != null && server.isSingleplayerOwner(player.getGameProfile())) {
			server.getPlayerList().op(player.getGameProfile());
		}
	}

	/** A stone platform with signs naming the station. */
	private static void platform(ServerLevel level, KeikyuLayout.Platform p, int x, int y, int z) {
		for (BlockPos pos : BlockPos.betweenClosed(x + p.x0(), y, z + p.z0(), x + p.x1(), y, z + p.z1())) {
			level.setBlock(pos, Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL);
		}
		// two name signs and two departure boards, back to back so that both sides of the island read
		int keisei = java.util.Arrays.asList(KeiseiLayout.NAMES).indexOf(p.station());
		String[] readings = keisei >= 0 ? new String[] {KeiseiLayout.READINGS[keisei], KeiseiLayout.ROMAJI[keisei]}
				: switch (p.station()) {
			case "品川" -> new String[] {"しながわ", "Shinagawa"};
			case "横浜" -> new String[] {"よこはま", "Yokohama"};
			default -> new String[] {"みさきぐち", "Misakiguchi"};
		};
		Block[] things = {StationBlocks.SIGN_A, StationBlocks.BOARD_A, StationBlocks.SIGN_B, StationBlocks.BOARD_B};
		Direction[] faces = {Direction.SOUTH, Direction.SOUTH, Direction.NORTH, Direction.NORTH};
		int middle = z + (p.z0() + p.z1()) / 2;
		for (int i = 0; i < things.length; i++) {
			BlockPos pos = new BlockPos(x + p.x0() + (p.x1() - p.x0()) * (i + 1) / 5, y + 1, middle);
			level.setBlock(pos, things[i].defaultBlockState()
					.setValue(BlockStateProperties.HORIZONTAL_FACING, faces[i]), Block.UPDATE_ALL);
			if (level.getBlockEntity(pos) instanceof MachineEntity entity) {
				entity.setTexts(readings[0], readings[1]);
			}
		}
	}

	/** Platform doors on the Yokohama sides facing the through tracks, where the limited express passes. */
	private static void guardThroughTracks(ServerLevel level, int x, int y, int z) {
		String[] models = {"PD_type01_A", "Asakusaline_door0101"};
		int count = 0;
		for (KeikyuLayout.Platform p : KeikyuLayout.PLATFORMS) {
			if (!p.station().equals("横浜")) {
				continue;
			}
			// down island (z -6..-2): its south edge faces the main track; up island (z 18..22): its north edge
			boolean down = p.z1() < 8;
			int edge = z + (down ? p.z1() : p.z0());
			// a door faces the platform side, as it does when a player places it
			Direction toTrack = down ? Direction.NORTH : Direction.SOUTH;
			for (int cx = p.x0() + 12; cx <= p.x1() - 12; cx += 22) {
				BlockPos pos = new BlockPos(x + cx, y + 1, edge);
				String model = models[count++ % models.length];
				if (!RtmPacks.machines().containsKey(model)) {
					model = "";
				}
				level.setBlock(pos, StationBlocks.PLATFORM_DOOR.defaultBlockState()
						.setValue(BlockStateProperties.HORIZONTAL_FACING, toTrack)
						.setValue(msr3.railmod.fare.Looks.CUSTOM, !model.isEmpty()), Block.UPDATE_ALL);
				if (level.getBlockEntity(pos) instanceof MachineEntity entity) {
					entity.setModel(model);
					// tied to nothing: the express track is not a stop, so these stay shut
					entity.setLink(UUID.randomUUID());
				}
			}
		}
	}

	/** Signal heads beside the track near the stations (a few hundred metres each way). */
	/** The main line from Sengakuji to Kawasaki with the airport line (HonsenLayout): track and platforms. */
	public static void honsen(ServerPlayer player) {
		ServerLevel level = player.serverLevel();
		NetworkData data = NetworkData.get(level);
		int x = player.getBlockX();
		int y = player.getBlockY();
		int z = player.getBlockZ() - 8;
		if (data.network().segments().isEmpty()) {
			try {
				HonsenLayout.build(data.network(), new Vec(x, y, z + 0.5), player.getUUID(),
						RtmPacks.rails().containsKey("baru1435mm") ? "baru1435mm" : RailStyle.STANDARD);
			} catch (TrackException e) {
				RailMod.LOGGER.error("Main line demo track could not be laid", e);
				return;
			}
			for (KeikyuLayout.Platform p : HonsenLayout.PLATFORMS) {
				for (BlockPos pos : BlockPos.betweenClosed(x + p.x0(), y, z + p.z0(), x + p.x1(), y, z + p.z1())) {
					level.setBlock(pos, Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL);
				}
			}
			placeEveryHead(level, data, y);
			data.setDirty();
			RailNetworking.sync(player);
		}
		if (data.lines().isEmpty()) {
			// station signs take their neighbours and numbers from these
			for (var line : java.util.List.of(
					new msr3.railmod.schedule.Line(java.util.UUID.randomUUID(), 1, "京急本線", "KK", 0xD7000F,
							java.util.List.of(HonsenLayout.NAMES)),
					new msr3.railmod.schedule.Line(java.util.UUID.randomUUID(), 1, "京急空港線", "KK", 0x1E78C8,
							java.util.List.of(HonsenLayout.NAMES[HonsenLayout.KAMATA], HonsenLayout.AIRPORT)))) {
				data.lines().put(line.id(), line);
			}
			data.setDirty();
		}
		// the origin of the line is the middle of Sengakuji: find it again from its first platform
		var home = data.network().markers().stream().filter(StationMarker.class::isInstance).map(StationMarker.class::cast)
				.filter(s -> s.station().equals(HonsenLayout.NAMES[0]) && s.platform().equals("1")).findFirst().orElse(null);
		if (home == null) {
			player.sendSystemMessage(Component.literal("このワールドには別の線路があります。新しいワールドで使ってください"));
			return;
		}
		var at = data.network().curve(home.segment()).position(home.s());
		var links = Component.literal("移動: ");
		for (int i = 0; i <= HonsenLayout.NAMES.length; i++) {
			boolean airport = i == HonsenLayout.NAMES.length;
			String name = airport ? HonsenLayout.AIRPORT : HonsenLayout.NAMES[i];
			String command = String.format(java.util.Locale.ROOT, "/tp @s %.1f %.1f %.1f",
					at.x() + (airport ? HonsenLayout.HANEDA_X : HonsenLayout.centre(i)), at.y() + 2,
					at.z() + (airport ? HonsenLayout.HANEDA_DOWN + 8 : i == 0 ? 8.0 : -4.0));
			links.append(Component.literal("[" + name + "] ").withStyle(style -> style.withColor(ChatFormatting.AQUA)
					.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))));
		}
		player.sendSystemMessage(links);
		HonsenStations.boards(level);
		HonsenStations.speakers(level);
		timetable(level, data, player);
	}

	/** The trains of the main line demo, made again at every start around the present time (as the other demos do). */
	private static void timetable(ServerLevel level, NetworkData data, ServerPlayer player) {
		java.util.Map<String, java.util.UUID> marks;
		try {
			marks = HonsenLayout.build(new msr3.railmod.track.TrackNetwork(), new Vec(0, 0, 0.5), player.getUUID(), "");
		} catch (TrackException e) {
			RailMod.LOGGER.error("Main line demo marks could not be worked out", e);
			return;
		}
		if (data.network().marker(marks.get(HonsenLayout.NAMES[0] + "/1")) == null) {
			player.sendSystemMessage(Component.literal("このワールドは古い本線デモです。ワールドを作り直してください"));
			return;
		}
		ServiceTime clock = TrainManager.clock();
		data.formations().keySet().forEach(id -> TrainManager.recall(level, id));
		int first = (int) clock.at(Instant.now()).seconds() - 2400;
		int every = HonsenTimetable.write(data.network(), marks, data.formations(), data.lines(), data.services(),
				HonsenTimetable.models(), first, first + 10 * 3600, ScheduleRunner.calculation());
		data.services().replaceAll((id, service) -> service.withDepartures(service.departures().stream()
				.filter(d -> clock.normalize(d.time()) == d.time()).toList()));
		data.setDirty();
		RailNetworking.sync(player);
		player.sendSystemMessage(Component.literal("普通・急行・快特・特急を" + every / 60 + "分間隔で運転中(起動のたびに作り直します)。特急は品川～京急蒲田が12両です"));
	}

	/**
	 * A head at every signal of the line, at the side of its track away from the other tracks, standing on whatever is
	 * there (a platform, say) rather than sunk into it.
	 */
	private static void placeEveryHead(ServerLevel level, NetworkData data, int y) {
		var network = data.network();
		List<Vec> tracks = new java.util.ArrayList<>();
		for (var segment : network.segments()) {
			var curve = network.curve(segment.id());
			for (double s = 0; s <= curve.length(); s += 1) {
				tracks.add(curve.position(s));
			}
		}
		for (var marker : network.markers()) {
			if (!(marker instanceof SignalMarker)) {
				continue;
			}
			var curve = network.curve(marker.segment());
			Vec at = curve.position(marker.s());
			int way = marker.direction() == MarkerDirection.BACKWARD ? -1 : 1;
			Vec tangent = curve.tangent(marker.s()).scale(way);
			Vec side = curve.tangent(marker.s()).side().scale(way);
			// the left of the way the train goes, unless another track is there
			Vec place = null;
			for (double off : new double[] {-2.4, 2.4, -3.4, 3.4}) {
				Vec candidate = at.add(side.scale(off));
				Vec centre = new Vec(Math.floor(candidate.x()) + 0.5, candidate.y(), Math.floor(candidate.z()) + 0.5);
				if (tracks.stream().noneMatch(p -> Math.abs(p.y() - centre.y()) < 3 && Math.hypot(p.x() - centre.x(), p.z() - centre.z()) < 1.7)) {
					place = candidate;
					break;
				}
			}
			if (place == null) {
				continue;
			}
			BlockPos pos = BlockPos.containing(place.x(), Math.max(y, at.y()), place.z());
			for (int up = 0; up < 3 && !level.getBlockState(pos).isAir(); up++) {
				pos = pos.above();
			}
			if (!level.getBlockState(pos).isAir()) {
				continue;
			}
			Direction facing = Direction.getApproximateNearest(-tangent.x(), 0, -tangent.z());
			level.setBlock(pos, StationBlocks.SIGNAL_HEAD.defaultBlockState()
					.setValue(BlockStateProperties.HORIZONTAL_FACING, facing)
					.setValue(msr3.railmod.fare.Looks.CUSTOM, true), Block.UPDATE_ALL);
			if (level.getBlockEntity(pos) instanceof MachineEntity entity) {
				entity.setModel("builtin:3");
				entity.setLink(marker.id());
			}
		}
	}

	private static void placeHeads(ServerLevel level, NetworkData data, int x, int y, int z, List<KeikyuLayout.Platform> platforms) {
		int placed = 0;
		for (var marker : data.network().markers()) {
			if (!(marker instanceof SignalMarker) || placed >= 40) {
				continue;
			}
			var curve = data.network().curve(marker.segment());
			Vec at = curve.position(marker.s());
			boolean near = platforms.stream().anyMatch(p -> Math.abs(at.x() - (x + (p.x0() + p.x1()) / 2.0)) < 160);
			if (!near) {
				continue;
			}
			int way = marker.direction() == MarkerDirection.BACKWARD ? -1 : 1;
			Vec tangent = curve.tangent(marker.s()).scale(way);
			Vec base = at.add(curve.tangent(marker.s()).side().scale(-2.6 * way));
			BlockPos pos = BlockPos.containing(base.x(), y, base.z());
			if (!level.getBlockState(pos).isAir()) {
				continue;
			}
			// it faces the trains coming at it
			Direction facing = Direction.getApproximateNearest(-tangent.x(), 0, -tangent.z());
			String model = "builtin:" + new String[] {"3", "4a", "5a"}[placed % 3];
			level.setBlock(pos, StationBlocks.SIGNAL_HEAD.defaultBlockState()
					.setValue(BlockStateProperties.HORIZONTAL_FACING, facing)
					.setValue(msr3.railmod.fare.Looks.CUSTOM, !model.isEmpty()), Block.UPDATE_ALL);
			if (level.getBlockEntity(pos) instanceof MachineEntity entity) {
				entity.setModel(model);
			}
			placed++;
		}
		RailMod.LOGGER.info("Demo: placed {} signal heads", placed);
	}

	/** Seats the player in the cab as soon as the cars exist. */
	private static boolean board(ServerPlayer player) {
		for (var entity : player.serverLevel().getAllEntities()) {
			if (entity instanceof CarEntity car && car.lead() && ++waited > 40) {
				// face the way the train goes, then take the seat
				player.connection.teleport(car.getX(), car.getY() + 1, car.getZ(), car.getYRot(), 5);
				player.startRiding(car, true);
				player.getInventory().add(new net.minecraft.world.item.ItemStack(msr3.railmod.item.RailItems.MASTER_KEY));
				TrainManager.input(player, DriveInputPayload.Action.TOGGLE);
				for (String line : new String[] {
						"【手動運転】 ← と → を1回ずつ押してドアを閉める → ↑ を何回か押して発車",
						"↑ 加速側  ↓ ブレーキ側  B 非常ブレーキ  H 警笛  マスコンキーを右クリックで自動運転に戻す",
						"駅は画面左上の「あと○m」が0付近で停める。やり直しは ゲームを起動し直してください",
						"Webマップと編集画面は /rail web"}) {
					player.sendSystemMessage(Component.literal(line));
				}
				RailMod.LOGGER.info("Demo ready: player is driving");
				return true;
			}
		}
		return false;
	}

	private static void build(NetworkData data, ServerPlayer player) throws TrackException {
		TrackNetwork network = data.network();
		TrackLimits limits = new TrackLimits(20, 60);
		double y = player.getBlockY();
		double x = player.getBlockX() - 100;
		double z = player.getBlockZ() + 0.5;
		Vec east = new Vec(1, 0, 0);
		Vec bent = Vec.fromYaw(-67.5);
		Vec chord = Vec.fromYaw(-78.75);

		Vec start = new Vec(x, y, z);
		Vec curveStart = new Vec(x + 400, y, z);
		Vec curveEnd = curveStart.add(chord.scale(300));
		Vec end = curveEnd.add(bent.scale(320));
		String rail = RtmPacks.rails().containsKey("baru1435mm") ? "baru1435mm" : RailStyle.STANDARD;
		TrackSegment first = network.connect(new Anchor(Anchor.Kind.FREE, start, east, null),
				new Anchor(Anchor.Kind.FREE, curveStart, east, null), limits, rail);
		TrackSegment curve = network.connect(new Anchor(Anchor.Kind.NODE, curveStart, east, first.b()),
				new Anchor(Anchor.Kind.FREE, curveEnd, bent, null), limits, rail);
		TrackSegment last = network.connect(new Anchor(Anchor.Kind.NODE, curveEnd, bent, curve.b()),
				new Anchor(Anchor.Kind.FREE, end, bent, null), limits, rail);

		UUID me = player.getUUID();
		UUID depot = UUID.randomUUID();
		network.putMarker(new DepotMarker(depot, first.id(), 110, MarkerDirection.FORWARD, NAME, 4, me, 0, 100));
		station(network, first, 210, "はじまり", "1", me);
		station(network, last, 110, "なかば", "2", me);
		station(network, last, 290, "おわり", "3", me);
		for (var place : List.of(new Object[] {first, 260.0}, new Object[] {curve, 100.0}, new Object[] {last, 160.0})) {
			network.putMarker(new SignalMarker(UUID.randomUUID(), ((TrackSegment) place[0]).id(), (double) place[1],
					MarkerDirection.FORWARD, me, 0));
		}
		network.putMarker(new SpeedMarker(UUID.randomUUID(), curve.id(), 5, MarkerDirection.BOTH, 80, me, 0, ""));
		network.putMarker(new SpeedMarker(UUID.randomUUID(), first.id(), 5, MarkerDirection.BOTH, 100, me, 0, ""));

		boolean keikyu = RtmPacks.vehicles().containsKey("baru_keikyu_1500_mcp0");
		Formation formation = new Formation(UUID.randomUUID(), NAME, 4, depot,
				keikyu ? "baru_keikyu_1500_mcp0" : "", keikyu ? "baru_keikyu_1500_p0" : "");
		data.formations().put(formation.id(), formation);
		data.setDirty();
	}

	private static void station(TrackNetwork network, TrackSegment segment, double s, String name, String order,
			UUID creator) {
		network.putMarker(new StationMarker(UUID.randomUUID(), segment.id(), s, MarkerDirection.FORWARD, name, order,
				100, DoorSide.LEFT, creator, 0));
	}
}
