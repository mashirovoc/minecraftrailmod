package msr3.railmod.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import msr3.railmod.client.ClientTrack;
import msr3.railmod.fare.Looks;
import msr3.railmod.fare.MachineEntity;
import msr3.railmod.rtm.RtmMachine;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.rtm.ScriptHost;
import msr3.railmod.station.StationBlock;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Draws name signs, departure boards, platform doors and signal heads. The front is local +z. */
public final class StationRenderer implements BlockEntityRenderer<MachineEntity> {
	private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
	private static final int[] LAMPS = {0xFFFF2020, 0xFFFFA800, 0xFFFFD000, 0xFF90E000, 0xFF30E060, 0xFF20FFB0};

	private record SignalKey(String model, int level) {
	}

	/** What a pack signal's script draws for each aspect; it does not change otherwise. */
	private static final Map<SignalKey, java.util.Optional<List<ScriptHost.Draw>>> SIGNALS = new HashMap<>();

	private final Font font;

	public StationRenderer(BlockEntityRendererProvider.Context context) {
		this.font = context.getFont();
	}

	public static void clear() {
		SIGNALS.clear();
	}

	@Override
	public void render(MachineEntity entity, float partialTick, PoseStack matrices, MultiBufferSource consumers,
			int light, int overlay) {
		BlockState state = entity.getBlockState();
		if (!(state.getBlock() instanceof StationBlock block)) {
			return;
		}
		var camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
		double away = camera.distanceTo(entity.getBlockPos().getCenter());
		PanelDraw.step = Math.min(0.012, 0.0015 + away * 0.00015);
		Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
		matrices.pushPose();
		matrices.translate(0.5, 0, 0.5);
		matrices.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
		int full = 0xF000F0;
		switch (block.type()) {
			case SIGN_A, SIGN_B -> {
				matrices.translate(0, 0, 0.35);
				if (block.type() == StationBlock.Type.SIGN_A) {
					Displays.signA(matrices, consumers, font, full, 1.62, entity.info(), entity.kana(), entity.romaji());
				} else {
					Displays.signB(matrices, consumers, font, full, 1.62, entity.info(), entity.kana(), entity.romaji());
				}
			}
			case BOARD_A, BOARD_B -> {
				matrices.translate(0, 0, 0.35);
				if (block.type() == StationBlock.Type.BOARD_A) {
					Displays.boardA(matrices, consumers, font, 1.62, entity.info());
				} else {
					Displays.boardB(matrices, consumers, font, 1.62, entity.info());
				}
			}
			case ROUTE_MAP, LINE_SIGN, WAY_SIGN -> {
				matrices.translate(0, 0, 0.35);
				if (block.type() == StationBlock.Type.ROUTE_MAP) {
					GuideSigns.routeMap(matrices, consumers, font, full, entity.info());
				} else if (block.type() == StationBlock.Type.LINE_SIGN) {
					GuideSigns.lineSign(matrices, consumers, font, full, entity.info());
				} else {
					GuideSigns.waySign(matrices, consumers, font, full, entity.info());
				}
			}
			case DOOR -> door(entity, state, partialTick, matrices, consumers, light);
			case SIGNAL -> signal(entity, matrices, consumers, light);
		}
		matrices.popPose();
	}

	@Override
	public boolean shouldRenderOffScreen(MachineEntity entity) {
		return true;
	}

	@Override
	public int getViewDistance() {
		return 96;
	}


	static void box(PoseStack matrices, MultiBufferSource consumers, int light, int color, double x0, double y0,
			double z0, double x1, double y1, double z1) {
		VertexConsumer buffer = consumers.getBuffer(RenderType.entityCutoutNoCull(WHITE));
		var pose = matrices.last();
		float[][][] faces = {
				{{(float) x0, (float) y1, (float) z0}, {(float) x0, (float) y1, (float) z1}, {(float) x1, (float) y1, (float) z1}, {(float) x1, (float) y1, (float) z0}},
				{{(float) x0, (float) y0, (float) z0}, {(float) x1, (float) y0, (float) z0}, {(float) x1, (float) y0, (float) z1}, {(float) x0, (float) y0, (float) z1}},
				{{(float) x0, (float) y0, (float) z0}, {(float) x0, (float) y1, (float) z0}, {(float) x1, (float) y1, (float) z0}, {(float) x1, (float) y0, (float) z0}},
				{{(float) x0, (float) y0, (float) z1}, {(float) x1, (float) y0, (float) z1}, {(float) x1, (float) y1, (float) z1}, {(float) x0, (float) y1, (float) z1}},
				{{(float) x0, (float) y0, (float) z0}, {(float) x0, (float) y0, (float) z1}, {(float) x0, (float) y1, (float) z1}, {(float) x0, (float) y1, (float) z0}},
				{{(float) x1, (float) y0, (float) z0}, {(float) x1, (float) y1, (float) z0}, {(float) x1, (float) y1, (float) z1}, {(float) x1, (float) y0, (float) z1}}};
		float[][] normals = {{0, 1, 0}, {0, -1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
		for (int f = 0; f < 6; f++) {
			for (float[] p : faces[f]) {
				buffer.addVertex(pose, p[0], p[1], p[2]).setColor(color).setUv(0.5f, 0.5f)
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
						.setNormal(pose, normals[f][0], normals[f][1], normals[f][2]);
			}
		}
	}

	// --- platform door ---

	private void door(MachineEntity entity, BlockState state, float partialTick, PoseStack matrices,
			MultiBufferSource consumers, int light) {
		boolean open = state.getValue(StationBlock.OPEN);
		// the leaves take about three seconds
		float now = (entity.getLevel() == null ? 0 : entity.getLevel().getGameTime()) + partialTick;
		float step = entity.openedTime == 0 ? 0 : Math.max(0, now - entity.openedTime) / 60f;
		entity.openedTime = now;
		entity.opened = Math.max(0, Math.min(1, entity.opened + (open ? step : -step)));
		RtmMachine machine = RtmPacks.machines().get(entity.model());
		if (state.getValue(Looks.CUSTOM) && machine != null && machine.kind() == RtmMachine.Kind.PLATFORM_DOOR
				&& PackModels.renderDoor(machine, entity.opened, matrices, consumers, light)) {
			return;
		}
		// the mod's own door: a frame and two glass leaves
		PanelDraw p = new PanelDraw(matrices, consumers, font, light, -0.5, 1.5, 100);
		p.rect(0, 0, 100, 4, 0xFF303438);
		p.rect(0, 146, 100, 150, 0xFF303438);
		p.rect(0, 0, 4, 150, 0xFF303438);
		p.rect(96, 0, 100, 150, 0xFF303438);
		double slide = entity.opened * 42;
		p.rect(4 - slide, 4, 50 - slide, 146, 0x907FB8D8);
		p.rect(50 + slide, 4, 96 + slide, 146, 0x907FB8D8);
		p.rect(48 - slide, 4, 52 - slide, 146, 0xFF202428);
		p.rect(48 + slide, 4, 52 + slide, 146, 0xFF202428);
	}

	// --- signal head ---

	private void signal(MachineEntity entity, PoseStack matrices, MultiBufferSource consumers, int light) {
		UUID marker = entity.info().hasUUID("signal") ? entity.info().getUUID("signal") : null;
		int aspect = marker == null ? 0 : ClientTrack.aspect(marker);
		RtmMachine machine = RtmPacks.machines().get(entity.model());
		if (machine != null && machine.kind() == RtmMachine.Kind.SIGNAL) {
			var draws = SIGNALS.computeIfAbsent(new SignalKey(machine.id(), aspect), key -> drawsOf(machine, key.level()))
					.orElse(null);
			if (draws != null) {
				// the pack's model is the head only: it sits on a mast of the mod's own
				box(matrices, consumers, light, 0xFF505050, -0.05, 0, -0.05, 0.05, 2.9, 0.05);
				matrices.pushPose();
				matrices.translate(0, 2.35, 0);
				boolean drawn = PackModels.renderMachine(machine, draws, matrices, consumers, light, LAMPS[Math.max(0, Math.min(5, aspect))]);
				matrices.popPose();
				if (drawn) {
					return;
				}
			}
		}
		drawHead(matrices, consumers, light, msr3.railmod.station.SignalKinds.of(entity.model()), aspect);
	}

	/** The mod's own signal head of a kind: a post, the housing and the lamps, the lit ones glowing. */
	private void drawHead(PoseStack matrices, MultiBufferSource consumers, int light, msr3.railmod.station.SignalKinds.Kind kind,
			int aspect) {
		double[][] places;
		double width;
		double height;
		double radius;
		switch (kind.shape()) {
			case "shunt" -> {
				width = 50;
				height = 44;
				radius = 8;
				places = new double[][] {{25, 11}, {11, 33}, {39, 33}};
			}
			case "guide" -> {
				width = 44;
				height = 58;
				radius = 8;
				places = new double[][] {{30, 13}, {14, 45}};
			}
			case "relay" -> {
				width = 72;
				height = 72;
				radius = 7;
				places = new double[][] {{36, 36}, {22, 14}, {50, 14}, {11, 40}, {61, 40}, {36, 60}};
			}
			default -> {
				int n = kind.colors().length();
				width = 32;
				height = n * 27 + 6;
				radius = 9;
				places = new double[n][];
				for (int i = 0; i < n; i++) {
					places[i] = new double[] {16, 9 + i * 27};
				}
			}
		}
		double top = 2.74;
		double w = width / 100;
		double h = height / 100;
		box(matrices, consumers, light, 0xFF505050, -0.04, 0, -0.04, 0.04, top - h / 2, 0.04);
		box(matrices, consumers, light, 0xFF181818, -w / 2, top - h, -0.06, w / 2, top, 0.07);
		// the lamps sit just in front of the housing, not inside it
		matrices.pushPose();
		matrices.translate(0, 0, 0.072);
		PanelDraw dim = new PanelDraw(matrices, consumers, font, light, -w / 2, top, 100);
		PanelDraw glow = new PanelDraw(matrices, consumers, font, 0xF000F0, -w / 2, top, 100);
		for (int i = 0; i < places.length; i++) {
			boolean lit = kind.lit(aspect, i);
			int color = switch (kind.colors().charAt(i)) {
				case 'R' -> LAMPS[0];
				case 'Y' -> LAMPS[2];
				case 'G' -> LAMPS[4];
				default -> 0xFFFFE8B0;
			};
			(lit ? glow : dim).circle(places[i][0], places[i][1], radius, lit ? color : 0xFF303030);
		}
		matrices.popPose();
	}

	private static java.util.Optional<List<ScriptHost.Draw>> drawsOf(RtmMachine machine, int aspect) {
		if (machine.renderScript().isEmpty()) {
			return java.util.Optional.empty();
		}
		try {
			ScriptHost host = new ScriptHost(msr3.railmod.rtm.PackFiles.text(
					msr3.railmod.rtm.PackFiles.read(machine.pack(), machine.renderScript())), machine.id());
			int[] data = new int[16];
			// RTM counts 1 stop up to 5 clear; this mod 0 up to 4
			data[14] = aspect + 1;
			double[] config = {machine.bodyPos().x(), machine.bodyPos().y(), machine.bodyPos().z(), 0};
			return java.util.Optional.ofNullable(host.frame(new ScriptHost.State(0, 0, data, 0, 0, config)));
		} catch (java.io.IOException e) {
			return java.util.Optional.empty();
		}
	}
}
