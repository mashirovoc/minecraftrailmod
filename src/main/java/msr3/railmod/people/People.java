package msr3.railmod.people;

import msr3.railmod.RailMod;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;

public final class People {
	private static final ResourceKey<EntityType<?>> KEY = ResourceKey.create(Registries.ENTITY_TYPE,
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "passenger"));
	public static final EntityType<PassengerEntity> PASSENGER = Registry.register(BuiltInRegistries.ENTITY_TYPE, KEY,
			EntityType.Builder.<PassengerEntity>of(PassengerEntity::new, MobCategory.MISC)
					.sized(0.6f, 1.8f).noSummon().clientTrackingRange(8).updateInterval(2).build(KEY));
	public static final Item WALK_TOOL = item("walk_tool", null);
	public static final Item ENTRANCE_MARKER = item("entrance_marker", WalkGraph.Kind.ENTRANCE);
	public static final Item WAIT_MARKER = item("wait_marker", WalkGraph.Kind.WAIT);

	private People() {
	}

	private static Item item(String name, WalkGraph.Kind kind) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, name));
		return Registry.register(BuiltInRegistries.ITEM, key, new WalkItem(new Item.Properties().setId(key).stacksTo(1), kind));
	}

	public static void register() {
		FabricDefaultAttributeRegistry.register(PASSENGER, Mob.createMobAttributes());
		Crowd.register();
	}
}
