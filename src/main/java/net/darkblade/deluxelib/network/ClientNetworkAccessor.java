package net.darkblade.deluxelib.network;

import lombok.experimental.UtilityClass;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Nullable;

@UtilityClass
public final class ClientNetworkAccessor {
    @Contract(pure = true)
    public static @Nullable Player getClientPlayer() {
        return Minecraft.getInstance().player;
    }

    @Contract(pure = true)
    public static @Nullable Level getClientLevel() {
        return Minecraft.getInstance().level;
    }
}
