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
	public static final String[] EVENTS = {"approach", "approachMelody", "departMelody", "depart", "periodic"};
	public static final int MAX_SOUNDS = 8;
	private static final double HEARD = 80;
	/** Announce a train this long before it stops. */
	private static final double APPROACH_SECONDS = 25;
	/** Play the departure melody this long before the doors are due to shut and the train to leave. */
	private static final double MELODY_SECONDS = 15;

	private CompoundTag config = new CompoundTag();
	/** What has been played for which stop of which train, so that nothing is said twice. */
	private final Set<String> done = new LinkedHashSet<>();
	private long nextPeriodic;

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

	private void play(ServerLevel level, List<String> sounds) {
		if (sounds.isEmpty()) {
			return;
		}
		var payload = new PlaySoundsPayload(worldPosition, sounds);
		PlayerLookup.around(level, worldPosition.getCenter(), HEARD).forEach(p -> ServerPlayNetworking.send(p, payload));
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
		for (Train train : TrainManager.trains(level)) {
			UUID stop = train.currentStop();
			if (!(network.marker(stop) instanceof StationMarker at) || !at.station().equals(platform.station())
					|| !at.platform().equals(platform.platform())) {
				continue;
			}
			String call = train.formation().id() + ":" + train.reached();
			if (train.phase() == Train.Phase.RUNNING && train.speed() > 1
					&& train.distanceToStop() <= Math.max(60, train.speed() * APPROACH_SECONDS) && done.add(call + ":a")) {
				List<String> both = new ArrayList<>(sounds("approach"));
				both.addAll(sounds("approachMelody"));
				play(level, both);
			}
			if (train.phase() == Train.Phase.DOORS_OPEN && train.departsIn(now) <= MELODY_SECONDS && done.add(call + ":m")) {
				play(level, sounds("departMelody"));
			}
			if (train.phase() == Train.Phase.DOORS_CLOSING && done.add(call + ":d")) {
				play(level, sounds("depart"));
			}
		}
		while (done.size() > 200) {
			done.remove(done.iterator().next());
		}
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
