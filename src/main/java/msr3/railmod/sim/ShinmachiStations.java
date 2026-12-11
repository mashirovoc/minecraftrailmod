package msr3.railmod.sim;

import msr3.railmod.RailMod;
import msr3.railmod.fare.MachineEntity;
import msr3.railmod.people.WalkData;
import msr3.railmod.people.WalkGraph;
import msr3.railmod.sound.SoundPacks;
import msr3.railmod.sound.SpeakerEntity;
import msr3.railmod.sound.Speakers;
import msr3.railmod.station.StationBlock;
import msr3.railmod.station.StationBlocks;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.StationMarker;
import msr3.railmod.track.Vec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The stations of the Shinagawa - Yokohama demo: paving, boards, guide signs, announcements, passengers. */
final class ShinmachiStations {
	private static final int SHINMACHI = 2;
	/** Platforms 1 to 4: Horinouchi up, Shin-Zushi, Misakiguchi, Horinouchi down. */
	private static final String[] SHINMACHI_TUNES = {"19", "16", "14", "12"};

	private ShinmachiStations() {
	}

	/** The station melodies of the sound pack, down then up. */
	private static final String[][] MELODIES = {{"01", "30"}, {"02", "29"}, {"32", "32"}, {"07", "24"}};

	static void build(ServerLevel level, int x, int y, int z) {
		NetworkData data = NetworkData.get(level);
		Map<String, List<StationMarker>> byPlatform = new LinkedHashMap<>();
		data.network().markers().stream().filter(StationMarker.class::isInstance).map(StationMarker.class::cast)
				.forEach(m -> byPlatform.computeIfAbsent(m.station() + "/" + m.platform(), k -> new ArrayList<>()).add(m));
		for (KeikyuLayout.Platform p : ShinmachiLayout.PLATFORMS) {
			int station = java.util.Arrays.asList(ShinmachiLayout.NAMES).indexOf(p.station());
			island(level, x, y, z, p, station, byPlatform);
		}
		passengers(level, x, y, z);
		RailMod.LOGGER.info("Shinmachi demo: stations built");
	}

	private static void island(ServerLevel level, int x, int y, int z, KeikyuLayout.Platform p, int station,
			Map<String, List<StationMarker>> byPlatform) {
		boolean terminal = p.z1() - p.z0() > 8;
		boolean south = p.z0() > 8 && !terminal;
		// the platform numbers at its two edges, north edge first
		String[] numbers = terminal ? new String[] {"1", "2"} : south ? new String[] {"3", "4"} : new String[] {"1", "2"};
		for (BlockPos pos : BlockPos.betweenClosed(x + p.x0(), y, z + p.z0(), x + p.x1(), y, z + p.z1())) {
			boolean line = pos.getZ() == z + p.z0() + (terminal ? 1 : 0) || pos.getZ() == z + p.z1() - (terminal ? 1 : 0);
			level.setBlock(pos, (line && terminal ? Blocks.YELLOW_CONCRETE : Blocks.SMOOTH_STONE).defaultBlockState(),
					Block.UPDATE_CLIENTS);
		}
		List<StationMarker> sides = new ArrayList<>();
		for (String number : numbers) {
			var markers = byPlatform.get(p.station() + "/" + number);
			if (markers != null) {
				sides.add(markers.get(0));
			}
		}
		int middle = z + (p.z0() + p.z1()) / 2;
		int c = x + (p.x0() + p.x1()) / 2;
		String[] texts = {ShinmachiLayout.READINGS[station], ShinmachiLayout.ROMAJI[station]};
		// boards hung across the platform, read from either way along it, for every platform of the island
		for (int[] board : new int[][] {{-60, 0}, {-20, 1}, {20, 0}, {60, 1}}) {
			Block block = board[1] == 0 ? StationBlocks.BOARD_A : StationBlocks.BOARD_B;
			place(level, new BlockPos(c + board[0], y + 3, middle), block, board[0] < 0 ? Direction.WEST : Direction.EAST,
					sides, texts);
		}
		for (int[] sign : new int[][] {{-80, 0}, {-40, 1}, {0, 2}, {40, 3}, {80, 4}}) {
			Block block = new Block[] {StationBlocks.SIGN_A, StationBlocks.ROUTE_MAP, StationBlocks.SIGN_B,
					StationBlocks.LINE_SIGN, StationBlocks.WAY_SIGN}[sign[1]];
			// back to back, so that both sides of the island read
			for (Direction facing : new Direction[] {Direction.NORTH, Direction.SOUTH}) {
				StationMarker side = sides.get(facing == Direction.NORTH || sides.size() < 2 ? 0 : 1);
				BlockPos pos = new BlockPos(c + sign[0] + (facing == Direction.NORTH ? 0 : 1), y + 3, middle);
				place(level, pos, block, facing, List.of(side), texts);
			}
		}
		for (int i = 0; i < sides.size(); i++) {
			boolean northEdge = i == 0;
			boolean down = terminal ? i == 0 : !south;
			int edge = z + (northEdge ? p.z0() : p.z1());
			for (int at : new int[] {-50, 50}) {
				speaker(level, new BlockPos(c + at, y + 3, edge + (northEdge ? 1 : -1)), sides.get(i), station, down);
			}
		}
	}

	/**
	 * Takes away the fixed doors an earlier version of the demo put along the through tracks: only at those places,
	 * and only doors tied to no marker, so that doors the builder has set stay.
	 */
	static void removeFixedDoors(ServerLevel level, int x, int y, int z) {
		var network = NetworkData.get(level).network();
		for (KeikyuLayout.Platform p : ShinmachiLayout.PLATFORMS) {
			if (p.z1() - p.z0() > 8) {
				continue;
			}
			int c = x + (p.x0() + p.x1()) / 2;
			int edge = z + (p.z0() > 8 ? p.z0() : p.z1());
			for (int at = -108; at <= 108; at += 6) {
				BlockPos pos = new BlockPos(c + at, y + 1, edge);
				if (level.getBlockState(pos).is(StationBlocks.PLATFORM_DOOR)
						&& level.getBlockEntity(pos) instanceof MachineEntity entity && entity.link() != null
						&& network.marker(entity.link()) == null) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
				}
			}
		}
	}

	private static void place(ServerLevel level, BlockPos pos, Block block, Direction facing, List<StationMarker> sides,
			String[] texts) {
		level.setBlock(pos, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing), Block.UPDATE_ALL);
		if (level.getBlockEntity(pos) instanceof MachineEntity entity && !sides.isEmpty()) {
			entity.setTexts(texts[0], texts[1]);
			entity.setLink(sides.get(0).id());
			entity.setMore(sides.stream().skip(1).map(StationMarker::id).toList());
			((StationBlock) block).refresh(level, pos, entity);
		}
	}

	private static void speaker(ServerLevel level, BlockPos pos, StationMarker side, int station, boolean down) {
		level.setBlock(pos, Speakers.SPEAKER.defaultBlockState(), Block.UPDATE_ALL);
		if (!(level.getBlockEntity(pos) instanceof SpeakerEntity speaker)) {
			return;
		}
		CompoundTag config = new CompoundTag();
		// Keikyu plays the station's tune as the train comes in, and rings a bell for its leaving
		put(config, "approach", down ? "53" : "52");
		put(config, "approachMelody", MELODIES[station][down ? 0 : 1]);
		put(config, "departMelody", "bell1");
		put(config, "depart");
		config.putInt("approachSec", 30);
		config.putInt("approachMelodySec", 20);
		if (side.station().equals(ShinmachiLayout.NAMES[SHINMACHI])) {
			shinmachiTune(config, side);
		}
		config.putInt("departMelodySec", 6);
		put(config, "passWarn", "33");
		config.putInt("volume", 70);
		config.putInt("range", 48);
		config.putUUID("link", side.id());
		speaker.setConfig(config);
	}

	/** Shinmachi has a tune of its own for each of its four platforms, begun well ahead of the train. */
	private static void shinmachiTune(CompoundTag config, StationMarker side) {
		int platform = List.of("1", "2", "3", "4").indexOf(side.platform());
		if (platform >= 0) {
			put(config, "approachMelody", SHINMACHI_TUNES[platform]);
			config.putInt("approachMelodySec", 50);
		}
	}

	/**
	 * Gives the Shinmachi speakers of a world made before their tunes were chosen those tunes. Only speakers still
	 * playing the earlier stand-in are touched, so that settings made since stay.
	 */
	static void retune(ServerLevel level, int x, int y, int z) {
		var network = NetworkData.get(level).network();
		for (KeikyuLayout.Platform p : ShinmachiLayout.PLATFORMS) {
			if (!p.station().equals(ShinmachiLayout.NAMES[SHINMACHI])) {
				continue;
			}
			int c = x + (p.x0() + p.x1()) / 2;
			for (int edge : new int[] {z + p.z0() + 1, z + p.z1() - 1}) {
				for (int at : new int[] {-50, 50}) {
					if (level.getBlockEntity(new BlockPos(c + at, y + 3, edge)) instanceof SpeakerEntity speaker
							&& speaker.config().hasUUID("link")
							&& network.marker(speaker.config().getUUID("link")) instanceof StationMarker side
							&& speaker.config().getList("approachMelody", net.minecraft.nbt.Tag.TAG_STRING).toString()
									.equals("[\"京急/32\"]")) {
						CompoundTag config = speaker.config().copy();
						shinmachiTune(config, side);
						speaker.setConfig(config);
					}
				}
			}
		}
	}

	/** Only the sounds the pack really has. */
	private static void put(CompoundTag config, String event, String... ids) {
		List<String> sounds = new ArrayList<>();
		for (String id : ids) {
			if (SoundPacks.all().containsKey("京急/" + id)) {
				sounds.add("京急/" + id);
			}
		}
		config.put(event, SpeakerEntity.list(sounds));
	}

	/** On every island an entrance in the middle and places to wait along both edges. */
	private static void passengers(ServerLevel level, int x, int y, int z) {
		WalkData data = WalkData.get(level);
		WalkGraph graph = data.graph();
		for (KeikyuLayout.Platform p : ShinmachiLayout.PLATFORMS) {
			int c = x + (p.x0() + p.x1()) / 2;
			double middle = z + (p.z0() + p.z1()) / 2.0 + 0.5;
			boolean terminal = p.z1() - p.z0() > 8;
			UUID entrance = UUID.randomUUID();
			graph.put(new WalkGraph.Node(entrance, new Vec(c + 0.5, y + 1, middle), WalkGraph.Kind.ENTRANCE, 6));
			double[] edges = {z + p.z0() + (terminal ? 2.5 : 1.5), z + p.z1() - (terminal ? 1.5 : 0.5)};
			// the markers a train stops by are at its front: wait within reach of them
			for (int along : new int[] {-100, -80, 80, 100}) {
				for (double edge : edges) {
					UUID path = UUID.randomUUID();
					UUID wait = UUID.randomUUID();
					graph.put(new WalkGraph.Node(path, new Vec(c + along + 0.5, y + 1, middle), WalkGraph.Kind.PATH, 0));
					graph.put(new WalkGraph.Node(wait, new Vec(c + along + 0.5, y + 1, edge), WalkGraph.Kind.WAIT, 0));
					graph.join(entrance, path);
					graph.join(path, wait);
				}
			}
		}
		data.setDirty();
	}
}
