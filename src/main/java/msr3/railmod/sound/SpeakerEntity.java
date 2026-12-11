package msr3.railmod.sound;

import msr3.railmod.sim.Train;
import msr3.railmod.sim.TrainManager;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.StationMarker;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** What a speaker plays, and when: the settings, and the watching of its platform. */
public final class SpeakerEntity extends BlockEntity {
	/** The events a speaker has sounds for, as stored. */
	public static final String[] EVENTS = {"approach", "approachMelody", "departMelody", "depart", "periodic", "passAnnounce",
			"passWarn"};
	public static final int MAX_SOUNDS = 8;
	/** The events with a time of their own, and how many seconds ahead of the stop or departure they come unless set. */
	public static final String[] TIMED = {"approach", "approachMelody", "departMelody", "depart", "passAnnounce", "passWarn"};
	public static final int[] DEFAULT_LEAD = {25, 15, 10, 4, 20, 12};
	public static final int MAX_LEAD = 180;
	/** Roughly how hard a train brakes, for guessing when it will stop. */
	private static final double BRAKING = 1;

	private CompoundTag config = new CompoundTag();
	/** What has been played for which stop of which train, so that nothing is said twice. */
	private final Set<String> done = new LinkedHashSet<>();
	private long nextPeriodic;
	/** The train the approach melody is playing for, and the stop it is coming to; null when silent. */
	private UUID melodyFor;
	private int melodyStop;
	/** When the sounds that go on were last asked for again. */
	private long lastBeat;
	/** The train the passing warning is sounding for; null when silent. */
	private UUID warningFor;

	public SpeakerEntity(BlockPos pos, BlockState state) {
		super(Speakers.ENTITY, pos, state);
	}

	public CompoundTag config() {
		return config;
	}

	public void setConfig(CompoundTag next) {
		config = next;
		nextPeriodic = 0;
		setChanged();
		if (level != null) {
			level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
		}
	}

	public static final int DEFAULT_RANGE = 64;

	/** How far a speaker is heard, in metres. */
	public static int range(CompoundTag config) {
		int set = config.getInt("range");
		return set <= 0 ? DEFAULT_RANGE : Math.max(8, Math.min(192, set));
	}

	/** 0.1 to 1; unset is full. */
	public static float volume(CompoundTag config) {
		int percent = config.getInt("volume");
		return percent <= 0 ? 1 : Math.min(100, percent) / 100f;
	}

	public String model() {
		return config.getString("model");
	}

	private List<String> sounds(String event) {
		List<String> list = new ArrayList<>();
		ListTag tags = config.getList(event, Tag.TAG_STRING);
		for (int i = 0; i < tags.size() && i < MAX_SOUNDS; i++) {
			list.add(tags.getString(i));
		}
		return list;
	}

	public static ListTag list(List<String> sounds) {
		ListTag list = new ListTag();
		sounds.forEach(s -> list.add(StringTag.valueOf(s)));
		return list;
	}

	/** Seconds ahead an event comes, as set or by default. */
	public static int lead(CompoundTag config, String event) {
		int set = config.getInt(event + "Sec");
		for (int i = 0; i < TIMED.length; i++) {
			if (TIMED[i].equals(event)) {
				return set > 0 ? set : DEFAULT_LEAD[i];
			}
		}
		return set;
	}

	private void play(ServerLevel level, List<String> sounds) {
		if (!sounds.isEmpty()) {
			send(level, new PlaySoundsPayload(worldPosition, PlaySoundsPayload.VOICE, false, volume(config), range(config), sounds));
		}
	}

	private void stopMelody(ServerLevel level) {
		melodyFor = null;
		send(level, new PlaySoundsPayload(worldPosition, PlaySoundsPayload.MELODY, false, 1, range(config), List.of()));
	}

	private void send(ServerLevel level, PlaySoundsPayload payload) {
		PlayerLookup.around(level, worldPosition.getCenter(), range(config) + 16).forEach(p -> ServerPlayNetworking.send(p, payload));
	}

	void tick(ServerLevel level) {
		int every = config.getInt("every");
		if (every > 0 && level.getGameTime() >= nextPeriodic) {
			// the first one comes after a full interval, not the moment the world is loaded
			if (nextPeriodic > 0) {
				play(level, sounds("periodic"));
			}
			nextPeriodic = level.getGameTime() + every * 20L;
		}
		var network = NetworkData.get(level).network();
		if (!config.hasUUID("link") || !(network.marker(config.getUUID("link")) instanceof StationMarker platform)) {
			return;
		}
		double now = TrainManager.now();
		boolean coming = false;
		boolean passing = false;
		for (Train train : TrainManager.trains(level)) {
			// of a set being moved only its coming in is announced: not its standing, its leaving or its running off
			if (train.shunting() && !(train.phase() == Train.Phase.RUNNING && network.marker(train.currentStop()) instanceof StationMarker to
					&& to.station().equals(platform.station()) && to.platform().equals(platform.platform()))) {
				continue;
			}
			if (train.formation().id().equals(melodyFor) && train.reached() == melodyStop
					&& train.phase() == Train.Phase.RUNNING) {
				coming = true;
			}
			String call = train.formation().id() + ":" + train.visit();
			UUID stop = train.currentStop();
			if (!(network.marker(stop) instanceof StationMarker at) || !at.station().equals(platform.station())
					|| !at.platform().equals(platform.platform())) {
				// not stopping here: does it run through this platform?
				double eta = train.leaving(network, platform) ? Train.NEVER : passes(network, train, platform, now);
				if (eta <= lead(config, "passAnnounce") && done.add(call + ":p")) {
					play(level, sounds("passAnnounce"));
				}
				if (eta <= lead(config, "passWarn") && !sounds("passWarn").isEmpty()) {
					passing = true;
					if (done.add(call + ":w")) {
						warningFor = train.formation().id();
						send(level, new PlaySoundsPayload(worldPosition, PlaySoundsPayload.WARNING, true, volume(config), range(config),
								sounds("passWarn")));
					}
				}
				continue;
			}
			if (train.phase() == Train.Phase.RUNNING && train.speed() > 0.5) {
				// the way left at this speed, and the longer it takes while braking to a stand
				double eta = train.distanceToStop() / train.speed() + train.speed() / (2 * BRAKING);
				if (eta <= lead(config, "approach") && done.add(call + ":a")) {
					play(level, sounds("approach"));
				}
				if (eta <= lead(config, "approachMelody") && !sounds("approachMelody").isEmpty() && done.add(call + ":t")) {
					melodyFor = train.formation().id();
					melodyStop = train.reached();
					coming = true;
					send(level, new PlaySoundsPayload(worldPosition, PlaySoundsPayload.MELODY, true, volume(config), range(config), sounds("approachMelody")));
				}
			}
			boolean standing = train.phase() == Train.Phase.DOORS_OPEN || train.phase() == Train.Phase.DOORS_CLOSING;
			if (standing) {
				// counted back from the doors shutting; a driver shuts them without warning
				double left = train.closesIn(now);
				boolean closing = train.phase() == Train.Phase.DOORS_CLOSING;
				if ((left <= lead(config, "departMelody") || closing) && done.add(call + ":m")) {
					play(level, sounds("departMelody"));
				}
				if ((left <= lead(config, "depart") || closing) && done.add(call + ":d")) {
					play(level, sounds("depart"));
				}
			}
		}
		// the train has stopped (or is gone): the melody ends
		if (melodyFor != null && !coming) {
			stopMelody(level);
		}
		if (warningFor != null && !passing) {
			warningFor = null;
			send(level, new PlaySoundsPayload(worldPosition, PlaySoundsPayload.WARNING, false, 1, range(config), List.of()));
		}
		// what goes on is asked for again every second: a player's game lets it die when that stops, so that nothing
		// plays for ever when this speaker's chunk is left or loaded again before it could say stop
		if (level.getGameTime() - lastBeat >= 20) {
			lastBeat = level.getGameTime();
			if (melodyFor != null) {
				send(level, new PlaySoundsPayload(worldPosition, PlaySoundsPayload.MELODY, true, volume(config), range(config),
						sounds("approachMelody")));
			}
			if (warningFor != null) {
				send(level, new PlaySoundsPayload(worldPosition, PlaySoundsPayload.WARNING, true, volume(config), range(config),
						sounds("passWarn")));
			}
		}
		while (done.size() > 200) {
			done.remove(done.iterator().next());
		}
	}

	/** Seconds until a running train goes through the platform (0 while it is there); never if it does not. */
	private static double passes(msr3.railmod.track.TrackNetwork network, Train train, StationMarker platform, double now) {
		double soonest = Train.NEVER;
		if (train.phase() != Train.Phase.RUNNING || train.speed() < 1) {
			return soonest;
		}
		for (var marker : network.markers()) {
			if (marker instanceof StationMarker s && s.station().equals(platform.station())
					&& s.platform().equals(platform.platform())) {
				var probe = train.probe(network, s, now);
				soonest = Math.min(soonest, probe.occupied() ? 0 : probe.arrives());
			}
		}
		return soonest;
	}

	@Override
	protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
		super.loadAdditional(tag, registries);
		config = tag.getCompound("config");
	}

	@Override
	protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
		super.saveAdditional(tag, registries);
		tag.put("config", config);
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		return saveCustomOnly(registries);
	}

	@Override
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}
}
