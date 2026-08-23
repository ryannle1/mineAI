package dev.companionai.commands;

import com.mojang.brigadier.arguments.StringArgumentType;

import dev.companionai.network.ServerNetworking;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

import net.minecraft.commands.Commands;

/** The /companion &lt;message&gt; prompt trigger (spec section 7). */
public final class CompanionCommand {
	public static void init() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
				dispatcher.register(Commands.literal("companion")
						.then(Commands.argument("message", StringArgumentType.greedyString())
								.executes(context -> {
									var player = context.getSource().getPlayer();
									if (player == null) {
										return 0;
									}
									ServerNetworking.handlePrompt(player,
											StringArgumentType.getString(context, "message"));
									return 1;
								}))));
	}

	private CompanionCommand() {
	}
}
