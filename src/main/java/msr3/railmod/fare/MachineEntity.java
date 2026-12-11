package msr3.railmod.fare;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Settings of a gate, machine, sign, board, platform door or signal: which pack model it
 * wears ("" is the mod's own look), the marker it is tied to, and a few words of text.
 * 'info' is worked out by the server from the network and shown by the client.
 */
public final class MachineEntity extends BlockEntity {
	private String model = "";
	private UUID link;
	/** Further platforms a departure board shows besides the one linked. */
	private List<UUID> more = List.of();
	private String kana = "";
	private String romaji = "";
	private CompoundTag info = new CompoundTag();
	/** How far a platform door has opened, 0 to 1; client only. */
	public float opened;
	/** Game time (ticks) the door was last drawn; client only. */
	public float openedTime;

	public MachineEntity(BlockPos pos, BlockState state) {
		this(FareBlocks.ENTITY, pos, state);
	}

	public MachineEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
		super(type, pos, state);
	}

	public String model() {
		return model;
	}

	public void setModel(String next) {
		model = next;
		setChanged();
	}

	/** The marker this block shows or follows, or null. */
	public UUID link() {
		return link;
	}

	public void setLink(UUID next) {
		link = next;
		setChanged();
	}

	public List<UUID> more() {
		return more;
	}

	public void setMore(List<UUID> next) {
		more = List.copyOf(next);
		setChanged();
	}

	public String kana() {
		return kana;
	}

	public String romaji() {
		return romaji;
	}

	public void setTexts(String kana, String romaji) {
		this.kana = kana;
		this.romaji = romaji;
		setChanged();
	}

	public CompoundTag info() {
		return info;
	}

	/** Takes new display data; returns whether anything changed (and then has it sent to clients). */
	public boolean setInfo(CompoundTag next) {
		if (next.equals(info)) {
			return false;
		}
		info = next;
		setChanged();
		if (level != null) {
			level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
		}
		return true;
	}

	@Override
	protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
		super.loadAdditional(tag, registries);
		model = tag.getString("model");
		link = tag.hasUUID("link") ? tag.getUUID("link") : null;
		List<UUID> read = new ArrayList<>();
		for (int i = 0; tag.hasUUID("more" + i); i++) {
			read.add(tag.getUUID("more" + i));
		}
		more = List.copyOf(read);
		kana = tag.getString("kana");
		romaji = tag.getString("romaji");
		info = tag.getCompound("info");
	}

	@Override
	protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
		super.saveAdditional(tag, registries);
		tag.putString("model", model);
		if (link != null) {
			tag.putUUID("link", link);
		}
		for (int i = 0; i < more.size(); i++) {
			tag.putUUID("more" + i, more.get(i));
		}
		tag.putString("kana", kana);
		tag.putString("romaji", romaji);
		tag.put("info", info);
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
