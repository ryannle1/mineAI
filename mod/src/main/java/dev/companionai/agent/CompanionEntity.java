package dev.companionai.agent;

import dev.companionai.agent.goals.FollowOwnerGoal;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * The companion: a small floating robot. It is the personality; craftable
 * modules are its knowledge and agent objects are its hands. It can never
 * change the world by itself - all world mutation happens through the
 * server-side job system acting on agent objects.
 */
public class CompanionEntity extends PathfinderMob {
	public static final String DEFAULT_PERSONALITY = "friendly, practical, concise";
	public static final String FARMING_MODULE_ID = "farming_v1";

	private static final EntityDataAccessor<Byte> DATA_STATE =
			SynchedEntityData.defineId(CompanionEntity.class, EntityDataSerializers.BYTE);
	// Synced so client screens can show them without extra round-trips.
	private static final EntityDataAccessor<String> DATA_PERSONALITY =
			SynchedEntityData.defineId(CompanionEntity.class, EntityDataSerializers.STRING);
	private static final EntityDataAccessor<String> DATA_MODULE =
			SynchedEntityData.defineId(CompanionEntity.class, EntityDataSerializers.STRING);

	@Nullable
	private UUID ownerUuid;
	private String memorySummary = "";
	private String lastFieldId = "";

	public CompanionEntity(EntityType<? extends CompanionEntity> type, Level level) {
		super(type, level);
		this.moveControl = new FlyingMoveControl<>(this, 20, true);
		this.setNoGravity(true);
		this.setPersistenceRequired();
	}

	public static AttributeSupplier.Builder createAttributes() {
		return Mob.createMobAttributes()
				.add(Attributes.MAX_HEALTH, 20.0)
				.add(Attributes.FLYING_SPEED, 0.6)
				.add(Attributes.MOVEMENT_SPEED, 0.3)
				.add(Attributes.FOLLOW_RANGE, 48.0);
	}

	@Override
	protected PathNavigation createNavigation(Level level) {
		FlyingPathNavigation navigation = new FlyingPathNavigation(this, level);
		navigation.setCanFloat(true);
		return navigation;
	}

	@Override
	protected void registerGoals() {
		this.goalSelector.addGoal(1, new FollowOwnerGoal(this, 1.0, 8.0, 3.5));
		this.goalSelector.addGoal(2, new LookAtPlayerGoal(this, Player.class, 8.0f));
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
		super.defineSynchedData(builder);
		builder.define(DATA_STATE, (byte) CompanionState.IDLE.ordinal());
		builder.define(DATA_PERSONALITY, DEFAULT_PERSONALITY);
		builder.define(DATA_MODULE, "");
	}

	@Override
	public void tick() {
		super.tick();
		if (level().isClientSide() && isChanneling() && this.random.nextInt(3) == 0) {
			level().addParticle(net.minecraft.core.particles.ParticleTypes.ENCHANT,
					getX() + (this.random.nextDouble() - 0.5) * 0.8,
					getY() + 0.6 + (this.random.nextDouble() - 0.5) * 0.4,
					getZ() + (this.random.nextDouble() - 0.5) * 0.8,
					0.0, -0.4, 0.0);
		}
	}

	// ------------------------------------------------------------------
	// State
	// ------------------------------------------------------------------

	public CompanionState getCompanionState() {
		return CompanionState.byOrdinal(this.entityData.get(DATA_STATE));
	}

	public void setCompanionState(CompanionState state) {
		this.entityData.set(DATA_STATE, (byte) state.ordinal());
	}

	public boolean isChanneling() {
		return getCompanionState() == CompanionState.CHANNEL_OBJECT_ACTION;
	}

	/** True when the job system is driving movement and idle goals must yield. */
	public boolean isBusyWithJob() {
		CompanionState state = getCompanionState();
		return state == CompanionState.MOVE_TO_AGENT_OBJECT || state == CompanionState.CHANNEL_OBJECT_ACTION;
	}

	// ------------------------------------------------------------------
	// Ownership and module
	// ------------------------------------------------------------------

	@Nullable
	public UUID getOwnerUuid() {
		return ownerUuid;
	}

	public void setOwnerUuid(@Nullable UUID ownerUuid) {
		this.ownerUuid = ownerUuid;
	}

	public boolean isOwner(Player player) {
		return ownerUuid != null && ownerUuid.equals(player.getUUID());
	}

	@Nullable
	public Player getOwner() {
		return ownerUuid == null ? null : level().getPlayerByUUID(ownerUuid);
	}

	public String getInstalledModule() {
		return this.entityData.get(DATA_MODULE);
	}

	public void setInstalledModule(String moduleId) {
		this.entityData.set(DATA_MODULE, moduleId);
	}

	public boolean hasFarmingModule() {
		return FARMING_MODULE_ID.equals(getInstalledModule());
	}

	public String getPersonality() {
		return this.entityData.get(DATA_PERSONALITY);
	}

	public void setPersonality(String personality) {
		this.entityData.set(DATA_PERSONALITY, personality);
	}

	public String getMemorySummary() {
		return memorySummary;
	}

	public void setMemorySummary(String memorySummary) {
		this.memorySummary = memorySummary;
	}

	public String getLastFieldId() {
		return lastFieldId;
	}

	public void setLastFieldId(String lastFieldId) {
		this.lastFieldId = lastFieldId;
	}

	/**
	 * Recovery path: sneak-interact with an empty hand adopts a companion whose
	 * owner is absent (offline or a lost profile). Keeps orphaned companions
	 * usable without ever letting anyone steal one from a present owner.
	 */
	@Override
	protected net.minecraft.world.InteractionResult mobInteract(Player player, net.minecraft.world.InteractionHand hand) {
		if (!level().isClientSide() && player.isShiftKeyDown()
				&& player.getItemInHand(hand).isEmpty() && !isOwner(player) && getOwner() == null) {
			setOwnerUuid(player.getUUID());
			player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
					"message.companionai.adopted", getName().getString()));
			return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
		}
		return super.mobInteract(player, hand);
	}

	// ------------------------------------------------------------------
	// A hovering robot takes no fall damage and never despawns
	// ------------------------------------------------------------------

	@Override
	public boolean causeFallDamage(double fallDistance, float damageMultiplier, DamageSource source) {
		return false;
	}

	@Override
	public boolean removeWhenFarAway(double distanceSquared) {
		return false;
	}

	// ------------------------------------------------------------------
	// Persistence (spec section 15: authoritative state lives in the world save)
	// ------------------------------------------------------------------

	@Override
	protected void addAdditionalSaveData(ValueOutput output) {
		super.addAdditionalSaveData(output);
		output.storeNullable("Owner", UUIDUtil.CODEC, ownerUuid);
		output.putString("Personality", getPersonality());
		output.putString("InstalledModule", getInstalledModule());
		output.putString("MemorySummary", memorySummary);
		output.putString("LastFieldId", lastFieldId);
	}

	@Override
	protected void readAdditionalSaveData(ValueInput input) {
		super.readAdditionalSaveData(input);
		this.ownerUuid = input.read("Owner", UUIDUtil.CODEC).orElse(null);
		setPersonality(input.getStringOr("Personality", DEFAULT_PERSONALITY));
		setInstalledModule(input.getStringOr("InstalledModule", ""));
		this.memorySummary = input.getStringOr("MemorySummary", "");
		this.lastFieldId = input.getStringOr("LastFieldId", "");
	}
}
