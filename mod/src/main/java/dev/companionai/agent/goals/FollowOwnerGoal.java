package dev.companionai.agent.goals;

import dev.companionai.agent.CompanionEntity;
import dev.companionai.agent.CompanionState;

import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;

import java.util.EnumSet;

public class FollowOwnerGoal extends Goal {
	private final CompanionEntity companion;
	private final double speed;
	private final double startDistance;
	private final double stopDistance;
	private Player owner;
	private int repathDelay;

	public FollowOwnerGoal(CompanionEntity companion, double speed, double startDistance, double stopDistance) {
		this.companion = companion;
		this.speed = speed;
		this.startDistance = startDistance;
		this.stopDistance = stopDistance;
		this.setFlags(EnumSet.of(Goal.Flag.MOVE));
	}

	@Override
	public boolean canUse() {
		if (companion.isBusyWithJob()) {
			return false;
		}
		Player player = companion.getOwner();
		if (player == null || player.isSpectator()) {
			return false;
		}
		if (companion.distanceToSqr(player) < startDistance * startDistance) {
			return false;
		}
		this.owner = player;
		return true;
	}

	@Override
	public boolean canContinueToUse() {
		return !companion.isBusyWithJob()
				&& owner != null
				&& !owner.isSpectator()
				&& companion.distanceToSqr(owner) > stopDistance * stopDistance;
	}

	@Override
	public void start() {
		this.repathDelay = 0;
		companion.setCompanionState(CompanionState.FOLLOW_OWNER);
	}

	@Override
	public void stop() {
		this.owner = null;
		companion.getNavigation().stop();
		if (companion.getCompanionState() == CompanionState.FOLLOW_OWNER) {
			companion.setCompanionState(CompanionState.IDLE);
		}
	}

	@Override
	public void tick() {
		if (owner == null) {
			return;
		}
		companion.getLookControl().setLookAt(owner, 10.0f, 40.0f);
		if (--repathDelay > 0) {
			return;
		}
		this.repathDelay = adjustedTickDelay(10);
		if (companion.distanceToSqr(owner) >= 32.0 * 32.0) {
			// Far behind (for example after the owner teleported): pop over instead of pathing.
			companion.setPos(owner.getX(), owner.getY() + 1.5, owner.getZ());
			companion.getNavigation().stop();
			return;
		}
		companion.getNavigation().moveTo(owner.getX(), owner.getY() + 1.5, owner.getZ(), speed);
	}
}
