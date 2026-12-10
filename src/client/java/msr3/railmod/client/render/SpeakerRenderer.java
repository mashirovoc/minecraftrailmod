package msr3.railmod.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.sound.SpeakerBlock;
import msr3.railmod.sound.SpeakerEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/** A speaker: its pack model, or else only a mark for whoever holds one of the mod's items. */
public final class SpeakerRenderer implements BlockEntityRenderer<SpeakerEntity> {
	public SpeakerRenderer(BlockEntityRendererProvider.Context context) {
	}

	@Override
	public void render(SpeakerEntity speaker, float partialTick, PoseStack matrices, MultiBufferSource consumers,
			int light, int overlay) {
		var machine = RtmPacks.machines().get(speaker.model());
		matrices.pushPose();
		matrices.translate(0.5, 0, 0.5);
		if (machine != null) {
			PackModels.renderMachine(machine, null, matrices, consumers, light);
		} else {
			var player = Minecraft.getInstance().player;
			if (player != null && SpeakerBlock.holdsOurs(player)) {
				StationRenderer.box(matrices, consumers, 0xF000F0, 0xFF40C8F0, -0.2, 0.3, -0.2, 0.2, 0.7, 0.2);
				StationRenderer.box(matrices, consumers, 0xF000F0, 0xFF102030, -0.1, 0.4, -0.22, 0.1, 0.6, 0.22);
			}
		}
		matrices.popPose();
	}
}
