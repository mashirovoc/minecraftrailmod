package msr3.railmod.client.render;

import msr3.railmod.fare.MachineEntity;
import msr3.railmod.station.StationBlock;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Tells whether a signal head block stands at a signal marker, so that the mod's own post and
 * lamp are not drawn twice. Looked up once in a while per marker, not every frame.
 */
final class HeadCheck {
	private record Result(long time, boolean found) {
	}

	private static final Map<UUID, Result> CACHE = new HashMap<>();

	private HeadCheck() {
	}

	static void clear() {
		CACHE.clear();
	}

	static boolean has(ClientLevel level, UUID marker, double x, double y, double z) {
		Result known = CACHE.get(marker);
		long now = level.getGameTime();
		if (known != null && now - known.time() < 40) {
			return known.found();
		}
		boolean found = false;
		BlockPos centre = BlockPos.containing(x, y, z);
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		search:
		for (int dx = -10; dx <= 10; dx++) {
			for (int dz = -10; dz <= 10; dz++) {
				for (int dy = -3; dy <= 6; dy++) {
					at.set(centre.getX() + dx, centre.getY() + dy, centre.getZ() + dz);
					BlockState state = level.getBlockState(at);
					if (state.getBlock() instanceof StationBlock block && block.type() == StationBlock.Type.SIGNAL
							&& level.getBlockEntity(at) instanceof MachineEntity entity
							&& entity.info().hasUUID("signal") && entity.info().getUUID("signal").equals(marker)) {
						found = true;
						break search;
					}
				}
			}
		}
		CACHE.put(marker, new Result(now, found));
		return found;
	}
}
