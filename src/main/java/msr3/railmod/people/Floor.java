package msr3.railmod.people;

import msr3.railmod.track.Vec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Where one can stand: people walk on the ground and never climb or drop a metre or more at once. */
final class Floor {
	private Floor() {
	}

	/** The top of the ground at (x, z) less than a metre above or below y, or NaN when there is none. */
	static double at(ServerLevel level, double x, double y, double z) {
		for (int block = (int) Math.floor(y + 0.99); block >= (int) Math.floor(y - 1.2); block--) {
			BlockPos pos = BlockPos.containing(x, block, z);
			VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
			if (!shape.isEmpty()) {
				double top = block + shape.max(Direction.Axis.Y);
				// something in the way that is too high is a wall
				return top - y < 0.999 && y - top < 0.999 ? top : Double.NaN;
			}
		}
		return Double.NaN;
	}

	/** Whether the straight way from one point to another has no step of a metre or more. */
	static boolean walkable(ServerLevel level, Vec from, Vec to) {
		double y = from.y();
		int pieces = Math.max(1, (int) Math.ceil(Math.hypot(to.x() - from.x(), to.z() - from.z()) / 0.4));
		for (int i = 1; i <= pieces; i++) {
			y = at(level, from.x() + (to.x() - from.x()) * i / pieces, y, from.z() + (to.z() - from.z()) * i / pieces);
			if (Double.isNaN(y)) {
				return false;
			}
		}
		return Math.abs(y - to.y()) < 0.999;
	}
}
