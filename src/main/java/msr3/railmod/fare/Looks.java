package msr3.railmod.fare;

import msr3.railmod.permission.RailPermissions;
import msr3.railmod.rtm.RtmMachine;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.station.StationBlock;
import msr3.railmod.track.NetworkData;
import msr3.railmod.track.SignalMarker;
import msr3.railmod.track.StationMarker;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

import java.util.UUID;

/** Choosing the look, link and text of a placed block (and a gate's mode); builders only. */
public final class Looks {
	/** Set while a pack model is worn: the block's own model is then not drawn. */
	public static final BooleanProperty CUSTOM = BooleanProperty.create("custom");

	private Looks() {
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(LookPayload.TYPE, LookPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(GateSoundPayload.TYPE, GateSoundPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(LookPayload.TYPE, LookPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(PickPayload.TYPE, PickPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(PickPayload.TYPE, PickPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(PickPayload.TYPE,
				(payload, context) -> FareBlocks.FareBlockItem.chosen(context.player(), payload.choice()));
		ServerPlayNetworking.registerGlobalReceiver(LookPayload.TYPE,
				(payload, context) -> apply(context.player(), payload));
	}

	/** Whether blocks of this kind can wear that model: none, a built-in signal head, or a pack model of the kind. */
	static boolean fits(int kind, String model) {
		if (model.isEmpty()) {
			return true;
		}
		if (kind == LookPayload.SIGNAL && model.startsWith(msr3.railmod.station.SignalKinds.PREFIX)) {
			return msr3.railmod.station.SignalKinds.get(model.substring(msr3.railmod.station.SignalKinds.PREFIX.length())) != null;
		}
		RtmMachine machine = RtmPacks.machines().get(model);
		RtmMachine.Kind wanted = switch (kind) {
			case LookPayload.GATE -> RtmMachine.Kind.TURNSTILE;
			case LookPayload.MACHINE -> RtmMachine.Kind.VENDOR;
			case LookPayload.DOOR -> RtmMachine.Kind.PLATFORM_DOOR;
			case LookPayload.SIGNAL -> RtmMachine.Kind.SIGNAL;
			default -> null;
		};
		return machine != null && machine.kind() == wanted;
	}

	/** Dresses a block that has just been placed in the model chosen for it. */
	static void wear(net.minecraft.server.level.ServerLevel level, BlockPos pos, String model) {
		BlockState state = level.getBlockState(pos);
		int kind = kindOf(state);
		if (model.isEmpty() || kind < 0 || !fits(kind, model) || !(level.getBlockEntity(pos) instanceof MachineEntity entity)) {
			return;
		}
		entity.setModel(model);
		BlockState next = state.setValue(CUSTOM, true);
		level.setBlock(pos, next, Block.UPDATE_ALL);
		level.sendBlockUpdated(pos, state, next, Block.UPDATE_ALL);
		if (state.getBlock() instanceof StationBlock block) {
			block.refresh(level, pos, entity);
		}
	}

	/** What kind of settings the block has, or -1. */
	static int kindOf(BlockState state) {
		if (state.getBlock() instanceof GateBlock) {
			return LookPayload.GATE;
		}
		if (state.getBlock() instanceof MachineBlock) {
			return LookPayload.MACHINE;
		}
		if (state.getBlock() instanceof StationBlock block) {
			return switch (block.type()) {
				case DOOR -> LookPayload.DOOR;
				case SIGNAL -> LookPayload.SIGNAL;
				case SIGN_A, SIGN_B, ROUTE_MAP, LINE_SIGN, WAY_SIGN -> LookPayload.SIGN;
				case BOARD_A, BOARD_B -> LookPayload.BOARD;
			};
		}
		return -1;
	}

	/** Opens the screen if the player may change this block; false otherwise. */
	public static boolean open(ServerPlayer player, BlockPos pos, BlockState state) {
		if (!RailPermissions.can(player, RailPermissions.TRACK_EDIT)
				|| !(player.serverLevel().getBlockEntity(pos) instanceof MachineEntity entity)
				|| kindOf(state) < 0) {
			return false;
		}
		int mode = state.getBlock() instanceof GateBlock ? state.getValue(GateBlock.MODE).ordinal() : -1;
		ServerPlayNetworking.send(player, new LookPayload(pos, kindOf(state), entity.model(), mode,
				entity.link() == null ? LookPayload.NONE : entity.link(), entity.kana(), entity.romaji(), entity.more()));
		return true;
	}

	public static void apply(ServerPlayer player, LookPayload look) {
		BlockPos pos = look.pos();
		var level = player.serverLevel();
		if (!level.isLoaded(pos) || player.distanceToSqr(pos.getCenter()) > 144
				|| !RailPermissions.can(player, RailPermissions.TRACK_EDIT)
				|| !(level.getBlockEntity(pos) instanceof MachineEntity entity)) {
			return;
		}
		BlockState state = level.getBlockState(pos);
		int kind = kindOf(state);
		if (kind < 0) {
			return;
		}
		boolean builtIn = kind == LookPayload.SIGNAL && look.model().startsWith(msr3.railmod.station.SignalKinds.PREFIX)
				&& msr3.railmod.station.SignalKinds.get(look.model().substring(msr3.railmod.station.SignalKinds.PREFIX.length())) != null;
		if (!look.model().isEmpty() && !builtIn) {
			RtmMachine machine = RtmPacks.machines().get(look.model());
			RtmMachine.Kind wanted = switch (kind) {
				case LookPayload.GATE -> RtmMachine.Kind.TURNSTILE;
				case LookPayload.MACHINE -> RtmMachine.Kind.VENDOR;
				case LookPayload.DOOR -> RtmMachine.Kind.PLATFORM_DOOR;
				case LookPayload.SIGNAL -> RtmMachine.Kind.SIGNAL;
				default -> null;
			};
			if (machine == null || machine.kind() != wanted) {
				return;
			}
		}
		// a link must point at a marker of the right kind; nil clears it
		UUID link = look.link().equals(LookPayload.NONE) ? null : look.link();
		if (link != null) {
			var marker = NetworkData.get(level).network().marker(link);
			boolean fits = kind == LookPayload.SIGNAL ? marker instanceof SignalMarker : marker instanceof StationMarker;
			if (!fits) {
				return;
			}
		}
		entity.setModel(look.model());
		if (kind == LookPayload.BOARD) {
			entity.setMore(look.more().stream()
					.filter(id -> NetworkData.get(level).network().marker(id) instanceof StationMarker).toList());
		}
		if (kind == LookPayload.DOOR || kind == LookPayload.SIGNAL || kind == LookPayload.SIGN
				|| kind == LookPayload.BOARD) {
			entity.setLink(link);
		}
		if (kind == LookPayload.SIGN) {
			entity.setTexts(clean(look.kana()), clean(look.romaji()));
		}
		BlockState next = state.setValue(CUSTOM, !look.model().isEmpty());
		if (kind == LookPayload.GATE && look.mode() >= 0 && look.mode() < GateBlock.Mode.values().length) {
			next = next.setValue(GateBlock.MODE, GateBlock.Mode.values()[look.mode()]);
		}
		level.setBlock(pos, next, Block.UPDATE_ALL);
		level.sendBlockUpdated(pos, state, next, Block.UPDATE_ALL);
		if (state.getBlock() instanceof StationBlock block) {
			block.refresh(level, pos, entity);
		}
	}

	private static String clean(String text) {
		String stripped = text.strip();
		return stripped.length() > 40 ? stripped.substring(0, 40) : stripped;
	}
}
