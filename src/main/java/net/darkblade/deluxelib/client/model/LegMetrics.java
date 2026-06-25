package net.darkblade.deluxelib.client.model;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

@OnlyIn(Dist.CLIENT)
@Data
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public final class LegMetrics {
    float offset, weight;

    @Contract("_ -> new")
    public @NotNull LegMetrics combine(@NotNull LegMetrics other) {
        return new LegMetrics(this.offset + other.offset, this.weight + other.weight);
    }
}
