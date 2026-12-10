# Dungeon Profit Tracker

A client-side Fabric mod for Hypixel SkyBlock on Minecraft Java 26.2.

## What it tracks

- Separate records for F1–F7 and M1–M7.
- Drops, chest spending, profit, run count, and average profit per run.
- Prices from Lowest BIN for auction items, then Hypixel Bazaar as a fallback. You can enter a price manually when a lookup is unavailable.
- Your records are saved locally in `config/dungeon-profit-tracker.json`.

Profit for a run is the saved drop value minus that run's chest cost. Average profit is total profit divided by completed runs.

## Automatic tracking

- Open a dungeon reward chest (at the end of a run or at Croesus). When Hypixel prints the `CHEST REWARDS` message, the mod records the cost, the items and their value, and one chest.
- A chest whose loot changes counts as one Kismet reroll. The Kismet's price is subtracted from profit, and so is a Dungeon Chest Key when a chest needs one.
- A run is counted when the `Team Score` line appears at the end of a dungeon.
- The panel in the top-left corner shows the current floor. `/dpt hud` hides or shows it.

## Use


Run `/dpt` in chat to open the tracker. Select a floor with the arrows. Enter chest cost and save it, add drops by SkyBlock item ID and quantity, then choose **Complete run**. The item price field is optional; leave it blank to look up the current price.

Examples of item IDs include `WITHER_HELMET` and `NECRON_HANDLE`. Prices are estimates and can change between the lookup and a sale.

## Build

Use Java 25. On Windows, run `gradlew.bat jar`; the mod jar is written to `build/libs/`.

