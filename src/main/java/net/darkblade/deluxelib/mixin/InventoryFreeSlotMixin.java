package net.darkblade.deluxelib.mixin;

import net.darkblade.deluxelib.entity.perch.PerchManager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps a hotbar slot occupied by a perched companion out of {@link Inventory#getFreeSlot()}, so
 * picked-up items land somewhere else — the slot behaves as if it already held something, which from
 * the player's point of view it does.
 *
 * <p><b>Why here and not on the pickup itself.</b> {@code getFreeSlot()} is the single place vanilla
 * decides "where does a new stack go when nothing can absorb it": {@code addResource} falls back to
 * it, and so do {@code addAndPickItem} and {@code placeItemBackInInventory}. Every one of those
 * should skip an occupied slot, so covering the chooser covers them all at once. The other chooser,
 * {@code getSlotWithRemainingSpace}, needs no guard: it only ever returns a slot that already holds a
 * compatible stack, and a perch slot is empty by construction.
 *
 * <p>Returns the next free slot after the occupied one rather than {@code -1}, so an occupied hand
 * never makes the rest of a half-empty inventory unreachable.
 *
 * <p>The lookup is O(1) through {@link PerchManager} on purpose — this runs on the path of every item
 * pickup in the game, so anything that searched the level here would be indefensible.
 */
@Mixin(Inventory.class)
public abstract class InventoryFreeSlotMixin {

    @Shadow
    @Final
    public Player player;

    @Inject(method = "getFreeSlot", at = @At("RETURN"), cancellable = true, require = 0)
    private void deluxelib$skipPerchOccupiedSlot(CallbackInfoReturnable<Integer> cir) {
        int chosen = cir.getReturnValue();
        if (chosen < 0 || this.player == null || this.player.level().isClientSide()) {
            return;
        }
        int occupied = PerchManager.occupiedSlot(this.player);
        if (chosen != occupied) {
            return;
        }
        Inventory inventory = (Inventory) (Object) this;
        for (int slot = chosen + 1; slot < Inventory.INVENTORY_SIZE; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) {
                cir.setReturnValue(slot);
                return;
            }
        }
        cir.setReturnValue(-1);   // nothing else free: treat the inventory as full
    }
}
