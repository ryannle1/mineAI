package dev.companionai.commands;

import com.mojang.brigadier.arguments.StringArgumentType;

import dev.companionai.jobs.FarmingJobs;
import dev.companionai.jobs.MaintainMode;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * Milestone B mock command: exercises the deterministic farming pipeline with
 * no AI involved (spec section 19). Goes through the exact same validation
 * gate the AI path uses.
 *
 * /companion-test farm field_a [mode]
 * /companion-test inspect field_a
 * /companion-test stop
 */
public final class CompanionTestCommand {
	public static void init() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
				dispatcher.register(Commands.literal("companion-test")
						.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
						.then(Commands.literal("farm")
								.then(Commands.argument("field", StringArgumentType.word())
										.executes(context -> farm(context.getSource(),
												StringArgumentType.getString(context, "field"),
												MaintainMode.HARVEST_AND_REPLANT))
										.then(Commands.argument("mode", StringArgumentType.word())
												.executes(context -> {
													String modeArg = StringArgumentType.getString(context, "mode");
													Optional<MaintainMode> mode = MaintainMode.fromWire(modeArg);
													if (mode.isEmpty()) {
														context.getSource().sendFailure(
																Component.literal("Unknown mode: " + modeArg));
														return 0;
													}
													return farm(context.getSource(),
															StringArgumentType.getString(context, "field"),
															mode.get());
												}))))
						.then(Commands.literal("inspect")
								.then(Commands.argument("field", StringArgumentType.word())
										.executes(context -> inspect(context.getSource(),
												StringArgumentType.getString(context, "field")))))
						.then(Commands.literal("stop")
								.executes(context -> stop(context.getSource())))));
	}

	private static int farm(CommandSourceStack source, String fieldId, MaintainMode mode) {
		ServerPlayer player;
		try {
			player = source.getPlayerOrException();
		} catch (Exception e) {
			return 0;
		}
		FarmingJobs.Result result = FarmingJobs.tryStartMaintain(
				source.getServer(), player, fieldId, Optional.empty(), mode);
		return send(source, result);
	}

	private static int inspect(CommandSourceStack source, String fieldId) {
		ServerPlayer player;
		try {
			player = source.getPlayerOrException();
		} catch (Exception e) {
			return 0;
		}
		return send(source, FarmingJobs.inspect(source.getServer(), player, fieldId));
	}

	private static int stop(CommandSourceStack source) {
		ServerPlayer player;
		try {
			player = source.getPlayerOrException();
		} catch (Exception e) {
			return 0;
		}
		return send(source, FarmingJobs.stop(source.getServer(), player));
	}

	private static int send(CommandSourceStack source, FarmingJobs.Result result) {
		if (result.ok()) {
			source.sendSuccess(result::message, false);
			return 1;
		}
		source.sendFailure(result.message());
		return 0;
	}

	private CompanionTestCommand() {
	}
}
