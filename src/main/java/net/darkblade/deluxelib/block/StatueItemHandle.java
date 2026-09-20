package net.darkblade.deluxelib.block;

import org.jetbrains.annotations.Nullable;

public interface StatueItemHandle {
    void deluxelib$setStatueItem(@Nullable StatueItemRenderer renderer);

    @Nullable StatueItemRenderer deluxelib$getStatueItem();
}
