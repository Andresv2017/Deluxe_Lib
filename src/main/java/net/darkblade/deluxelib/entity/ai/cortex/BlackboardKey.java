package net.darkblade.deluxelib.entity.ai.cortex;

import net.minecraft.world.phys.Vec3;

/**
 * Clave tipada para el {@link Blackboard}. Identificada por su nombre, lleva el valor que se
 * devuelve cuando no hay nada guardado.
 *
 * <p>Declara las claves como constantes {@code static final} en una clase por mob: son baratas,
 * pero crear una nueva en cada tick desperdicia memoria para nada.</p>
 *
 * @param <T> tipo del valor
 */
public record BlackboardKey<T>(String key, T defaultValue) {

    public static <T> BlackboardKey<T> of(String key, T defaultValue) {
        return new BlackboardKey<>(key, defaultValue);
    }

    public static BlackboardKey<Integer> ofInt(String key) {
        return new BlackboardKey<>(key, 0);
    }

    public static BlackboardKey<Long> ofLong(String key) {
        return new BlackboardKey<>(key, 0L);
    }

    public static BlackboardKey<Float> ofFloat(String key) {
        return new BlackboardKey<>(key, 0F);
    }

    public static BlackboardKey<Double> ofDouble(String key) {
        return new BlackboardKey<>(key, 0D);
    }

    public static BlackboardKey<Boolean> ofBool(String key) {
        return new BlackboardKey<>(key, false);
    }

    public static BlackboardKey<String> ofString(String key) {
        return new BlackboardKey<>(key, "");
    }

    public static BlackboardKey<Vec3> ofVec3(String key) {
        return new BlackboardKey<>(key, Vec3.ZERO);
    }

}
