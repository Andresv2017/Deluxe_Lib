package net.darkblade.deluxelib.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.RegistryObject;
import net.minecraftforge.registries.DeferredRegister;
import org.jetbrains.annotations.NotNull;

import java.util.function.Supplier;

public class StatueBlockEntity extends BlockEntity {
    private final StatueType statueType;

    public StatueBlockEntity(BlockEntityType<?> type, @NotNull BlockPos pos, @NotNull BlockState state,
                              StatueType statueType) {
        super(type, pos, state);
        this.statueType = statueType;
    }

    public StatueType statueType() {
        return statueType;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static RegistryObject<BlockEntityType<StatueBlockEntity>> registerType(
            DeferredRegister<BlockEntityType<?>> registry, String name,
            Supplier<? extends Block> block, StatueType statueType) {
        return registry.register(name, () -> {
            BlockEntityType<StatueBlockEntity>[] self = new BlockEntityType[1];
            // 1.20.1's BlockEntityType constructor takes a Set of valid blocks and a datafixer
            // Type; the single-block + no-Type form 26.1 uses arrived later.
            self[0] = new BlockEntityType<>((pos, state) ->
                    new StatueBlockEntity(self[0], pos, state, statueType), java.util.Set.of(block.get()), null);
            return self[0];
        });
    }
}
