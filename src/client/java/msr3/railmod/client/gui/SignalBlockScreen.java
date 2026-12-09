package msr3.railmod.client.gui;

import msr3.railmod.signal.SignalBlockEditPayload;
import msr3.railmod.signal.SignalBlockPayload;
import msr3.railmod.signal.SignalControlEntity;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * A signal block: the things it reads (linked with the signal link item), and its rules.
 * A rule is a condition such as <code>cross.passes &lt; 30</code>; while it holds it can
 * limit the linked signals and give a redstone signal.
 */
public final class SignalBlockScreen extends Screen {
	private static final String[] CAP = {"制限なし", "停止(赤)", "警戒(YY)", "注意(Y)", "減速(YG)"};
	private static final int[] POWER = {0, 1, 5, 10, 15};
	private static final int ROWS = 6;

	private final BlockPos pos;
	private final List<SignalBlockPayload.LinkInfo> links;
	private final List<String> aliases = new ArrayList<>();
	private final List<SignalControlEntity.Rule> rules = new ArrayList<>();
	private List<String> errors = new ArrayList<>();
	private int power;
	private int tab;
	private int page;

	public SignalBlockScreen(SignalBlockPayload state) {
		super(Component.translatable("msr3railmod.signal.title"));
		this.pos = state.pos();
		this.links = new ArrayList<>(state.links());
		state.links().forEach(l -> aliases.add(l.alias()));
		state.rules().forEach(r -> rules.add(new SignalControlEntity.Rule(r.expr(), r.cap(), r.power())));
		state.rules().forEach(r -> errors.add(r.error()));
		this.power = state.power();
	}

	/** Live readings and errors; what the player is typing is left alone. */
	public void update(SignalBlockPayload state) {
		if (!state.pos().equals(pos)) {
			return;
		}
		for (int i = 0; i < links.size() && i < state.links().size(); i++) {
			links.set(i, new SignalBlockPayload.LinkInfo(aliases.get(i), state.links().get(i).kind(),
					state.links().get(i).label(), state.links().get(i).reading()));
		}
		errors = new ArrayList<>(state.rules().stream().map(SignalBlockPayload.RuleInfo::error).toList());
		power = state.power();
	}

	private int left() {
		return Math.max(4, width / 2 - 190);
	}

	private int top() {
		return Math.max(4, height / 2 - 100);
	}

	private List<Integer> visibleLinks() {
		List<Integer> shown = new ArrayList<>();
		for (int i = 0; i < links.size(); i++) {
			if (!aliases.get(i).isEmpty()) {
				shown.add(i);
			}
		}
		return shown;
	}

	@Override
	protected void init() {
		int x = left();
		int y = top();
		addRenderableWidget(Button.builder(Component.literal("接続"), b -> {
			tab = 0;
			page = 0;
			rebuildWidgets();
		}).bounds(x, y + 14, 60, 18).build()).active = tab != 0;
		addRenderableWidget(Button.builder(Component.literal("ルール"), b -> {
			tab = 1;
			page = 0;
			rebuildWidgets();
		}).bounds(x + 64, y + 14, 60, 18).build()).active = tab != 1;
		int rowY = y + 40;
		if (tab == 0) {
			List<Integer> shown = visibleLinks();
			page = Math.max(0, Math.min(page, Math.max(0, (shown.size() - 1) / ROWS)));
			for (int n = 0; n < ROWS && page * ROWS + n < shown.size(); n++) {
				int index = shown.get(page * ROWS + n);
				EditBox box = new EditBox(font, x, rowY + n * 22, 84, 20, Component.literal("alias"));
				box.setMaxLength(16);
				box.setValue(aliases.get(index));
				box.setResponder(v -> aliases.set(index, v.isEmpty() ? aliases.get(index) : v));
				addRenderableWidget(box);
				addRenderableWidget(Button.builder(Component.literal("×"), b -> {
					aliases.set(index, "");
					rebuildWidgets();
				}).bounds(x + 352, rowY + n * 22, 20, 20).build());
			}
			paging(x, y, shown.size());
		} else {
			page = Math.max(0, Math.min(page, Math.max(0, (rules.size() - 1) / ROWS)));
			for (int n = 0; n < ROWS && page * ROWS + n < rules.size(); n++) {
				int index = page * ROWS + n;
				var rule = rules.get(index);
				EditBox box = new EditBox(font, x, rowY + n * 26, 196, 20, Component.literal("expr"));
				box.setMaxLength(200);
				box.setValue(rule.expr());
				box.setHint(Component.literal("cross.passes < 30"));
				box.setResponder(v -> rules.set(index, new SignalControlEntity.Rule(v, rules.get(index).cap(), rules.get(index).power())));
				addRenderableWidget(box);
				addRenderableWidget(Button.builder(Component.literal(CAP[rule.cap() + 1]), b -> {
					var r = rules.get(index);
					rules.set(index, new SignalControlEntity.Rule(r.expr(), r.cap() >= 3 ? -1 : r.cap() + 1, r.power()));
					b.setMessage(Component.literal(CAP[rules.get(index).cap() + 1]));
				}).bounds(x + 200, rowY + n * 26, 76, 20).build());
				addRenderableWidget(Button.builder(Component.literal("赤石 " + rule.power()), b -> {
					var r = rules.get(index);
					int at = 0;
					for (int i = 0; i < POWER.length; i++) {
						if (POWER[i] <= r.power()) {
							at = i;
						}
					}
					rules.set(index, new SignalControlEntity.Rule(r.expr(), r.cap(), POWER[(at + 1) % POWER.length]));
					b.setMessage(Component.literal("赤石 " + rules.get(index).power()));
				}).bounds(x + 280, rowY + n * 26, 64, 20).build());
				addRenderableWidget(Button.builder(Component.literal("×"), b -> {
					rules.remove(index);
					if (index < errors.size()) {
						errors.remove(index);
					}
					rebuildWidgets();
				}).bounds(x + 348, rowY + n * 26, 20, 20).build());
			}
			paging(x, y, rules.size());
			addRenderableWidget(Button.builder(Component.literal("+ ルール"), b -> {
				if (rules.size() < SignalControlEntity.MAX_RULES) {
					rules.add(new SignalControlEntity.Rule("", -1, 0));
					page = (rules.size() - 1) / ROWS;
					rebuildWidgets();
				}
			}).bounds(x, y + 40 + ROWS * 26 + 2, 80, 20).build());
		}
		addRenderableWidget(Button.builder(Component.literal("保存"), b -> save())
				.bounds(x + 188, y + 40 + ROWS * 26 + 2, 90, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("msr3railmod.screen.done"), b -> onClose())
				.bounds(x + 282, y + 40 + ROWS * 26 + 2, 90, 20).build());
	}

	private void paging(int x, int y, int count) {
		if (count > ROWS) {
			addRenderableWidget(Button.builder(Component.literal("<"), b -> {
				page--;
				rebuildWidgets();
			}).bounds(x + 130, y + 14, 24, 18).build()).active = page > 0;
			addRenderableWidget(Button.builder(Component.literal(">"), b -> {
				page++;
				rebuildWidgets();
			}).bounds(x + 156, y + 14, 24, 18).build()).active = (page + 1) * ROWS < count;
		}
	}

	private void save() {
		ClientPlayNetworking.send(new SignalBlockEditPayload(pos, new ArrayList<>(aliases), new ArrayList<>(rules)));
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		int x = left();
		int y = top();
		graphics.drawString(font, title, x, y + 2, 0xFFFFFFFF);
		Component out = Component.literal("赤石出力 " + power);
		graphics.drawString(font, out, x + 372 - font.width(out), y + 2, power > 0 ? 0xFFFF5555 : 0xFFA0A0A0);
		int rowY = y + 40;
		if (tab == 0) {
			List<Integer> shown = visibleLinks();
			if (shown.isEmpty()) {
				graphics.drawString(font, Component.literal("シグナルリンクで、このブロックを選んでから、マーカーや信号機をクリック"), x, rowY + 4, 0xFFC0C0C0);
			}
			for (int n = 0; n < ROWS && page * ROWS + n < shown.size(); n++) {
				var link = links.get(shown.get(page * ROWS + n));
				graphics.drawString(font, font.plainSubstrByWidth(link.label(), 118), x + 90, rowY + n * 22 + 6, 0xFFE0E0E0);
				graphics.drawString(font, link.reading(), x + 212, rowY + n * 22 + 6, 0xFFFFE066);
			}
			graphics.drawString(font, Component.literal("●在線  ○なし   通過まで  出発まで"), x + 188, y + 20, 0xFF909090);
		} else {
			for (int n = 0; n < ROWS && page * ROWS + n < rules.size(); n++) {
				int index = page * ROWS + n;
				if (index < errors.size() && !errors.get(index).isEmpty()) {
					graphics.drawString(font, font.plainSubstrByWidth(errors.get(index), 360), x, rowY + n * 26 + 21, 0xFFFF6060);
				}
			}
			graphics.drawString(font, Component.literal("例: 品川1.occupied  /  cross.passes < 30 and not b.occupied"),
					x, y + 40 + ROWS * 26 + 28, 0xFF909090);
			graphics.drawString(font, Component.literal("読めるもの: .occupied .passes .departs .aspect   (and or not < > =)"),
					x, y + 40 + ROWS * 26 + 40, 0xFF909090);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
