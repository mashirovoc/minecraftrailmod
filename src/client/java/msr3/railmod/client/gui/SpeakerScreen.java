package msr3.railmod.client.gui;

import msr3.railmod.client.audio.SpeakerSounds;
import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.sound.SoundPacks;
import msr3.railmod.sound.SpeakerEntity;
import msr3.railmod.sound.SpeakerPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * A speaker's settings. The condition and the platform are chosen from drop-down lists, times and the other numbers
 * are typed, and each sound is picked from the list of the sound packs.
 */
public final class SpeakerScreen extends Screen {
	private static final String[] CONDITIONS = {"接近放送(停車する電車が来る前)", "接近メロディー(来る前から停車まで)", "発車メロディー(ドアが閉じる前)",
			"発車放送(ドアが閉じる前)", "定期放送(一定の間隔)", "通過接近放送(通過する電車の前)", "通過警告音(通過が終わるまで)"};
	private static final int ROW = 22;

	private final SpeakerPayload start;
	private final CompoundTag data;
	private int condition;
	/** An open list: what it offers, what to do with the choice, and the page shown. */
	private List<String> choices;
	private IntConsumer chosen;
	private int page;

	public SpeakerScreen(SpeakerPayload start) {
		super(Component.literal("スピーカー"));
		this.start = start;
		this.data = start.data().copy();
	}

	private List<String> sounds() {
		List<String> list = new ArrayList<>();
		ListTag tags = data.getList(SpeakerEntity.EVENTS[condition], Tag.TAG_STRING);
		for (int i = 0; i < tags.size(); i++) {
			list.add(tags.getString(i));
		}
		return list;
	}

	private void set(List<String> sounds) {
		data.put(SpeakerEntity.EVENTS[condition], SpeakerEntity.list(sounds));
		rebuildWidgets();
	}

	private static String label(String key) {
		var sound = SoundPacks.all().get(key);
		return sound == null ? key + " (なし)" : sound.name();
	}

	private Button button(String text, int x, int y, int w, Runnable action) {
		return addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, w, 20).build());
	}

	private void open(List<String> list, IntConsumer then) {
		choices = list;
		chosen = then;
		page = 0;
		rebuildWidgets();
	}

	private void number(int x, int y, int value, int digits, IntConsumer change) {
		EditBox box = new EditBox(font, x, y, 44, 18, Component.literal("number"));
		box.setMaxLength(digits);
		box.setFilter(text -> text.matches("[0-9]*"));
		box.setValue(Integer.toString(value));
		box.setResponder(text -> change.accept(text.isEmpty() ? 0 : Integer.parseInt(text)));
		addRenderableWidget(box);
	}

	/** The choices for this condition first: melodies for melodies, announcements and chimes for announcements. */
	private List<String> offered() {
		boolean melody = condition == 1 || condition == 2 || condition == 6;
		return SoundPacks.all().values().stream()
				.sorted(java.util.Comparator.<SoundPacks.Sound>comparingInt(s -> {
					boolean tune = s.category().equals("melody") || s.category().equals("bell")
							|| s.category().equals("approach");
					return tune == melody ? 0 : 1;
				}).thenComparing(SoundPacks.Sound::key)).map(SoundPacks.Sound::key).toList();
	}

	private int left() {
		return Math.max(4, width / 2 - 200);
	}

	@Override
	protected void init() {
		int left = left();
		if (choices != null) {
			list(left);
			return;
		}
		button("条件: " + CONDITIONS[condition] + "  ▼", left, 22, 400, () -> open(List.of(CONDITIONS), i -> condition = i));

		String event = SpeakerEntity.EVENTS[condition];
		if (condition == 4) {
			number(left + 90, 47, data.getInt("every"), 4, v -> data.putInt("every", v));
		} else {
			number(left + 90, 47, SpeakerEntity.lead(data, event), 3, v -> data.putInt(event + "Sec", v));
		}

		List<String> sounds = sounds();
		for (int i = 0; i < sounds.size(); i++) {
			int index = i;
			int y = 72 + i * ROW;
			button("♪", left + 252, y, 22, () -> SpeakerSounds.preview(sounds().get(index), SpeakerEntity.volume(data)));
			button("選ぶ", left + 276, y, 48, () -> open(offered().stream().map(SpeakerScreen::label).toList(), pick -> {
				List<String> next = sounds();
				next.set(index, offered().get(pick));
				set(next);
			}));
			button("▲", left + 326, y, 22, () -> {
				List<String> next = sounds();
				next.add(index - 1, next.remove(index));
				set(next);
			}).active = i > 0;
			button("×", left + 350, y, 22, () -> {
				List<String> next = sounds();
				next.remove(index);
				set(next);
			});
		}
		button("+ 音を選んで追加", left, 72 + sounds.size() * ROW, 120,
				() -> open(offered().stream().map(SpeakerScreen::label).toList(), pick -> {
					List<String> next = sounds();
					next.add(offered().get(pick));
					set(next);
				})).active = sounds.size() < SpeakerEntity.MAX_SOUNDS && !SoundPacks.all().isEmpty();

		int bottom = height - 76;
		ListTag platforms = data.getList("platforms", Tag.TAG_COMPOUND);
		String at = "(未設定)";
		List<String> names = new ArrayList<>();
		for (int i = 0; i < platforms.size(); i++) {
			names.add(platforms.getCompound(i).getString("label"));
			if (data.hasUUID("link") && platforms.getCompound(i).getUUID("id").equals(data.getUUID("link"))) {
				at = names.get(i);
			}
		}
		button("ホーム: " + at + "  ▼", left, bottom, 220, () -> open(names, i -> data.putUUID("link", platforms.getCompound(i).getUUID("id"))))
				.active = !names.isEmpty();
		List<String> models = new ArrayList<>();
		models.add("透明");
		RtmPacks.machines().keySet().stream().sorted().forEach(models::add);
		String model = data.getString("model");
		button("モデル: " + (model.isEmpty() ? "透明" : model) + "  ▼", left + 224, bottom, 176,
				() -> open(models, i -> data.putString("model", i == 0 ? "" : models.get(i))));
		number(left + 60, bottom + 26, Math.round(SpeakerEntity.volume(data) * 100), 3, v -> data.putInt("volume", Math.min(100, v)));
		number(left + 200, bottom + 26, SpeakerEntity.range(data), 3, v -> data.putInt("range", v));
		button("保存", left + 94, bottom + 50, 100, () -> {
			CompoundTag out = data.copy();
			out.remove("platforms");
			ClientPlayNetworking.send(new SpeakerPayload(start.pos(), out));
			onClose();
		});
		button("やめる", left + 206, bottom + 50, 100, this::onClose);
	}

	private void list(int left) {
		int rows = Math.max(3, (height - 70) / ROW);
		page = Math.max(0, Math.min(page, (choices.size() - 1) / rows));
		for (int i = 0; i < rows && page * rows + i < choices.size(); i++) {
			int index = page * rows + i;
			button(choices.get(index), left, 22 + i * ROW, 400, () -> {
				IntConsumer then = chosen;
				choices = null;
				then.accept(index);
				rebuildWidgets();
			});
		}
		button("<", left, 24 + rows * ROW, 40, () -> {
			page--;
			rebuildWidgets();
		}).active = page > 0;
		button(">", left + 360, 24 + rows * ROW, 40, () -> {
			page++;
			rebuildWidgets();
		}).active = (page + 1) * rows < choices.size();
		button("戻る", left + 150, 24 + rows * ROW, 100, () -> {
			choices = null;
			rebuildWidgets();
		});
	}

	@Override
	public void onClose() {
		SpeakerSounds.stopPreview();
		super.onClose();
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		int left = left();
		graphics.drawCenteredString(font, title, width / 2, 8, 0xFFFFFFFF);
		if (choices != null) {
			return;
		}
		graphics.drawString(font, condition == 4 ? "間隔(秒)" : "何秒前から", left, 52, 0xFFE0E0E0);
		graphics.drawString(font, condition == 4 ? "0で鳴らしません" : condition >= 5 ? "秒前(通過)" : condition < 2 ? "秒前(停車)" : "秒前(ドアが閉じる)",
				left + 140, 52, 0xFFA0A0A0);
		List<String> sounds = sounds();
		for (int i = 0; i < sounds.size(); i++) {
			graphics.drawString(font, (i + 1) + ". " + label(sounds.get(i)), left, 78 + i * ROW, 0xFFE0E0E0);
		}
		if (SoundPacks.all().isEmpty()) {
			graphics.drawString(font, "サウンドパックがありません (config/msr3railmod/sound-packs)", left, 100, 0xFFFFA060);
		}
		graphics.drawString(font, "音量(%)", left, height - 45, 0xFFE0E0E0);
		graphics.drawString(font, "聞こえる範囲(m)", left + 112, height - 45, 0xFFE0E0E0);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
