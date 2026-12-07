package msr3.railmod.vehicle;

import msr3.railmod.RailMod;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class RailEntities {
	private static final ResourceKey<EntityType<?>> CAR_KEY = ResourceKey.create(Registries.ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "car"));

	public static final EntityType<CarEntity> CAR = Registry.register(BuiltInRegistries.ENTITY_TYPE, CAR_KEY,
			EntityType.Builder.<CarEntity>of(CarEntity::new, MobCategory.MISC)
					.sized(3.0f, 3.4f)
					.noSummon()
					.clientTrackingRange(16)
					.updateInterval(1)
					.build(CAR_KEY));

	private RailEntities() {
	}

	/** Triggers the static registration. */
	public static void register() {
	}
}
