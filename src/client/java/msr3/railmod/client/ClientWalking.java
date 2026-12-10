package msr3.railmod.client;

import msr3.railmod.vehicle.CarEntity;
import msr3.railmod.vehicle.Walkable;
import msr3.railmod.vehicle.WalkPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * The local player walking in a train: the movement keys move them within the car, the
 * jump key sits down on a near seat or stands up. Also knows where train roofs are.
 */
public final class ClientWalking {
	private static final double SPEED = 0.14;

	private static List<Walkable> cars = List.of();
	private static int car = -1;
	private static CarEntity.Rider place;
	/** Ticks to wait for the server after changing cars. */
	private static int changing;

	private ClientWalking() {
	}

	public static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(ClientWalking::tick);
	}

	/** The height rain stops at above this column, or the lowest int where there is no train. */
	public static int roof(int x, int z) {
		for (Walkable c : cars) {
			if (Math.abs(c.self().getX() - x) > 20 || Math.abs(c.self().getZ() - z) > 20) {
				continue;
			}
			Vec3 local = c.toLocal(new Vec3(x + 0.5, c.self().getY(), z + 0.5));
			if (Math.abs(local.x) < 1.9 && Math.abs(local.z) < c.carLength() / 2 + 0.5) {
				return Mth.ceil(c.self().getY() + c.floorHeight() + 2.4);
			}
		}
		return Integer.MIN_VALUE;
	}

	private static void tick(Minecraft client) {
		if (client.level == null || client.player == null) {
			cars = List.of();
			car = -1;
			return;
		}
		List<Walkable> found = new ArrayList<>();
		client.level.entitiesForRendering().forEach(e -> {
			if (e instanceof Walkable c) {
				found.add(c);
			}
		});
		cars = found;

		var player = client.player;
		if (!(player.getVehicle() instanceof Walkable current) || current.isDriver(player)) {
			if (car >= 0 && client.level.getEntity(car) instanceof Walkable old) {
				old.setOwnRider(-1, null);
			}
			if (--changing <= 0) {
				car = -1;
			}
			return;
		}
		if (current.self().getId() != car) {
			if (changing-- > 0) {
				return;
			}
			if (car >= 0 && client.level.getEntity(car) instanceof Walkable old) {
				old.setOwnRider(-1, null);
			}
			car = current.self().getId();
			current.setOwnRider(-1, null);
			place = current.rider(player.getId());
			// jumps pressed before getting on do not count
			while (client.options.keyJump.consumeClick()) {
			}
		}
		changing = 0;

		var keys = client.options;
		CarEntity.Rider next = place;
		// counted presses, so that a tap between two ticks is not lost
		if (keys.keyJump.consumeClick() && client.screen == null) {
			next = place.seated() ? standUp(current, place) : seat(current, place);
		}

		if (!next.seated() && client.screen == null) {
			int ahead = (keys.keyUp.isDown() ? 1 : 0) - (keys.keyDown.isDown() ? 1 : 0);
			int left = (keys.keyLeft.isDown() ? 1 : 0) - (keys.keyRight.isDown() ? 1 : 0);
			if (ahead != 0 || left != 0) {
				float yaw = player.getYRot() * Mth.DEG_TO_RAD;
				Vec3 world = new Vec3(-Mth.sin(yaw) * ahead + Mth.cos(yaw) * left, 0,
						Mth.cos(yaw) * ahead + Mth.sin(yaw) * left).normalize().scale(SPEED);
				Vec3 step = world.yRot(current.self().getYRot() * Mth.DEG_TO_RAD);
				if (walk(client, current, next, next.x() + step.x, next.z() + step.z)) {
					return;
				}
				next = place;
			}
		}
		if (!next.equals(place) || !next.equals(current.rider(player.getId()))) {
			place = next;
			current.setOwnRider(player.getId(), place);
			ClientPlayNetworking.send(new WalkPayload(car, place.x(), place.z(), place.seated(), false));
		}
		current.setOwnRider(player.getId(), place);
	}

	/** Up from a seat, into the aisle beside it. */
	private static CarEntity.Rider standUp(Walkable current, CarEntity.Rider seated) {
		double[] spot = current.standingPlace(0, seated.z());
		return new CarEntity.Rider((float) spot[0], (float) spot[1], false);
	}

	/** The nearest seat, if one is within reach. */
	private static CarEntity.Rider seat(Walkable current, CarEntity.Rider from) {
		Vec3 here = new Vec3(from.x(), 0, from.z());
		return current.seatPlaces().stream()
				.filter(s -> s.distanceTo(here) < 1.4)
				.min((a, b) -> Double.compare(a.distanceTo(here), b.distanceTo(here)))
				.map(s -> new CarEntity.Rider((float) s.x, (float) s.z, true))
				.orElse(from);
	}

	/** Moves to (x, z), handling doors and gangways; true if the player left this car. */
	private static boolean walk(Minecraft client, Walkable current, CarEntity.Rider from, double x, double z) {
		if (current.throughDoor(x, z)) {
			ClientPlayNetworking.send(new WalkPayload(car, (float) x, (float) z, false, true));
			current.setOwnRider(-1, null);
			changing = 10;
			return true;
		}
		// walls, seats and shut doors: slide along them
		if (!current.canStand(x, z)) {
			if (current.canStand(x, from.z())) {
				z = from.z();
			} else if (current.canStand(from.x(), z)) {
				x = from.x();
			} else {
				x = from.x();
				z = from.z();
			}
		}
		double[] range = current.walkRange();
		if (current instanceof CarEntity && (z < range[0] || z > range[1]) && Math.abs(x) < 0.55 && Math.abs(z) > current.carLength() / 2 - 0.4) {
			Vec3 beyond = current.toWorld(0, 0, z + Math.signum(z) * 1.0);
			for (Walkable other : cars) {
				if (!(other instanceof CarEntity)) {
					continue;
				}
				Vec3 there = other.toLocal(beyond);
				if (other != current && Math.abs(there.x) < 1.5 && Math.abs(there.z) < other.carLength() / 2 + 0.5) {
					double[] theirs = other.walkRange();
					current.setOwnRider(-1, null);
					car = other.self().getId();
					place = new CarEntity.Rider(0, (float) Mth.clamp(there.z, theirs[0], theirs[1]), false);
					other.setOwnRider(client.player.getId(), place);
					ClientPlayNetworking.send(new WalkPayload(car, place.x(), place.z(), false, false));
					changing = 20;
					return true;
				}
			}
		}
		place = new CarEntity.Rider((float) x, (float) Mth.clamp(z, range[0], range[1]), false);
		current.setOwnRider(client.player.getId(), place);
		ClientPlayNetworking.send(new WalkPayload(car, place.x(), place.z(), false, false));
		return false;
	}
}
