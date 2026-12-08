package msr3.railmod.vehicle;

import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.rtm.RtmVehicle;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** The visible, rideable form of one car. The server's train simulation moves it. */
public final class CarEntity extends Entity {
	private static final EntityDataAccessor<Float> LENGTH =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Boolean> DOOR_LEFT =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BOOLEAN);
	private static final EntityDataAccessor<Boolean> DOOR_RIGHT =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BOOLEAN);

	private static final EntityDataAccessor<Integer> DRIVER =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Integer> CAB_END =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);

	private static final EntityDataAccessor<String> MODEL =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.STRING);
	private static final EntityDataAccessor<Boolean> REVERSED =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BOOLEAN);
	/** Height of an RTM model's origin above the track. */
	public static final double MODEL_HEIGHT = 1.25;

	private static final EntityDataAccessor<Float> SPEED =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Integer> NOTCH =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Boolean> LEAD =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.BOOLEAN);

	// client-side door animation for the built-in car, 0 shut to 1 open
	private float leftDoor;
	private float leftDoorBefore;
	private float rightDoor;
	private float rightDoorBefore;

	// the vanilla entity packets round angles to 1.4 degrees, which shows on a 20 m car
	private static final EntityDataAccessor<Float> YAW =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Float> PITCH =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.FLOAT);
	private static final EntityDataAccessor<Integer> END =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);
	private static final EntityDataAccessor<Integer> SIGN =
			SynchedEntityData.defineId(CarEntity.class, EntityDataSerializers.INT);
	private boolean turned;
	// metres rolled along the car's heading, for the wheels (client only)
	private double rolled;
	private double rolledBefore;

	// client-side smoothing of server positions
	private int lerpSteps;
	private double lerpX;
	private double lerpY;
	private double lerpZ;
	private float lerpYaw;
	private float lerpPitch;

	public CarEntity(EntityType<? extends CarEntity> type, Level level) {
		super(type, level);
		this.noPhysics = true;
		setNoGravity(true);
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		builder.define(LENGTH, 20f);
		builder.define(DOOR_LEFT, false);
		builder.define(DOOR_RIGHT, false);
		builder.define(DRIVER, -1);
		builder.define(CAB_END, 1);
		builder.define(MODEL, "");
		builder.define(REVERSED, false);
		builder.define(SPEED, 0f);
		builder.define(NOTCH, 0);
		builder.define(LEAD, false);
		builder.define(YAW, 0f);
		builder.define(PITCH, 0f);
		builder.define(END, 0);
		builder.define(SIGN, 0);
	}

	/** The rider sitting in the cab (entity id or -1), and which end the cab is at (1 or -1). */
	public void setDriver(int entity, int end) {
		entityData.set(DRIVER, entity);
		entityData.set(CAB_END, end);
	}

	/** Pack vehicle id (empty for the built-in car) and whether it is turned round. */
	public void setModel(String model, boolean reversed) {
		entityData.set(MODEL, model);
		entityData.set(REVERSED, reversed);
	}

	public String model() {
		return entityData.get(MODEL);
	}

	public boolean reversed() {
		return entityData.get(REVERSED);
	}

	/** Speed in km/h, notch and whether this car leads, for sounds and animation. */
	public void setMotion(float speed, int notch, boolean lead) {
		entityData.set(SPEED, speed);
		entityData.set(NOTCH, notch);
		entityData.set(LEAD, lead);
	}

	public float speed() {
		return entityData.get(SPEED);
	}

	public int notch() {
		return entityData.get(NOTCH);
	}

	public boolean lead() {
		return entityData.get(LEAD);
	}

	public float doorProgress(boolean left, float partialTick) {
		return left ? Mth.lerp(partialTick, leftDoorBefore, leftDoor) : Mth.lerp(partialTick, rightDoorBefore, rightDoor);
	}

	public void setHeading(float yaw, float pitch) {
		entityData.set(YAW, yaw);
		entityData.set(PITCH, pitch);
	}

	/** end: 1 for the first car, -1 for the last, 0 between; sign is the destination shown. */
	public void setFront(int end, int sign) {
		entityData.set(END, end);
		entityData.set(SIGN, sign);
	}

	public int end() {
		return entityData.get(END);
	}

	public int sign() {
		return entityData.get(SIGN);
	}

	public double rolled(float partialTick) {
		return Mth.lerp((double) partialTick, rolledBefore, rolled);
	}

	public float carLength() {
		return entityData.get(LENGTH);
	}

	public void setCarLength(float length) {
		entityData.set(LENGTH, length);
	}

	public boolean doorOpen(boolean left) {
		return entityData.get(left ? DOOR_LEFT : DOOR_RIGHT);
	}

	public void setDoors(boolean left, boolean right) {
		entityData.set(DOOR_LEFT, left);
		entityData.set(DOOR_RIGHT, right);
	}

	@Override
	public void tick() {
		super.tick();
		if (level().isClientSide) {
			leftDoorBefore = leftDoor;
			rightDoorBefore = rightDoor;
			leftDoor = Mth.approach(leftDoor, doorOpen(true) ? 1 : 0, 1 / 24f);
			rightDoor = Mth.approach(rightDoor, doorOpen(false) ? 1 : 0, 1 / 24f);
		}
		if (level().isClientSide) {
			float yaw = entityData.get(YAW);
			float pitch = entityData.get(PITCH);
			float part = turned ? 0.5f : 1;
			turned = true;
			setYRot(getYRot() + Mth.wrapDegrees(yaw - getYRot()) * part);
			setXRot(getXRot() + (pitch - getXRot()) * part);
		}
		double fromX = getX();
		double fromZ = getZ();
		if (level().isClientSide && lerpSteps > 0) {
			double t = 1.0 / lerpSteps;
			setPos(getX() + (lerpX - getX()) * t, getY() + (lerpY - getY()) * t, getZ() + (lerpZ - getZ()) * t);
			lerpSteps--;
		}
		if (level().isClientSide) {
			float radians = getYRot() * Mth.DEG_TO_RAD;
			rolledBefore = rolled;
			rolled += -(getX() - fromX) * Mth.sin(radians) + (getZ() - fromZ) * Mth.cos(radians);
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

	@Override
	public double lerpTargetX() {
		return lerpSteps > 0 ? lerpX : getX();
	}

	@Override
	public double lerpTargetY() {
		return lerpSteps > 0 ? lerpY : getY();
	}

	@Override
	public double lerpTargetZ() {
		return lerpSteps > 0 ? lerpZ : getZ();
	}

	@Override
	public float lerpTargetYRot() {
		return lerpSteps > 0 ? lerpYaw : getYRot();
	}

	@Override
	public float lerpTargetXRot() {
		return lerpSteps > 0 ? lerpPitch : getXRot();
	}

	@Override
	public InteractionResult interact(Player player, InteractionHand hand) {
		if (player.isSecondaryUseActive() || !canAddPassenger(player)) {
			return InteractionResult.PASS;
		}
		if (!level().isClientSide) {
			player.startRiding(this);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public boolean isPickable() {
		return !isRemoved();
	}

	@Override
	protected boolean canAddPassenger(Entity passenger) {
		RtmVehicle vehicle = RtmPacks.vehicles().get(model());
		return getPassengers().size() < (vehicle == null ? VehicleSpec.BUILT_IN : vehicle.spec()).seats();
	}

	/** Two rows of seats along the car. */
	@Override
	protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float scale) {
		int seat = Math.max(0, getPassengers().indexOf(passenger));
		RtmVehicle vehicle = RtmPacks.vehicles().get(model());
		int turn = reversed() ? -1 : 1;
		double x = seat % 2 == 0 ? 0.85 : -0.85;
		double y = 1.25;
		double z = (seat / 2) * 1.8 - 6.3;
		if (vehicle != null && !vehicle.seats().isEmpty()) {
			var place = vehicle.seats().get(seat % vehicle.seats().size());
			x = place.x() * turn;
			y = MODEL_HEIGHT + place.y() - 0.2;
			z = place.z() * turn;
		}
		if (passenger.getId() == entityData.get(DRIVER)) {
			if (vehicle != null) {
				// end cars face outwards, so the pack's first cab is the leading one
				x = vehicle.cab().x() * turn;
				y = MODEL_HEIGHT + vehicle.cab().y() + 0.05;
				z = vehicle.cab().z() * turn;
			} else {
				int end = entityData.get(CAB_END);
				x = 0.7 * end;
				y = 1.55;
				z = end * (carLength() / 2 - 1.1);
			}
		}
		return new Vec3(x, y, z).yRot(-getYRot() * Mth.DEG_TO_RAD);
	}

	/** Beside the car, on an open door side if there is one. */
	@Override
	public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
		double side = !doorOpen(true) && doorOpen(false) ? -2.4 : 2.4;
		return position().add(new Vec3(side, 1.2, 0).yRot(-getYRot() * Mth.DEG_TO_RAD));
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

	// Never saved: the train data recreates cars. (EntityType.noSave() would also forbid riding.)
	@Override
	public boolean shouldBeSaved() {
		return false;
	}

	@Override
	public boolean saveAsPassenger(CompoundTag tag) {
		return false;
	}
}
