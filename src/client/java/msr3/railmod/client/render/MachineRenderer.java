package msr3.railmod.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import com.mojang.math.Axis;
import msr3.railmod.RailMod;
import msr3.railmod.fare.GateBlock;
import msr3.railmod.fare.Looks;
import msr3.railmod.fare.MachineEntity;
import msr3.railmod.rtm.PackFiles;
import msr3.railmod.rtm.RtmMachine;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.rtm.ScriptHost;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Draws a gate or machine that wears a pack model. */
public final class MachineRenderer implements BlockEntityRenderer<MachineEntity> {
	private record Pose(String model, boolean open) {
	}

	/** What each model's script draws, closed and open: it does not change otherwise. */
	private static final Map<Pose, Optional<List<ScriptHost.Draw>>> DRAWS = new HashMap<>();

	private static final ResourceLocation FLAP =
			ResourceLocation.fromNamespaceAndPath(RailMod.MOD_ID, "textures/block/gate_flap.png");

	public MachineRenderer(BlockEntityRendererProvider.Context context) {
	}

	public static void clear() {
		DRAWS.clear();
	}

	@Override
	public void render(MachineEntity entity, float partialTick, PoseStack matrices, MultiBufferSource consumers,
			int light, int overlay) {
		BlockState state = entity.getBlockState();
		if (!state.hasProperty(Looks.CUSTOM) || !state.getValue(Looks.CUSTOM)) {
			return;
		}
		RtmMachine machine = RtmPacks.machines().get(entity.model());
		boolean open = state.hasProperty(GateBlock.OPEN) && state.getValue(GateBlock.OPEN);
		if (machine != null) {
			matrices.pushPose();
			matrices.translate(0.5, 0, 0.5);
			matrices.mulPose(Axis.YP.rotationDegrees(-state.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot()));
			var draws = DRAWS.computeIfAbsent(new Pose(machine.id(), open), p -> draws(machine, open)).orElse(null);
			boolean drawn = PackModels.renderMachine(machine, draws, matrices, consumers, light);
			if (drawn && !open && machine.gate() && !PackModels.hasDoors(machine)) {
				flaps(matrices, consumers, light);
			}
			matrices.popPose();
			if (drawn) {
				return;
			}
		}
		// this client does not have the pack: show the mod's own block
		Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state.setValue(Looks.CUSTOM, false), matrices,
				consumers, light, overlay);
	}

	/** For pack gates without door parts, so that a closed gate does not block unseen. */
	private static void flaps(PoseStack matrices, MultiBufferSource consumers, int light) {
		VertexConsumer buffer = consumers.getBuffer(RenderType.entityCutoutNoCull(FLAP));
		var pose = matrices.last();
		for (float[] x : new float[][] {{-0.34f, -0.02f}, {0.02f, 0.34f}}) {
			float[][] corners = {{x[0], 0.75f, 0, 0}, {x[0], 0.45f, 0, 1}, {x[1], 0.45f, 1, 1}, {x[1], 0.75f, 1, 0}};
			for (float[] c : corners) {
				buffer.addVertex(pose, c[0], c[1], 0).setColor(0xFFFFFFFF).setUv(c[2], c[3])
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 0, 1);
			}
		}
	}

	private static Optional<List<ScriptHost.Draw>> draws(RtmMachine machine, boolean open) {
		if (machine.renderScript().isEmpty()) {
			return Optional.empty();
		}
		try {
			ScriptHost host = new ScriptHost(PackFiles.text(PackFiles.read(machine.pack(), machine.renderScript())));
			int[] data = new int[16];
			// these scripts swing the doors across the passage while the count is above zero
			data[15] = open ? 0 : 1;
			List<ScriptHost.Draw> draws = host.frame(new ScriptHost.State(0, 0, data, 0, 0));
			if (host.failure() != null) {
				RailMod.LOGGER.warn("Script {} switched off: {}", machine.renderScript(), host.failure());
			}
			return Optional.ofNullable(draws);
		} catch (IOException e) {
			RailMod.LOGGER.warn("Cannot read script {}: {}", machine.renderScript(), e.toString());
			return Optional.empty();
		}
	}
}
