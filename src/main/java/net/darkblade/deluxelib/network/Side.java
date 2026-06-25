package net.darkblade.deluxelib.network;

import net.minecraftforge.fml.LogicalSide;
import org.jetbrains.annotations.NotNull;

public enum Side {
    CLIENT,
    SERVER;

    public boolean matches(@NotNull LogicalSide side) {
        return this == CLIENT ? side.isClient() : side.isServer();
    }
}
