package msr3.railmod.client.mixin;

import msr3.railmod.client.ClientWalking;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A train's roof stops rain and snow, both the falling streaks and the splashes. */
@Mixin(WeatherEffectRenderer.class)
abstract class WeatherEffectRendererMixin {
	@Redirect(method = "collectColumnInstances", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/Level;getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"))
	private int msr3$rainStopsAtRoofs(Level level, Heightmap.Types type, int x, int z) {
		return Math.max(level.getHeight(type, x, z), ClientWalking.roof(x, z));
	}

	@Redirect(method = "tickRainParticles", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"))
	private BlockPos msr3$splashesOnRoofs(ClientLevel level, Heightmap.Types type, BlockPos pos) {
		BlockPos ground = level.getHeightmapPos(type, pos);
		int roof = ClientWalking.roof(ground.getX(), ground.getZ());
		// no splash at all over a train: one made on the roof would fall in through it
		return roof > ground.getY() ? new BlockPos(ground.getX(), level.getMinY(), ground.getZ()) : ground;
	}
}
