package msr3.railmod.client.gui;

import msr3.railmod.rtm.RtmPacks;
import msr3.railmod.sound.SoundPacks;
import msr3.railmod.sound.SpeakerEntity;
import msr3.railmod.sound.SpeakerPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * A speaker's settings. For each event the sounds played, in order; below them the platform it watches, how often
 * the periodic ones come, and its model.
 */
public final class SpeakerScreen extends Screen {
	private static final String[] TABS = {"接近放送", "接近メロディー", "発車メロディー", "発車放送", "定期放送", "通過接近放送", "通過警告音"};
	/** Rows of tabs above the list. */
	private static final int TOP = 68;
	private static final int[] LEADS = {3, 5, 7, 10, 15, 20, 25, 30, 40, 50, 60, 90, 120};
	private static final int[] EVERY = {0, 30, 60, 120, 180, 300, 600};

	private final SpeakerPayload start;
	private final CompoundTag data;
	private int tab;
	private boolean picking;
	private int page;

	public SpeakerScreen(SpeakerPayload start) {
		super(Component.literal("スピーカー"));
		this.start = start;
		this.data = start.data().copy();
	}

	private List<String> sounds() {
		List<String> list = new ArrayList<>();
		ListTag tags = data.getList(SpeakerEntity.EVENTS[tab], Tag.TAG_STRING);
		for (int i = 0; i < tags.size(); i++) {
			list.add(tags.getString(i));
		}
		return list;
	}

	private void set(List<String> sounds) {
		data.put(SpeakerEntity.EVENTS[tab], SpeakerEntity.list(sounds));
		rebuildWidgets();
	}

	private static String label(String key) {
		var sound = SoundPacks.all().get(key);
		return sound == null ? key + " (なし)" : sound.name();
	}

	private Button button(String text, int x, int y, int w, Runnable action) {
		return addRenderableWidget(Button.builder(Component.literal(text), b -> action.run()).bounds(x, y, w, 20).build());
	}

	/** The choices for this tab first: melodies for melodies, announcements and chimes for announcements. */
	private List<String> offered() {
		boolean melody = tab == 1 || tab == 2 || tab == 6;
		return SoundPacks.all().values().stream()
				.sorted(java.util.Comparator.<SoundPacks.Sound>comparingInt(s -> {
					boolean tune = s.category().equals("melody") || s.category().equals("bell")
							|| s.category().equals("approach");
					return tune == melody ? 0 : 1;
				}).thenComparing(SoundPacks.Sound::key)).map(SoundPacks.Sound::key).toList();
	}

	@Override
	protected void init() {
		int left = Math.max(4, width / 2 - 200);
		for (int i = 0; i < TABS.length; i++) {
			int index = i;
			button(TABS[i], left + (i % 5) * 80, 20 + i / 5 * 22, 80, () -> {
				tab = index;
				picking = false;
				page = 0;
				rebuildWidgets();
			}).active = picking || tab != i;
		}
		int rows = Math.max(3, (height - 178) / 22);
		if (picking) {
			List<String> choices = offered();
			page = Math.max(0, Math.min(page, (choices.size() - 1) / rows));
			for (int i = 0; i < rows && page * rows + i < choices.size(); i++) {
				String key = choices.get(page * rows + i);
				button(label(key), left, TOP + i * 22, 400, () -> {
					List<String> next = sounds();
					next.add(key);
					picking = false;
					page = 0;
					set(next);
				});
			}
			button("<", left, TOP + rows * 22, 40, () -> {
				page--;
				rebuildWidgets();
			}).active = page > 0;
			button(">", left + 360, TOP + rows * 22, 40, () -> {
				page++;
				rebuildWidgets();
			}).active = (page + 1) * rows < choices.size();
			button("やめる", left + 150, TOP + rows * 22, 100, () -> {
				picking = false;
				page = 0;
				rebuildWidgets();
			});
		} else {
			List<String> sounds = sounds();
			for (int i = 0; i < sounds.size(); i++) {
				int index = i;
				int y = TOP + i * 22;
				button("▲", left + 352, y, 22, () -> {
					List<String> next = sounds();
					next.add(index - 1, next.remove(index));
					set(next);
				}).active = i > 0;
				button("×", left + 378, y, 22, () -> {
					List<String> next = sounds();
					next.remove(index);
					set(next);
				});
			}
			if (tab != 4) {
				String event = SpeakerEntity.EVENTS[tab];
				int lead = SpeakerEntity.lead(data, event);
				String when = tab >= 5 ? "通過の " + lead + " 秒前" + (tab == 6 ? "から通過まで" : "")
						: (tab < 2 ? "停車の " : "発車の ") + lead + " 秒前" + (tab == 1 ? "から停車まで" : "");
				button(when, left + 204, TOP + sounds.size() * 22, 196, () -> {
					int next = LEADS[0];
					for (int value : LEADS) {
						if (value > lead) {
							next = value;
							break;
						}
					}
					data.putInt(event + "Sec", next);
					rebuildWidgets();
				});
			}
			button("+ 音を追加", left, TOP + sounds.size() * 22, 100, () -> {
				picking = true;
				page = 0;
				rebuildWidgets();
			}).active = sounds.size() < SpeakerEntity.MAX_SOUNDS && !SoundPacks.all().isEmpty();
		}

		int bottom = height - 76;
		ListTag platforms = data.getList("platforms", Tag.TAG_COMPOUND);
		int at = -1;
		for (int i = 0; i < platforms.size(); i++) {
			if (data.hasUUID("link") && platforms.getCompound(i).getUUID("id").equals(data.getUUID("link"))) {
				at = i;
			}
		}
		int now = at;
		button("ホーム: " + (at < 0 ? "(未設定)" : platforms.getCompound(at).getString("label")), left, bottom, 196, () -> {
			if (!platforms.isEmpty()) {
				data.putUUID("link", platforms.getCompound((now + 1) % platforms.size()).getUUID("id"));
				rebuildWidgets();
			}
		});
		int every = data.getInt("every");
		button("定期放送: " + (every == 0 ? "なし" : every + "秒ごと"), left + 204, bottom, 196, () -> {
			int next = 0;
			for (int value : EVERY) {
				if (value > every) {
					next = value;
					break;
				}
			}
			data.putInt("every", next);
			rebuildWidgets();
		});
		List<String> models = new ArrayList<>();
		models.add("");
		RtmPacks.machines().keySet().stream().sorted().forEach(models::add);
		String model = data.getString("model");
		button("モデル: " + (model.isEmpty() ? "透明" : model), left, bottom + 24, 400, () -> {
			data.putString("model", models.get((models.indexOf(model) + 1) % models.size()));
			rebuildWidgets();
		});
		int volume = Math.round(SpeakerEntity.volume(data) * 100);
		button("音量: " + volume + "%", left, bottom + 48, 90, () -> {
			data.putInt("volume", volume >= 100 ? 10 : volume + 10);
			rebuildWidgets();
		});
		button("保存", left + 94, bottom + 48, 100, () -> {
			CompoundTag out = data.copy();
			out.remove("platforms");
			ClientPlayNetworking.send(new SpeakerPayload(start.pos(), out));
			onClose();
		});
		button("やめる", left + 206, bottom + 48, 100, this::onClose);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		int left = Math.max(4, width / 2 - 200);
		graphics.drawCenteredString(font, title, width / 2, 6, 0xFFFFFFFF);
		if (!picking) {
			List<String> sounds = sounds();
			for (int i = 0; i < sounds.size(); i++) {
				graphics.drawString(font, (i + 1) + ". " + label(sounds.get(i)), left, TOP + 6 + i * 22, 0xFFE0E0E0);
			}
			if (SoundPacks.all().isEmpty()) {
				graphics.drawString(font, "サウンドパックがありません (config/msr3railmod/sound-packs)", left, TOP + 28, 0xFFFFA060);
			}
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
