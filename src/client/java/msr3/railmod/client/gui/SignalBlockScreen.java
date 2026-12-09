package msr3.railmod.client.gui;

import msr3.railmod.signal.Conditions;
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
	private static final int BOTTOM = 40 + ROWS * 26 + 2;
	private static final int MAX_CLAUSES = 4;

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
			ruleTab(x, y);
		}
		addRenderableWidget(Button.builder(Component.literal("保存"), b -> save())
				.bounds(x + 188, y + BOTTOM, 90, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("msr3railmod.screen.done"), b -> onClose())
				.bounds(x + 282, y + BOTTOM, 90, 20).build());
	}

	/** One rule at a time: its conditions as buttons, then what it does. */
	private void ruleTab(int x, int y) {
		if (rules.isEmpty()) {
			addRenderableWidget(Button.builder(Component.literal("+ ルールを作る"), b -> addRule()).bounds(x, y + 40, 120, 20).build());
			return;
		}
		page = Math.max(0, Math.min(page, rules.size() - 1));
		int index = page;
		addRenderableWidget(Button.builder(Component.literal("<"), b -> {
			page--;
			rebuildWidgets();
		}).bounds(x + 130, y + 14, 24, 18).build()).active = page > 0;
		addRenderableWidget(Button.builder(Component.literal(">"), b -> {
			page++;
			rebuildWidgets();
		}).bounds(x + 156, y + 14, 24, 18).build()).active = page + 1 < rules.size();
		addRenderableWidget(Button.builder(Component.literal("+ ルール"), b -> addRule()).bounds(x + 220, y + 14, 70, 18).build())
				.active = rules.size() < SignalControlEntity.MAX_RULES;
		addRenderableWidget(Button.builder(Component.literal("このルールを消す"), b -> {
			rules.remove(index);
			if (index < errors.size()) {
				errors.remove(index);
			}
			rebuildWidgets();
		}).bounds(x + 294, y + 14, 78, 18).build());

		var rule = rules.get(index);
		var parsed = Conditions.parse(rule.expr());
		int rowY = y + 40;
		if (parsed.isEmpty()) {
			// written by hand, in a form the buttons cannot show
			EditBox box = new EditBox(font, x, rowY, 280, 20, Component.literal("expr"));
			box.setMaxLength(200);
			box.setValue(rule.expr());
			box.setResponder(v -> setRule(index, v, rules.get(index).cap(), rules.get(index).power()));
			addRenderableWidget(box);
			addRenderableWidget(Button.builder(Component.literal("ボタンで作り直す"), b -> {
				setRule(index, "", rule.cap(), rule.power());
				rebuildWidgets();
			}).bounds(x + 284, rowY, 88, 20).build());
		} else {
			Conditions.Parsed p = parsed.get();
			List<Conditions.Clause> clauses = p.clauses();
			List<String> names = visibleLinks().stream().map(aliases::get).toList();
			for (int n = 0; n < clauses.size(); n++) {
				int at = n;
				var clause = clauses.get(n);
				int cy = rowY + n * 22;
				addRenderableWidget(Button.builder(Component.literal(clause.alias()), b -> {
					int i = names.indexOf(clause.alias());
					String next = names.isEmpty() ? clause.alias() : names.get((i + 1) % names.size());
					change(index, p, at, new Conditions.Clause(next, clause.field(), clause.op(), clause.value(), clause.negate()));
				}).bounds(x, cy, 84, 20).build());
				addRenderableWidget(Button.builder(Component.literal(Conditions.FIELD_NAMES[clause.field()]), b ->
						change(index, p, at, Conditions.withField(clause, (clause.field() + 1) % Conditions.FIELDS.length)))
						.bounds(x + 88, cy, 72, 20).build());
				if (clause.field() == 0) {
					addRenderableWidget(Button.builder(Component.literal(clause.negate() ? "いない" : "いる"), b ->
							change(index, p, at, new Conditions.Clause(clause.alias(), 0, 0, 0, !clause.negate())))
							.bounds(x + 164, cy, 80, 20).build());
				} else {
					addRenderableWidget(Button.builder(Component.literal(Conditions.OP_NAMES[clause.op()]), b ->
							change(index, p, at, new Conditions.Clause(clause.alias(), clause.field(), (clause.op() + 1) % 3,
									clause.value(), false))).bounds(x + 164, cy, 80, 20).build());
					addRenderableWidget(Button.builder(Component.literal(clause.field() == 3 ? Conditions.ASPECTS[Math.max(0, Math.min(5, clause.value()))]
							: clause.value() + "秒"), b -> change(index, p, at, new Conditions.Clause(clause.alias(), clause.field(),
							clause.op(), Conditions.nextValue(clause.field(), clause.value()), false)))
							.bounds(x + 248, cy, 56, 20).build());
				}
				addRenderableWidget(Button.builder(Component.literal("×"), b -> {
					List<Conditions.Clause> rest = new ArrayList<>(clauses);
					rest.remove(at);
					setRule(index, new Conditions.Parsed(p.all(), rest).expr(), rule.cap(), rule.power());
					rebuildWidgets();
				}).bounds(x + 352, cy, 20, 20).build());
			}
			int by = rowY + clauses.size() * 22 + 2;
			addRenderableWidget(Button.builder(Component.literal("+ 条件"), b -> {
				List<Conditions.Clause> more = new ArrayList<>(clauses);
				more.add(Conditions.Clause.of(names.isEmpty() ? "?" : names.get(0)));
				setRule(index, new Conditions.Parsed(p.all(), more).expr(), rule.cap(), rule.power());
				rebuildWidgets();
			}).bounds(x, by, 60, 20).build()).active = clauses.size() < MAX_CLAUSES && !names.isEmpty();
			if (clauses.size() > 1) {
				addRenderableWidget(Button.builder(Component.literal(p.all() ? "すべて満たす" : "どれか満たす"), b -> {
					setRule(index, new Conditions.Parsed(!p.all(), clauses).expr(), rule.cap(), rule.power());
					rebuildWidgets();
				}).bounds(x + 64, by, 90, 20).build());
			}
		}
		int ey = y + 40 + 4 * 22 + 30;
		addRenderableWidget(Button.builder(Component.literal(CAP[rule.cap() + 1]), b -> {
			var r = rules.get(index);
			setRule(index, r.expr(), r.cap() >= 3 ? -1 : r.cap() + 1, r.power());
			rebuildWidgets();
		}).bounds(x + 90, ey, 90, 20).build());
		addRenderableWidget(Button.builder(Component.literal("赤石 " + rule.power()), b -> {
			var r = rules.get(index);
			int at = 0;
			for (int i = 0; i < POWER.length; i++) {
				if (POWER[i] <= r.power()) {
					at = i;
				}
			}
			setRule(index, r.expr(), r.cap(), POWER[(at + 1) % POWER.length]);
			rebuildWidgets();
		}).bounds(x + 250, ey, 70, 20).build());
	}

	private void addRule() {
		if (rules.size() < SignalControlEntity.MAX_RULES) {
			rules.add(new SignalControlEntity.Rule("", -1, 0));
			errors.add("");
			page = rules.size() - 1;
			rebuildWidgets();
		}
	}

	private void setRule(int index, String expr, int cap, int power) {
		rules.set(index, new SignalControlEntity.Rule(expr, cap, power));
	}

	private void change(int index, Conditions.Parsed p, int at, Conditions.Clause clause) {
		List<Conditions.Clause> next = new ArrayList<>(p.clauses());
		next.set(at, clause);
		var r = rules.get(index);
		setRule(index, new Conditions.Parsed(p.all(), next).expr(), r.cap(), r.power());
		rebuildWidgets();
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
			renderRule(graphics, x, y);
		}
	}

	private void renderRule(GuiGraphics graphics, int x, int y) {
		if (rules.isEmpty()) {
			graphics.drawString(font, Component.literal("ルールがありません。条件を満たす間、信号を制限し、赤石を出せます"), x, y + 66, 0xFFC0C0C0);
			return;
		}
		int index = page;
		graphics.drawString(font, Component.literal("ルール " + (index + 1) + " / " + rules.size()), x, y + 19, 0xFFFFFFFF);
		var rule = rules.get(index);
		var parsed = Conditions.parse(rule.expr());
		int rowY = y + 40;
		if (parsed.isPresent()) {
			var clauses = parsed.get().clauses();
			if (clauses.isEmpty()) {
				graphics.drawString(font, Component.literal("条件なし → 「+ 条件」で追加(いつも成り立ちません)"), x, rowY + 6, 0xFFC0C0C0);
			}
			if (visibleLinks().isEmpty()) {
				graphics.drawString(font, Component.literal("先に「接続」で、読み取るものをシグナルリンクでつないでください"), x, rowY + 50, 0xFFFFA060);
			}
			if (!clauses.isEmpty()) {
				graphics.drawString(font, Component.literal(font.plainSubstrByWidth("成り立つ条件: " + parsed.get().expr(), 372)), x,
						y + 40 + 4 * 22 + 8, 0xFF8FA8C8);
			}
		}
		int ey = y + 40 + 4 * 22 + 30;
		graphics.drawString(font, Component.literal("成り立つ間"), x, ey + 6, 0xFFE0E0E0);
		graphics.drawString(font, Component.literal("信号を"), x + 56, ey + 6, 0xFFA0A0A0);
		graphics.drawString(font, Component.literal("出力"), x + 214, ey + 6, 0xFFA0A0A0);
		if (index < errors.size() && !errors.get(index).isEmpty()) {
			graphics.drawString(font, font.plainSubstrByWidth(errors.get(index), 372), x, ey + 26, 0xFFFF6060);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
