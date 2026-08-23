package dev.companionai.objects;

import dev.companionai.registry.ModBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public class AgentCrateBlockEntity extends BlockEntity implements Container, MenuProvider {
	public static final int SIZE = 27;

	private final NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
	private String objectId = "";
	@Nullable
	private UUID ownerUuid;

	public AgentCrateBlockEntity(BlockPos pos, BlockState state) {
		super(ModBlockEntities.AGENT_CRATE, pos, state);
	}

	// ------------------------------------------------------------------

	public String getObjectId() {
		return objectId;
	}

	public void setObjectId(String objectId) {
		this.objectId = objectId;
		setChanged();
	}

	@Nullable
	public UUID getOwnerUuid() {
		return ownerUuid;
	}

	public void setOwnerUuid(@Nullable UUID ownerUuid) {
		this.ownerUuid = ownerUuid;
		setChanged();
	}

	public boolean mayOpen(Player player) {
		return ownerUuid == null || ownerUuid.equals(player.getUUID());
	}

	// ------------------------------------------------------------------
	// Helpers used by the farming job (the ONLY inventory access it has)
	// ------------------------------------------------------------------

	public int countItem(Item item) {
		int total = 0;
		for (ItemStack stack : items) {
			if (stack.is(item)) {
				total += stack.getCount();
			}
		}
		return total;
	}

	/** Removes exactly one of the given item; returns false if none present. */
	public boolean takeOne(Item item) {
		for (int slot = 0; slot < items.size(); slot++) {
			ItemStack stack = items.get(slot);
			if (stack.is(item)) {
				stack.shrink(1);
				if (stack.isEmpty()) {
					items.set(slot, ItemStack.EMPTY);
				}
				setChanged();
				return true;
			}
		}
		return false;
	}

	/** Merges the stack into the crate; returns the leftover that did not fit. */
	public ItemStack insert(ItemStack inserted) {
		if (inserted.isEmpty()) {
			return ItemStack.EMPTY;
		}
		ItemStack remaining = inserted.copy();
		for (int slot = 0; slot < items.size() && !remaining.isEmpty(); slot++) {
			ItemStack existing = items.get(slot);
			if (existing.isEmpty()) {
				items.set(slot, remaining);
				remaining = ItemStack.EMPTY;
			} else if (ItemStack.isSameItemSameComponents(existing, remaining)) {
				int room = existing.getMaxStackSize() - existing.getCount();
				if (room > 0) {
					int moved = Math.min(room, remaining.getCount());
					existing.grow(moved);
					remaining.shrink(moved);
				}
			}
		}
		setChanged();
		return remaining;
	}

	public boolean hasRoomFor(ItemStack stack) {
		int needed = stack.getCount();
		for (ItemStack existing : items) {
			if (existing.isEmpty()) {
				return true;
			}
			if (ItemStack.isSameItemSameComponents(existing, stack)) {
				needed -= existing.getMaxStackSize() - existing.getCount();
				if (needed <= 0) {
					return true;
				}
			}
		}
		return false;
	}

	public int freeSlots() {
		int free = 0;
		for (ItemStack stack : items) {
			if (stack.isEmpty()) {
				free++;
			}
		}
		return free;
	}

	// ------------------------------------------------------------------
	// Container
	// ------------------------------------------------------------------

	@Override
	public int getContainerSize() {
		return SIZE;
	}

	@Override
	public boolean isEmpty() {
		for (ItemStack stack : items) {
			if (!stack.isEmpty()) {
				return false;
			}
		}
		return true;
	}

	@Override
	public ItemStack getItem(int slot) {
		return items.get(slot);
	}

	@Override
	public ItemStack removeItem(int slot, int amount) {
		ItemStack result = ContainerHelper.removeItem(items, slot, amount);
		if (!result.isEmpty()) {
			setChanged();
		}
		return result;
	}

	@Override
	public ItemStack removeItemNoUpdate(int slot) {
		return ContainerHelper.takeItem(items, slot);
	}

	@Override
	public void setItem(int slot, ItemStack stack) {
		items.set(slot, stack);
		setChanged();
	}

	@Override
	public boolean stillValid(Player player) {
		return Container.stillValidBlockEntity(this, player) && mayOpen(player);
	}

	@Override
	public void clearContent() {
		items.clear();
		setChanged();
	}

	// ------------------------------------------------------------------
	// MenuProvider: vanilla 9x3 chest UI, no custom screen needed
	// ------------------------------------------------------------------

	@Override
	public Component getDisplayName() {
		return Component.translatable("container.companionai.agent_crate");
	}

	@Override
	@Nullable
	public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
		return ChestMenu.threeRows(containerId, playerInventory, this);
	}

	// ------------------------------------------------------------------

	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		if (level != null && !level.isClientSide()) {
			net.minecraft.world.Containers.dropContents(level, pos, this);
		}
		super.preRemoveSideEffects(pos, state);
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		ContainerHelper.saveAllItems(output, items);
		output.putString("ObjectId", objectId);
		output.storeNullable("Owner", UUIDUtil.CODEC, ownerUuid);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		items.clear();
		ContainerHelper.loadAllItems(input, items);
		this.objectId = input.getStringOr("ObjectId", "");
		this.ownerUuid = input.read("Owner", UUIDUtil.CODEC).orElse(null);
	}
}
