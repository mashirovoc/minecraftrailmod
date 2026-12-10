package msr3.railmod.road;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** A car or bus. The simulation moves it, unless a player has taken the wheel. */
public final class RoadCarEntity extends Entity implements msr3.railmod.vehicle.Walkable {
	private static final EntityDataAccessor<String> VEHICLE =
			SynchedEntityData.defineId(RoadCarEntity.class, EntityDataSerializers.STRING);
	private static final EntityDataAccessor<Boolean> BUS =
			SynchedEntityData.defineId(RoadCarEntity.class, EntityDataSerializers.BOOLEAN);
	private static final EntityDataAccessor<Integer> PAINT =
			SynchedEntityData.defineId(RoadCarEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Float> LENGTH =
			SynchedEntityData.defineId(RoadCarEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Boolean> DOORS =
			SynchedEntityData.defineId(RoadCarEntity.class, EntityDataSerializers.BOOLEAN);
	private static final EntityDataAccessor<Boolean> BRAKE =
			SynchedEntityData.defineId(RoadCarEntity.class, EntityDataSerializers.BOOLEAN);
	private static final EntityDataAccessor<Boolean> FRONT =
			SynchedEntityData.defineId(RoadCarEntity.class, EntityDataSerializers.BOOLEAN);
	private static final EntityDataAccessor<Integer> DRIVER =
			SynchedEntityData.defineId(RoadCarEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<CompoundTag> RIDERS =
			SynchedEntityData.defineId(RoadCarEntity.class, EntityDataSerializers.COMPOUND_TAG);
	/** The floor above the road: these are low-floor buses. */
	private static final double FLOOR = 0.36;
	private static final double AISLE = 1.0;
	private static final EntityDimensions BUS_SIZE = EntityDimensions.scalable(2.5f, 3.0f);
	private static final double TOP_SPEED = 60 / 3.6;

	private int lerpSteps;
	private double lerpX;
	private double lerpY;
	private double lerpZ;
	private float lerpYaw;
	private float lerpPitch;
	/** Off the roads: it stands, or its driver steers it. */
	private boolean drivable;
	private UUID driver;
	private double speed;
	private boolean jumped;
	private float doorBefore;
	private float door;
	private float frontBefore;
	private float front;
	/** Someone has pressed the button to get off at the next stop. */
	private boolean requested;
	private int ownRider = -1;
	private msr3.railmod.vehicle.CarEntity.Rider ownPlace;
	/** Nobody walks back on in the first moments after getting off: game time by entity id. */
	private final java.util.Map<Integer, Long> left = new java.util.HashMap<>();
	private Vec3 before = Vec3.ZERO;
	/** The tick the driver last had the doors open. */
	private int openedAt = -1000;

	public RoadCarEntity(EntityType<? extends RoadCarEntity> type, Level level) {
		super(type, level);
		noPhysics = true;
	}

	public String vehicle() {
		return entityData.get(VEHICLE);
	}

	public boolean bus() {
		return entityData.get(BUS);
	}

	public int paint() {
		return entityData.get(PAINT);
	}

	public float length() {
		return entityData.get(LENGTH);
	}

	public void setVehicle(String id, boolean bus) {
		entityData.set(VEHICLE, id);
		entityData.set(BUS, bus);
		entityData.set(PAINT, random.nextInt(1 << 20));
		RoadPacks.Size size = id.isEmpty() ? bus ? RoadPacks.Size.BUS : RoadPacks.Size.CAR : RoadPacks.size(id);
		entityData.set(LENGTH, (float) size.length());
		refreshDimensions();
	}

	public boolean doors() {
		return entityData.get(DOORS);
	}

	public boolean braking() {
		return entityData.get(BRAKE);
	}

	/** doors is the middle one; the front one opens with it only when someone wants to get off. */
	public void setSignals(boolean doors, boolean braking) {
		boolean forward = doors && requested;
		if (!doors && frontDoor()) {
			requested = false;
		}
		entityData.set(DOORS, doors);
		entityData.set(FRONT, forward);
		entityData.set(BRAKE, braking);
	}

	public boolean frontDoor() {
		return entityData.get(FRONT);
	}

	public float frontProgress(float partialTick) {
		return Mth.lerp(partialTick, frontBefore, front);
	}

	/** The button to get off; false when it was pressed already. */
	public boolean requestStop() {
		if (requested) {
			return false;
		}
		requested = true;
		return true;
	}

	/** How far the doors are open on screen, 0 to 1. */
	public float doorProgress(float partialTick) {
		return Mth.lerp(partialTick, doorBefore, door);
	}

	public boolean drivable() {
		return drivable;
	}

	public void makeDrivable() {
		drivable = true;
		noPhysics = false;
		speed = 0;
	}

	public boolean isDriver(Player player) {
		return player.getUUID().equals(driver);
	}

	/** False when someone else is driving. A bus out on its route leaves it. */
	public boolean takeOver(Player player) {
		if (!bus() || driver != null && !driver.equals(player.getUUID())) {
			return false;
		}
		if (!drivable) {
			RoadTraffic.takeOver(this);
			makeDrivable();
		}
		driver = player.getUUID();
		entityData.set(DRIVER, player.getId());
		return true;
	}

	public void letGo() {
		driver = null;
		entityData.set(DRIVER, -1);
		speed = 0;
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		builder.define(VEHICLE, "");
		builder.define(BUS, false);
		builder.define(PAINT, 0);
		builder.define(LENGTH, 4.4f);
		builder.define(DOORS, false);
		builder.define(FRONT, false);
		builder.define(DRIVER, -1);
		builder.define(RIDERS, new CompoundTag());
		builder.define(BRAKE, false);
	}

	@Override
	public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
		super.onSyncedDataUpdated(key);
		if (BUS.equals(key)) {
			refreshDimensions();
		}
	}

	@Override
	public EntityDimensions getDimensions(Pose pose) {
		return bus() ? BUS_SIZE : super.getDimensions(pose);
	}

	@Override
	public float maxUpStep() {
		return 1.0f;
	}

	@Override
	public boolean isPickable() {
		return !isRemoved() && bus();
	}

	@Override
	public InteractionResult interact(Player player, InteractionHand hand) {
		if (!bus() || player.getVehicle() != null) {
			return InteractionResult.PASS;
		}
		if (player instanceof ServerPlayer) {
			boolean key = player.getItemInHand(hand).is(Roads.BUS_KEY);
			if (player.isSecondaryUseActive()) {
				if (key && drivable && getPassengers().isEmpty()) {
					discard();
				}
			} else {
				double[] spot = standingPlace(0.5, toLocal(player.position()).z);
				setRider(player.getId(), (float) spot[0], (float) spot[1], false);
				if (player.startRiding(this) && key) {
					takeOver(player);
					player.displayClientMessage(Component.translatable("msr3railmod.road.drive_on"), true);
				}
			}
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected boolean canAddPassenger(Entity passenger) {
		return getPassengers().size() < 24;
	}

	@Override
	public float speed() {
		// km/h, from how far it came this tick
		return (float) (Math.hypot(getX() - before.x, getZ() - before.z) * 72);
	}

	@Override
	public boolean isDriver(Entity entity) {
		return entity.getId() == entityData.get(DRIVER);
	}

	@Override
	public double floorHeight() {
		return FLOOR;
	}

	@Override
	public float carLength() {
		return length();
	}

	@Override
	public Vec3 toLocal(Vec3 world) {
		return world.subtract(position()).yRot(getYRot() * Mth.DEG_TO_RAD);
	}

	@Override
	public Vec3 toWorld(double x, double y, double z) {
		return position().add(new Vec3(x, y, z).yRot(-getYRot() * Mth.DEG_TO_RAD));
	}

	/** Whether z is in an open door. The doors are on the left (+x), the front one first. */
	private boolean openAt(double z) {
		var ways = RoadPacks.doorways(vehicle());
		for (int i = 0; i < ways.size(); i++) {
			boolean open = i == 0 ? frontDoor() : doors();
			if (open && z > ways.get(i)[0] - 0.1 && z < ways.get(i)[1] + 0.1) {
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean canStand(double x, double z) {
		double[] range = walkRange();
		if (z < range[0] || z > range[1]) {
			return false;
		}
		return Math.abs(x) <= AISLE || x > 0 && x < 1.7 && openAt(z);
	}

	@Override
	public boolean throughDoor(double x, double z) {
		return x > 1.35 && openAt(z);
	}

	@Override
	public double[] standingPlace(double x, double z) {
		double[] range = walkRange();
		return new double[] {Mth.clamp(x, -AISLE, AISLE), Mth.clamp(z, range[0], range[1])};
	}

	@Override
	public double[] walkRange() {
		return new double[] {-length() / 2 + 0.7, length() / 2 - 0.8};
	}

	@Override
	public java.util.List<Vec3> seatPlaces() {
		var model = RoadPacks.vehicles().get(vehicle());
		return model == null ? java.util.List.of()
				: model.seats().stream().map(v -> new Vec3(v.x(), 0, v.z())).toList();
	}

	@Override
	public msr3.railmod.vehicle.CarEntity.Rider rider(int entity) {
		if (entity == ownRider && ownPlace != null) {
			return ownPlace;
		}
		CompoundTag all = entityData.get(RIDERS);
		String key = Integer.toString(entity);
		if (!all.contains(key)) {
			return new msr3.railmod.vehicle.CarEntity.Rider(0, 0, false);
		}
		CompoundTag tag = all.getCompound(key);
		return new msr3.railmod.vehicle.CarEntity.Rider(tag.getFloat("x"), tag.getFloat("z"), tag.getBoolean("s"));
	}

	@Override
	public void setRider(int entity, float x, float z, boolean seated) {
		double[] range = walkRange();
		CompoundTag all = entityData.get(RIDERS).copy();
		for (String key : java.util.List.copyOf(all.getAllKeys())) {
			if (getPassengers().stream().noneMatch(p -> Integer.toString(p.getId()).equals(key))) {
				all.remove(key);
			}
		}
		CompoundTag tag = new CompoundTag();
		tag.putFloat("x", Float.isFinite(x) ? (float) Mth.clamp(x, -AISLE, 1.7) : 0);
		tag.putFloat("z", Float.isFinite(z) ? (float) Mth.clamp(z, range[0], range[1]) : 0);
		tag.putBoolean("s", seated);
		all.put(Integer.toString(entity), tag);
		entityData.set(RIDERS, all);
	}

	@Override
	public void setOwnRider(int entity, msr3.railmod.vehicle.CarEntity.Rider place) {
		ownRider = entity;
		ownPlace = place;
	}

	/** Walking into an open door gets on, as with trains. */
	private void boardWalkers() {
		for (Player player : level().players()) {
			if (player.isPassenger() || player.isSpectator() || player.isShiftKeyDown()
					|| left.getOrDefault(player.getId(), 0L) > level().getGameTime()
					|| player.distanceTo(this) > length() / 2 + 3) {
				continue;
			}
			Vec3 at = toLocal(player.position());
			double height = player.getY() - (getY() + FLOOR);
			if (at.x > 0.9 && at.x < 2.6 && height > -1.3 && height < 1.6 && openAt(at.z)) {
				setRider(player.getId(), 0.9f, (float) at.z, false);
				player.startRiding(this);
			}
		}
	}

	@Override
	protected void removePassenger(Entity passenger) {
		super.removePassenger(passenger);
		left.put(passenger.getId(), level().getGameTime() + 50);
	}

	@Override
	public Vec3 getDismountLocationForPassenger(net.minecraft.world.entity.LivingEntity passenger) {
		return toWorld(2.3, 0.3, rider(passenger.getId()).z());
	}

	@Override
	protected void positionRider(Entity passenger, Entity.MoveFunction move) {
		Vec3 at;
		if (isDriver(passenger)) {
			// the driver sits at the front on the right
			at = toWorld(-0.65, FLOOR + 0.35, length() / 2 - 1.2);
		} else {
			var rider = rider(passenger.getId());
			at = toWorld(rider.x(), FLOOR - (rider.seated() ? 0.25 : 0), rider.z());
		}
		move.accept(passenger, at.x, at.y, at.z);
	}

	@Override
	public void tick() {
		before = position();
		super.tick();
		if (level().isClientSide) {
			doorBefore = door;
			door = Mth.clamp(door + (doors() ? 0.05f : -0.05f), 0, 1);
			frontBefore = front;
			front = Mth.clamp(front + (frontDoor() ? 0.05f : -0.05f), 0, 1);
			if (lerpSteps > 0) {
				double t = 1.0 / lerpSteps;
				setPos(getX() + (lerpX - getX()) * t, getY() + (lerpY - getY()) * t, getZ() + (lerpZ - getZ()) * t);
				setYRot((float) (getYRot() + Mth.wrapDegrees(lerpYaw - getYRot()) * t));
				setXRot((float) (getXRot() + (lerpPitch - getXRot()) * t));
				lerpSteps--;
			}
		} else {
			if (drivable) {
				steer();
			}
			if (bus() && (doors() || frontDoor()) && speed() < 1) {
				boardWalkers();
			}
		}
	}

	private void steer() {
		ServerPlayer player = driver == null ? null : ((ServerLevel) level()).getServer().getPlayerList().getPlayer(driver);
		if (driver != null && (player == null || player.getVehicle() != this
				|| !player.getInventory().contains(stack -> stack.is(Roads.BUS_KEY)))) {
			letGo();
			player = null;
		}
		double dt = 0.05;
		if (player == null) {
			speed = 0;
			setSignals(doors(), true);
		} else {
			var input = player.getLastClientInput();
			// the jump key works the doors, only while standing
			if (input.jump() && !jumped && Math.abs(speed) < 0.5) {
				setSignals(!doors(), true);
			}
			jumped = input.jump();
			if (doors()) {
				openedAt = tickCount;
			}
			// it does not move with them open, nor for a moment after they shut
			if (tickCount - openedAt < 40) {
				speed = 0;
			} else if (input.forward()) {
				speed += (speed < 0 ? 4 : 0.8) * dt;
			} else if (input.backward()) {
				// the brake, and from standing the reverse gear
				speed -= (speed > 0 ? 4 : 0.6) * dt;
			} else {
				speed -= Math.signum(speed) * Math.min(Math.abs(speed), 0.4 * dt);
			}
			speed = Mth.clamp(speed, -3, TOP_SPEED);
			setSignals(doors(), Math.abs(speed) < 0.2 || input.backward() && speed > 0);
			double turn = (input.right() ? 1 : 0) - (input.left() ? 1 : 0);
			setYRot((float) (getYRot() + turn * 35 * Mth.clamp(speed / 5, -1, 1) * dt));
			if (tickCount % 5 == 0) {
				player.displayClientMessage(Component.translatable("msr3railmod.road.speed",
						Math.round(Math.abs(speed) * 3.6)), true);
			}
		}
		float yaw = getYRot() * Mth.DEG_TO_RAD;
		double fall = onGround() ? -0.05 : Math.max(-1, getDeltaMovement().y - 0.08);
		setDeltaMovement(new Vec3(-Math.sin(yaw) * speed * dt, fall, Math.cos(yaw) * speed * dt));
		move(MoverType.SELF, getDeltaMovement());
		if (horizontalCollision) {
			speed = 0;
		}
	}

	@Override
	public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps) {
		lerpX = x;
		lerpY = y;
		lerpZ = z;
		lerpYaw = yaw;
		lerpPitch = pitch;
		lerpSteps = 3;
	}

	// never kept with the world (a type that cannot be saved at all could not be ridden)
	@Override
	public boolean shouldBeSaved() {
		return false;
	}

	@Override
	public boolean saveAsPassenger(CompoundTag tag) {
		return false;
	}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		return false;
	}

	@Override
	protected void readAdditionalSaveData(CompoundTag tag) {
	}

	@Override
	protected void addAdditionalSaveData(CompoundTag tag) {
	}
}
