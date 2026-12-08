package msr3.railmod.fare;

import msr3.railmod.permission.RailPermissions;
import msr3.railmod.rtm.RtmPacks;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** Choosing the look (and gate mode) of a placed block; builders only. */
public final class Looks {
	/** Set while a pack model is worn: the block's own model is then not drawn. */
	public static final BooleanProperty CUSTOM = BooleanProperty.create("custom");

	private Looks() {
	}

	public static void register() {
		PayloadTypeRegistry.playS2C().register(LookPayload.TYPE, LookPayload.CODEC);
		PayloadTypeRegistry.playS2C().register(GateSoundPayload.TYPE, GateSoundPayload.CODEC);
		PayloadTypeRegistry.playC2S().register(LookPayload.TYPE, LookPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(LookPayload.TYPE,
				(payload, context) -> apply(context.player(), payload));
	}

	/** Opens the screen if the player may change this block; false otherwise. */
	static boolean open(ServerPlayer player, BlockPos pos, BlockState state) {
		if (!RailPermissions.can(player, RailPermissions.TRACK_EDIT)
				|| !(player.serverLevel().getBlockEntity(pos) instanceof MachineEntity entity)) {
			return false;
		}
		int mode = state.getBlock() instanceof GateBlock ? state.getValue(GateBlock.MODE).ordinal() : -1;
		ServerPlayNetworking.send(player, new LookPayload(pos, entity.model(), mode));
		return true;
	}

	public static void apply(ServerPlayer player, LookPayload look) {
		BlockPos pos = look.pos();
		var level = player.serverLevel();
		if (!level.isLoaded(pos) || player.distanceToSqr(pos.getCenter()) > 64
				|| !RailPermissions.can(player, RailPermissions.TRACK_EDIT)
				|| !(level.getBlockEntity(pos) instanceof MachineEntity entity)) {
			return;
		}
		BlockState state = level.getBlockState(pos);
		boolean gate = state.getBlock() instanceof GateBlock;
		if (!look.model().isEmpty()) {
			var machine = RtmPacks.machines().get(look.model());
			if (machine == null || machine.gate() != gate) {
				return;
			}
		}
		entity.setModel(look.model());
		BlockState next = state.setValue(CUSTOM, !look.model().isEmpty());
		if (gate && look.mode() >= 0 && look.mode() < GateBlock.Mode.values().length) {
			next = next.setValue(GateBlock.MODE, GateBlock.Mode.values()[look.mode()]);
		}
		level.setBlock(pos, next, Block.UPDATE_ALL);
		level.sendBlockUpdated(pos, state, next, Block.UPDATE_ALL);
	}
}
