package msr3.railmod.vehicle;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Walking about inside a train. The player stays a passenger the whole time, so there is
 * no floor to fall through; only the place within the car changes.
 */
public final class Walking {
	private Walking() {
	}

	public static void register() {
		PayloadTypeRegistry.playC2S().register(WalkPayload.TYPE, WalkPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(WalkPayload.TYPE,
				(payload, context) -> handle(context.player(), payload));
	}

	private static void handle(ServerPlayer player, WalkPayload walk) {
		if (!(player.getVehicle() instanceof Walkable car) || car.isDriver(player)
				|| !(player.serverLevel().getEntity(walk.car()) instanceof Walkable target)) {
			return;
		}
		if (walk.leave()) {
			// only out through an open doorway
			if (target == car && car.throughDoor(walk.x(), walk.z())) {
				Vec3 beside = car.toWorld(walk.x() > 0 ? 2.3 : -2.3, 1.2, walk.z());
				player.stopRiding();
				player.teleportTo(beside.x, beside.y, beside.z);
			}
			return;
		}
		if (target != car) {
			// through the gangway: only into the car next door
			if (!(car instanceof CarEntity) || !(target instanceof CarEntity)
					|| car.self().distanceTo(target.self()) > (car.carLength() + target.carLength()) / 2 + 3) {
				return;
			}
			target.setRider(player.getId(), walk.x(), walk.z(), false);
			player.startRiding(target.self(), true);
		}
		target.setRider(player.getId(), walk.x(), walk.z(), walk.seated());
	}
}
