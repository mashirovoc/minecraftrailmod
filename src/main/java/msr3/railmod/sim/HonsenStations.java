package msr3.railmod.sim;

import msr3.railmod.sound.SoundPacks;
import msr3.railmod.sound.SpeakerEntity;
import msr3.railmod.sound.Speakers;
import msr3.railmod.track.DoorSide;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.StationMarker;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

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
			new String[] {"02", "29"}, "平和島", new String[] {"04", "27"}, "京急蒲田", new String[] {"05", "26"}, "京急川崎",
			new String[] {"06", "25"}, "羽田空港", new String[] {"17", "17"});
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

	private static void speaker(ServerLevel level, BlockPos pos, StationMarker side, boolean down) {
		level.setBlock(pos, Speakers.SPEAKER.defaultBlockState(), Block.UPDATE_ALL);
		if (!(level.getBlockEntity(pos) instanceof SpeakerEntity speaker)) {
			return;
		}
		String[] tunes = TUNES.get(side.station());
		CompoundTag config = new CompoundTag();
		put(config, "approach", down ? "53" : "52");
		put(config, "approachMelody", tunes == null ? COMMON_TUNE : tunes[down ? 0 : 1]);
		put(config, "departMelody", "bell1");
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
