package msr3.railmod.sim;

import msr3.railmod.fare.MachineEntity;
import msr3.railmod.sound.SoundPacks;
import msr3.railmod.sound.SpeakerEntity;
import msr3.railmod.sound.Speakers;
import msr3.railmod.station.StationBlock;
import msr3.railmod.station.StationBlocks;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.StationMarker;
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

/**
 * The announcements of the main line demo, from the user's Keikyu sound pack. Every platform: the announcement and a
 * tune as a train comes in, a warning as one runs through, a bell as one leaves. Where expresses stop the tune is the
 * station's own; at Shinagawa, Kamata, Kawasaki and the airport the doors are announced too.
 */
final class HonsenStations {
	/** Station melodies of the pack, down then up. */
	private static final Map<String, String[]> TUNES = Map.of("品川", new String[] {"01", "30"}, "青物横丁",
			new String[] {"02", "29"}, "立会川", new String[] {"03", "28"}, "平和島", new String[] {"04", "27"}, "京急蒲田", new String[] {"05", "26"}, "京急川崎",
			new String[] {"06", "25"}, "羽田空港", new String[] {"dragon", "dragon"});
	/** The tune elsewhere (and at Sengakuji, which the pack has none for). */
	private static final String COMMON_TUNE = "32";
	private static final List<String> ANNOUNCED = List.of("品川", "京急蒲田", "京急川崎", "羽田空港");
	private static final List<String> TWO_DOWN = List.of("平和島", "京急蒲田", "京急川崎");

	private HonsenStations() {
	}

	/**
	 * Two speakers over every platform. Run at every start of the demo, so that speakers placed before take on the
	 * settings in force now.
	 */
	static void speakers(ServerLevel level) {
		var network = NetworkData.get(level).network();
		Map<String, StationMarker> platforms = new LinkedHashMap<>();
		network.markers().stream().filter(StationMarker.class::isInstance).map(StationMarker.class::cast)
				.filter(m -> !m.stabling()).forEach(m -> platforms.putIfAbsent(m.station() + "/" + m.platform(), m));
		for (StationMarker platform : platforms.values()) {
			var at = network.curve(platform.segment()).position(platform.s());
			// the middle of the station, whichever mark of the platform was found
			int station = java.util.Arrays.asList(HonsenLayout.NAMES).indexOf(platform.station());
			double first = platforms.get(HonsenLayout.NAMES[0] + "/1") == null ? 0
					: network.curve(platforms.get(HonsenLayout.NAMES[0] + "/1").segment())
							.position(platforms.get(HonsenLayout.NAMES[0] + "/1").s()).x();
			double middle = first + (station < 0 ? HonsenLayout.HANEDA_X : HonsenLayout.centre(station));
			boolean down = platform.platform().equals("1")
					|| platform.platform().equals("2") && TWO_DOWN.contains(platform.station());
			// over the platform's edge: north of its track or south of it
			double z = at.z() + (platform.doors() == DoorSide.LEFT ? -2.6 : 2.6);
			for (int along : new int[] {-30, 30}) {
				speaker(level, BlockPos.containing(middle + along, at.y() + 3, z), platform, down);
			}
		}
	}

	/**
	 * Departure boards and name boards on every platform, each told which platforms it is for (an island shows both of
	 * its two). Run at every start of the demo, so that boards placed before are put right.
	 */
	static void boards(ServerLevel level) {
		var network = NetworkData.get(level).network();
		var home = network.markers().stream().filter(StationMarker.class::isInstance).map(StationMarker.class::cast)
				.filter(m -> m.station().equals(HonsenLayout.NAMES[0]) && m.platform().equals("1")).findFirst().orElse(null);
		if (home == null) {
			return;
		}
		var origin = network.curve(home.segment()).position(home.s());
		int x = (int) Math.floor(origin.x() + 0.01);
		int y = (int) Math.round(origin.y());
		int z = (int) Math.floor(origin.z());
		for (KeikyuLayout.Platform p : HonsenLayout.PLATFORMS) {
			// the platforms at its edges: the marks of its station on the track just north or just south of it
			Map<String, StationMarker> north = new LinkedHashMap<>();
			Map<String, StationMarker> south = new LinkedHashMap<>();
			for (var marker : network.markers()) {
				if (marker instanceof StationMarker s && !s.stabling() && s.station().equals(p.station())) {
					double track = network.curve(s.segment()).position(s.s()).z() - origin.z();
					if (track < p.z0() && track >= p.z0() - 2.5) {
						north.putIfAbsent(s.platform(), s);
					} else if (track > p.z1() && track <= p.z1() + 2.5) {
						south.putIfAbsent(s.platform(), s);
					}
				}
			}
			List<StationMarker> both = new ArrayList<>(north.values());
			both.addAll(south.values());
			if (both.isEmpty()) {
				continue;
			}
			int middle = z + (p.z0() + p.z1()) / 2;
			int centre = x + (p.x0() + p.x1()) / 2;
			int half = (p.x1() - p.x0()) / 2;
			// (the boards once put here at head height, told nothing, are taken away)
			for (int i = 1; i <= 4; i++) {
				BlockPos old = new BlockPos(x + p.x0() + (p.x1() - p.x0()) * i / 5, y + 1, middle);
				if (level.getBlockState(old).getBlock() instanceof StationBlock) {
					level.setBlock(old, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
				}
			}
			int station = java.util.Arrays.asList(HonsenLayout.NAMES).indexOf(p.station());
			String[] texts = station < 0 ? new String[] {"はねだくうこう", "Haneda Airport"}
					: new String[] {HonsenLayout.READINGS[station], HonsenLayout.ROMAJI[station]};
			// departure boards across the platform, read walking along it, naming every platform there is here
			int board = half * 2 / 3;
			place(level, new BlockPos(centre - board, y + 3, middle), StationBlocks.BOARD_A, Direction.WEST, both, texts);
			place(level, new BlockPos(centre + board, y + 3, middle), StationBlocks.BOARD_A, Direction.EAST, both, texts);
			// name boards seen from each track, back to back: each for the platform it is read from
			for (int at : new int[] {-half / 4, half / 4}) {
				if (!north.isEmpty()) {
					place(level, new BlockPos(centre + at, y + 3, middle), StationBlocks.SIGN_A, Direction.SOUTH,
							List.of(north.values().iterator().next()), texts);
				}
				if (!south.isEmpty()) {
					place(level, new BlockPos(centre + at + 1, y + 3, middle), StationBlocks.SIGN_A, Direction.NORTH,
							List.of(south.values().iterator().next()), texts);
				}
			}
		}
	}

	private static void place(ServerLevel level, BlockPos pos, Block block, Direction facing, List<StationMarker> platforms,
			String[] texts) {
		level.setBlock(pos, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing),
				Block.UPDATE_ALL);
		if (level.getBlockEntity(pos) instanceof MachineEntity entity) {
			entity.setTexts(texts[0], texts[1]);
			entity.setLink(platforms.get(0).id());
			entity.setMore(platforms.stream().skip(1).map(StationMarker::id).toList());
			((StationBlock) block).refresh(level, pos, entity);
		}
	}

	private static void speaker(ServerLevel level, BlockPos pos, StationMarker side, boolean down) {
		level.setBlock(pos, Speakers.SPEAKER.defaultBlockState(), Block.UPDATE_ALL);
		if (!(level.getBlockEntity(pos) instanceof SpeakerEntity speaker)) {
			return;
		}
		String[] tunes = TUNES.get(side.station());
		CompoundTag config = new CompoundTag();
		put(config, "approach", down ? "53" : "52");
		// the bay of Shinagawa has a tune of its own: "LIFE" (the pack has it as that of Shin-Zushi)
		boolean bay = side.station().equals("品川") && side.platform().equals("3");
		put(config, "approachMelody", bay ? "16" : tunes == null ? COMMON_TUNE : tunes[down ? 0 : 1]);
		// each platform of a station has its own bell: 1, 2, 3 in turn, and 4 the first again
		put(config, "departMelody", "bell" + (Math.floorMod(Integer.parseInt(side.platform()) - 1, 3) + 1));
		if (ANNOUNCED.contains(side.station())) {
			put(config, "depart", "50");
		} else {
			put(config, "depart");
		}
		put(config, "passWarn", "33");
		config.putInt("approachSec", 30);
		// a station's own tune is longer, and begins well ahead of the train
		config.putInt("approachMelodySec", tunes == null ? 20 : 40);
		config.putInt("departMelodySec", 6);
		config.putInt("volume", 70);
		config.putInt("range", 48);
		config.putUUID("link", side.id());
		speaker.setConfig(config);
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
}
