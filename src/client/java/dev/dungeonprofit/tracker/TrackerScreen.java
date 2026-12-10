package dev.dungeonprofit.tracker;

import java.util.Locale;
import java.util.ArrayList;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class TrackerScreen extends Screen {
	private static final int DROP_PAGE_SIZE = 7;
	private EditBox chestCost;
	private EditBox itemTag;
	private EditBox itemAmount;
	private EditBox manualPrice;
	private String status = "Prices: Lowest BIN, then Hypixel Bazaar";
	private int floorIndex;
	private int dropPage;

	public TrackerScreen() {
		super(Component.literal("Dungeon Profit Tracker"));
		floorIndex = TrackerData.FLOORS.indexOf(TrackerData.selectedFloor());
	}

	@Override
	protected void init() {
		int center = width / 2;
		int left = center - 160;
		addRenderableWidget(Button.builder(Component.literal("<"), button -> changeFloor(-1))
			.bounds(center - 74, 28, 40, 20).build());
		addRenderableWidget(Button.builder(Component.literal(">"), button -> changeFloor(1))
			.bounds(center + 34, 28, 40, 20).build());
		addRenderableWidget(Button.builder(Component.literal("<"), button -> changeDropPage(-1))
			.bounds(center + 101, 300, 22, 18).build());
		addRenderableWidget(Button.builder(Component.literal(">"), button -> changeDropPage(1))
			.bounds(center + 126, 300, 22, 18).build());

		chestCost = new EditBox(font, left, 131, 104, 20, Component.literal("Chest cost"));
		chestCost.setHint(Component.literal("Chest cost"));
		chestCost.setMaxLength(14);
		chestCost.setValue(Long.toString(TrackerData.current().currentChestCost));
		addRenderableWidget(chestCost);
		addRenderableWidget(Button.builder(Component.literal("Save cost"), button -> saveChestCost())
			.bounds(left + 110, 131, 70, 20).build());

		itemTag = new EditBox(font, left, 174, 142, 20, Component.literal("SkyBlock item ID"));
		itemTag.setHint(Component.literal("Item ID (e.g. WITHER_HELMET)"));
		itemTag.setMaxLength(80);
		addRenderableWidget(itemTag);
		itemAmount = new EditBox(font, left + 147, 174, 38, 20, Component.literal("Qty"));
		itemAmount.setHint(Component.literal("Qty"));
		itemAmount.setValue("1");
		itemAmount.setMaxLength(6);
		addRenderableWidget(itemAmount);
		manualPrice = new EditBox(font, left + 190, 174, 66, 20, Component.literal("Price"));
		manualPrice.setHint(Component.literal("Auto"));
		manualPrice.setMaxLength(14);
		addRenderableWidget(manualPrice);
		addRenderableWidget(Button.builder(Component.literal("Add drop"), button -> addDrop())
			.bounds(left + 261, 174, 59, 20).build());

		addRenderableWidget(Button.builder(Component.literal("Complete run"), button -> completeRun())
			.bounds(center - 157, 204, 105, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Clear current"), button -> clearCurrent())
			.bounds(center - 48, 204, 96, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
			.bounds(center + 52, 204, 105, 20).build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		int center = width / 2;
		TrackerData.FloorStats stats = TrackerData.current();
		graphics.centeredText(font, "Dungeon Profit Tracker", center, 8, 0xFFFFFFFF);
		graphics.centeredText(font, TrackerData.selectedFloor(), center, 33, 0xFFFFFF55);
		graphics.text(font, "Runs: " + stats.runs, center - 156, 57, 0xFFFFFFFF);
		graphics.text(font, "Total profit: " + coins(stats.totalProfit), center - 65, 57, 0xFF55FF55);
		graphics.text(font, "Avg/run: " + coins(stats.averageProfit()), center + 74, 57, 0xFF55FFFF);
		graphics.text(font, "Drops: " + coins(stats.totalDropValue), center - 156, 73, 0xFFFFFFFF);
		graphics.text(font, "Chest costs: " + coins(stats.totalChestCost), center + 20, 73, 0xFFFFFFFF);
		graphics.text(font, "This run  |  Drops: " + coins(stats.currentDropValue())
			+ "   Chest: " + coins(stats.currentChestCost) + "   Profit: " + coins(stats.currentProfit()),
			center - 156, 102, stats.currentProfit() >= 0 ? 0xFF55FF55 : 0xFFFF5555);
		graphics.text(font, "Chest cost", center - 160, 119, 0xFFAAAAAA);
		graphics.text(font, "Item ID", center - 160, 160, 0xFFAAAAAA);
		graphics.text(font, "Qty", center - 13, 160, 0xFFAAAAAA);
		graphics.text(font, "Manual price (optional)", center + 30, 160, 0xFFAAAAAA);
		graphics.text(font, "Drops in this run", center - 156, 232, 0xFFFFFFFF);
		int y = 247;
		int shown = 0;
		for (var entry : stats.currentDrops.entrySet()) {
			if (shown++ == 4 || y > height - 90) break;
			TrackerData.Drop drop = entry.getValue();
			graphics.text(font, entry.getKey() + " x" + drop.amount + "  @ "
				+ coins(drop.unitPrice) + "  = " + coins(drop.unitPrice * drop.amount), center - 156, y, 0xFFDDDDDD);
			y += 13;
		}
		if (stats.currentDrops.isEmpty()) {
			graphics.text(font, "None yet. Add drops above, then complete the run.", center - 156, y, 0xFF999999);
			y += 13;
		}
		y = 318;
		int totalPages = Math.max(1, (stats.drops.size() + DROP_PAGE_SIZE - 1) / DROP_PAGE_SIZE);
		graphics.text(font, "All-time drops for " + TrackerData.selectedFloor() + "  (" + (dropPage + 1)
			+ "/" + totalPages + ")", center - 156, 304, 0xFFFFFFFF);
		var allDrops = new ArrayList<>(stats.drops.entrySet());
		int firstDrop = dropPage * DROP_PAGE_SIZE;
		for (int index = firstDrop; index < Math.min(allDrops.size(), firstDrop + DROP_PAGE_SIZE) && y <= height - 32; index++) {
			Map.Entry<String, TrackerData.DropTotal> entry = allDrops.get(index);
			TrackerData.DropTotal drop = entry.getValue();
			graphics.text(font, entry.getKey() + " x" + drop.amount + "  |  value " + coins(drop.value),
				center - 156, y, 0xFFBBBBBB);
			y += 13;
		}
		graphics.centeredText(font, status, center, height - 16, 0xFFAAAAAA);
	}

	private void changeFloor(int direction) {
		floorIndex = Math.floorMod(floorIndex + direction, TrackerData.FLOORS.size());
		dropPage = 0;
		TrackerData.setSelectedFloor(TrackerData.FLOORS.get(floorIndex));
		chestCost.setValue(Long.toString(TrackerData.current().currentChestCost));
		status = "Showing " + TrackerData.selectedFloor() + " stats";
	}

	private void changeDropPage(int direction) {
		int pageCount = Math.max(1, (TrackerData.current().drops.size() + DROP_PAGE_SIZE - 1) / DROP_PAGE_SIZE);
		dropPage = Math.floorMod(dropPage + direction, pageCount);
	}

	private void saveChestCost() {
		try {
			TrackerData.setCurrentChestCost(parseAmount(chestCost.getValue()));
			status = "Chest cost saved for this run";
		} catch (NumberFormatException exception) {
			status = "Enter the chest cost as a number";
		}
	}

	private void addDrop() {
		String tag = itemTag.getValue().trim();
		if (tag.isEmpty()) { status = "Enter a SkyBlock item ID first"; return; }
		int amount;
		try {
			amount = Math.toIntExact(parseAmount(itemAmount.getValue()));
			if (amount < 1) throw new NumberFormatException();
		} catch (ArithmeticException | NumberFormatException exception) {
			status = "Enter a quantity of at least 1";
			return;
		}
		String typedPrice = manualPrice.getValue().trim();
		if (!typedPrice.isEmpty()) {
			try {
				long price = parseAmount(typedPrice);
				TrackerData.addDrop(tag, amount, price);
				status = "Added " + amount + " × " + tag + " at your price";
				itemTag.setValue("");
				return;
			} catch (NumberFormatException exception) {
				status = "Manual price must be a number";
				return;
			}
		}
		status = "Looking up " + tag + " price...";
		PriceService.lookup(tag).whenComplete((quote, error) -> Minecraft.getInstance().execute(() -> {
			if (error != null || quote == null) {
				status = "No price found. Check the item ID or enter a manual price.";
				return;
			}
			TrackerData.addDrop(tag, amount, quote.unitPrice());
			status = "Added at " + coins(quote.unitPrice()) + " each (" + quote.source() + ")";
			itemTag.setValue("");
		}));
	}

	private void completeRun() {
		if (TrackerData.current().currentDrops.isEmpty() && TrackerData.current().currentChestCost == 0) {
			status = "Add a drop or chest cost before completing the run";
			return;
		}
		TrackerData.completeRun();
		chestCost.setValue("0");
		status = "Run saved. Average = total profit ÷ " + TrackerData.current().runs + " runs.";
	}

	private void clearCurrent() {
		TrackerData.clearCurrentRun();
		chestCost.setValue("0");
		status = "Current run cleared";
	}

	private static long parseAmount(String value) {
		long amount = Long.parseLong(value.replace(",", "").replace(" ", "").trim());
		if (amount < 0) throw new NumberFormatException("Amount cannot be negative");
		return amount;
	}

	private static String coins(long amount) {
		return String.format(Locale.US, "%,d", amount) + " coins";
	}

	@Override
	public void onClose() {
		TrackerData.save();
		Minecraft.getInstance().gui.setScreen(null);
	}
}

