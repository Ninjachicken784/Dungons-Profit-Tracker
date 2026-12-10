package dev.dungeonprofit.tracker;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.client.Minecraft;

public final class DungeonProfitTrackerClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		TrackerData.load();
		PriceService.start();
		ChestTracker.register();

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
			dispatcher.register(ClientCommands.literal("dpt")
				.executes(context -> openTracker())
				.then(ClientCommands.literal("open").executes(context -> openTracker()))
				.then(ClientCommands.literal("hud").executes(context -> {
					TrackerData.toggleHud();
					return 1;
				}))
				.then(ClientCommands.literal("floor")
					.then(ClientCommands.argument("floor", StringArgumentType.word())
						.executes(context -> {
							String floor = StringArgumentType.getString(context, "floor").toUpperCase();
							if (!TrackerData.FLOORS.contains(floor)) return 0;
							TrackerData.setSelectedFloor(floor);
							return 1;
						}))))
		);
	}

	private static int openTracker() {
		Minecraft.getInstance().gui.setScreen(new TrackerScreen());
		return 1;
	}
}

