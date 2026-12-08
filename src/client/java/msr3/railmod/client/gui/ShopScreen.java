package msr3.railmod.client.gui;

import msr3.railmod.fare.ShopActionPayload;
import msr3.railmod.fare.ShopActionPayload.Action;
import msr3.railmod.fare.ShopPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** The ticket machine (tickets, IC cards, charging) and the exchange machine (selling items). */
public final class ShopScreen extends Screen {
	private static final int ROWS = 6;
	private static final int[] CHARGES = {100, 500, 1000, 5000, 10000};

	private ShopPayload state;
	private String price = "100";
	private int page;

	public ShopScreen(ShopPayload state) {
		super(Component.translatable(state.exchange() ? "block.msr3railmod.exchange_machine"
				: "block.msr3railmod.ticket_machine"));
		this.state = state;
	}

	public void update(ShopPayload next) {
		state = next;
		rebuildWidgets();
	}

	private static ItemStack stack(String id) {
		ResourceLocation location = ResourceLocation.tryParse(id);
		return location == null ? ItemStack.EMPTY
				: BuiltInRegistries.ITEM.getOptional(location).map(ItemStack::new).orElse(ItemStack.EMPTY);
	}

	private void send(Action action, int amount, String item) {
		ClientPlayNetworking.send(new ShopActionPayload(state.pos(), action, amount, item));
	}

	private int left() {
		return width / 2 - 130;
	}

	private int top() {
		return Math.max(4, height / 2 - 105);
	}

	@Override
	protected void init() {
		int x = left();
		int y = top();
		if (state.exchange()) {
			initExchange(x, y);
		} else {
			// tickets: the first fare and the next steps
			for (int i = 0; i < 8; i++) {
				int yen = state.firstFare() + state.stepYen() * i;
				button(x + i % 4 * 66, y + 48 + i / 4 * 22, 62, Component.literal(yen + "円"), state.money() >= yen,
						() -> send(Action.BUY_TICKET, yen, ""));
				if (state.stepYen() == 0) {
					break;
				}
			}
			button(x, y + 110, 260, Component.translatable("msr3railmod.shop.buy_card", state.cardPrice()),
					state.money() >= state.cardPrice(), () -> send(Action.BUY_CARD, 0, ""));
			for (int i = 0; i < CHARGES.length; i++) {
				int yen = CHARGES[i];
				button(x + i * 52, y + 152, 50, Component.literal("+" + yen), state.card() >= 0 && state.money() >= yen,
						() -> send(Action.CHARGE, yen, ""));
			}
		}
		button(x + 80, y + 190, 100, Component.translatable("msr3railmod.screen.done"), true, this::onClose);
	}

	private void initExchange(int x, int y) {
		page = Math.max(0, Math.min(page, (state.offers().size() - 1) / ROWS));
		for (int i = 0; i < ROWS && page * ROWS + i < state.offers().size(); i++) {
			ShopPayload.Offer offer = state.offers().get(page * ROWS + i);
			int rowY = y + 28 + i * 20;
			button(x + 156, rowY, 44, Component.translatable("msr3railmod.shop.sell_one"), offer.owned() > 0,
					() -> send(Action.SELL_ONE, 0, offer.item()));
			button(x + 202, rowY, 38, Component.translatable("msr3railmod.shop.sell_all"), offer.owned() > 0,
					() -> send(Action.SELL_ALL, 0, offer.item()));
			if (state.admin()) {
				button(x + 242, rowY, 18, Component.literal("×"), true, () -> send(Action.UNREGISTER, 0, offer.item()));
			}
		}
		button(x, y + 150, 20, Component.literal("<"), page > 0, () -> {
			page--;
			rebuildWidgets();
		});
		button(x + 22, y + 150, 20, Component.literal(">"), page < (state.offers().size() - 1) / ROWS, () -> {
			page++;
			rebuildWidgets();
		});
		if (state.admin()) {
			EditBox box = new EditBox(font, x + 140, y + 168, 60, 20, Component.translatable("msr3railmod.shop.price"));
			box.setMaxLength(7);
			box.setValue(price);
			box.setResponder(v -> price = v);
			addRenderableWidget(box);
			button(x + 204, y + 168, 56, Component.translatable("msr3railmod.screen.register"), !state.held().isEmpty(),
					() -> {
						if (price.matches("\\d{1,7}")) {
							send(Action.REGISTER, Integer.parseInt(price), "");
						}
					});
		}
	}

	private void button(int x, int y, int w, Component label, boolean active, Runnable press) {
		Button button = Button.builder(label, b -> press.run()).bounds(x, y, w, 20).build();
		button.active = active;
		addRenderableWidget(button);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.render(graphics, mouseX, mouseY, partialTick);
		int x = left();
		int y = top();
		graphics.drawString(font, title, x, y, 0xFFFFFFFF);
		Component money = Component.translatable("msr3railmod.shop.money", state.money());
		graphics.drawString(font, money, x + 260 - font.width(money), y, 0xFFFFFF55);
		if (state.exchange()) {
			if (state.offers().isEmpty()) {
				graphics.drawString(font, Component.translatable("msr3railmod.shop.no_offers"), x, y + 34, 0xFFA0A0A0);
			}
			for (int i = 0; i < ROWS && page * ROWS + i < state.offers().size(); i++) {
				ShopPayload.Offer offer = state.offers().get(page * ROWS + i);
				int rowY = y + 28 + i * 20;
				ItemStack item = stack(offer.item());
				graphics.renderItem(item, x, rowY + 2);
				graphics.drawString(font, font.plainSubstrByWidth(item.getHoverName().getString(), 80), x + 20, rowY + 6,
						0xFFFFFFFF);
				String text = offer.price() + "円 (" + offer.owned() + ")";
				graphics.drawString(font, text, x + 152 - font.width(text), rowY + 6, 0xFFC0E0FF);
			}
			if (state.admin()) {
				Component held = state.held().isEmpty() ? Component.translatable("msr3railmod.shop.hold_item")
						: Component.translatable("msr3railmod.shop.register_held", stack(state.held()).getHoverName());
				graphics.drawString(font, font.plainSubstrByWidth(held.getString(), 138), x, y + 174, 0xFFC0C0C0);
			}
		} else {
			graphics.drawString(font, Component.translatable("msr3railmod.shop.tickets"), x, y + 36, 0xFFC0C0C0);
			Component card = state.card() < 0 ? Component.translatable("msr3railmod.shop.hold_card")
					: Component.translatable("msr3railmod.card.balance", state.card());
			graphics.drawString(font, card, x, y + 140, 0xFFC0C0C0);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
