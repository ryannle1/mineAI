package dev.companionai;

import dev.companionai.commands.CompanionCommand;
import dev.companionai.commands.CompanionTestCommand;
import dev.companionai.jobs.JobManager;
import dev.companionai.network.ModPayloads;
import dev.companionai.network.ServerNetworking;
import dev.companionai.registry.ModBlockEntities;
import dev.companionai.registry.ModBlocks;
import dev.companionai.registry.ModComponents;
import dev.companionai.registry.ModEntities;
import dev.companionai.registry.ModItems;

import net.fabricmc.api.ModInitializer;

import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class CompanionAiMod implements ModInitializer {
	public static final String MOD_ID = "companionai";

	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		ModComponents.init();
		ModBlocks.init();
		ModBlockEntities.init();
		ModItems.init();
		ModEntities.init();
		JobManager.init();
		ModPayloads.register();
		ServerNetworking.init();
		CompanionTestCommand.init();
		CompanionCommand.init();
		LOGGER.info("Companion AI initialized");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
