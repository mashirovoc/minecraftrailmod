package msr3.railmod.station;

import msr3.railmod.fare.MachineEntity;
import msr3.railmod.rtm.MqoParser;
import msr3.railmod.rtm.ModelData;
import msr3.railmod.rtm.ObjParser;
import msr3.railmod.rtm.PackFiles;
import msr3.railmod.rtm.RtmMachine;
import msr3.railmod.rtm.RtmPacks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A platform door model is often several blocks wide but is one block of the world. The
 * blocks beside it that it covers hold invisible parts, so that the whole width stops
 * people (and opens with it).
 */
public final class DoorParts {
	/** A door model can be a whole car long (about 20 m), so up to this many blocks each side. */
	private static final int MAX_SIDE = 13;
	private static final Map<String, int[]> SPANS = new ConcurrentHashMap<>();

	private DoorParts() {
	}

	public static void forget() {
		SPANS.clear();
	}

	/** Blocks the model covers to its left and right (in its own frame), from its geometry. */
	private static int[] span(RtmMachine machine) {
		return SPANS.computeIfAbsent(machine.id(), id -> {
			try {
				String text = PackFiles.text(PackFiles.read(machine.pack(), machine.model().modelFile()));
				ModelData model = machine.model().modelFile().toLowerCase(Locale.ROOT).endsWith(".obj")
						? ObjParser.parse(text) : MqoParser.parse(text);
				double low = 0;
				double high = 0;
				for (ModelData.Face face : model.faces()) {
					for (var corner : face.corners()) {
						low = Math.min(low, corner.x());
						high = Math.max(high, corner.x());
					}
				}
				// a block is 1 m wide and the model's origin is in the middle of the block
				return new int[] {Math.min(MAX_SIDE, (int) Math.ceil(-low - 0.5 - 0.05)),
						Math.min(MAX_SIDE, (int) Math.ceil(high - 0.5 - 0.05))};
			} catch (IOException | RuntimeException e) {
				return new int[] {0, 0};
			}
		});
	}

	/** Local +x of a door block, in the world. */
	private static Direction right(BlockState state) {
		return state.getValue(BlockStateProperties.HORIZONTAL_FACING).getCounterClockWise();
	}

	/** Puts parts where the model needs them and brings their open state in line. */
	public static void sync(ServerLevel level, BlockPos pos, BlockState state, MachineEntity entity) {
		RtmMachine machine = RtmPacks.machines().get(entity.model());
		int[] span = machine == null ? new int[] {0, 0} : span(machine);
		Direction right = right(state);
		for (int offset = -MAX_SIDE; offset <= MAX_SIDE; offset++) {
			if (offset == 0) {
				continue;
			}
			BlockPos at = pos.relative(right, offset);
			boolean wanted = offset < 0 ? -offset <= span[0] : offset <= span[1];
			BlockState there = level.getBlockState(at);
			if (wanted && (there.isAir() || there.getBlock() instanceof DoorPartBlock)) {
				BlockState part = StationBlocks.PLATFORM_DOOR_PART.defaultBlockState()
						.setValue(BlockStateProperties.HORIZONTAL_FACING, state.getValue(BlockStateProperties.HORIZONTAL_FACING))
						.setValue(StationBlock.OPEN, state.getValue(StationBlock.OPEN));
				if (!there.equals(part)) {
					level.setBlock(at, part, Block.UPDATE_ALL);
				}
			} else if (!wanted && there.getBlock() instanceof DoorPartBlock) {
				level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			}
		}
	}

	public static void remove(ServerLevel level, BlockPos pos, BlockState state) {
		Direction right = right(state);
		for (int offset = -MAX_SIDE; offset <= MAX_SIDE; offset++) {
			BlockPos at = pos.relative(right, offset);
			if (offset != 0 && level.getBlockState(at).getBlock() instanceof DoorPartBlock) {
				level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			}
		}
	}
}
