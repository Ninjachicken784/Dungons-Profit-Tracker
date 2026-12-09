# Dungeon Profit Tracker

A client-side Fabric mod for Hypixel SkyBlock on Minecraft Java 26.2.

## What it tracks

- Separate records for F1–F7 and M1–M7.
- Drops, chest spending, profit, run count, and average profit per run.
- Prices from Lowest BIN for auction items, then Hypixel Bazaar as a fallback. You can enter a price manually when a lookup is unavailable.
- Your records are saved locally in `config/dungeon-profit-tracker.json`.

Profit for a run is the saved drop value minus that run's chest cost. Average profit is total profit divided by completed runs.

## Use

Run `/dpt` in chat to open the tracker. Select a floor with the arrows. Enter chest cost and save it, add drops by SkyBlock item ID and quantity, then choose **Complete run**. The item price field is optional; leave it blank to look up the current price.

Examples of item IDs include `WITHER_HELMET` and `NECRON_HANDLE`. Prices are estimates and can change between the lookup and a sale.

## Build

Use Java 25. On Windows, run `gradlew.bat jar`; the mod jar is written to `build/libs/`.

