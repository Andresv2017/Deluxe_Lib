package net.darkblade.deluxelib.network;

import io.netty.buffer.ByteBuf;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.experimental.FieldDefaults;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

public final class ExtendedFriendlyByteBuf extends FriendlyByteBuf {
    public ExtendedFriendlyByteBuf(@NotNull ByteBuf source) {
        super(source);
    }

    public <T> void writeList(@NotNull List<T> list, @NotNull BiConsumer<FriendlyByteBuf, T> writer) {
        BufUtils.writeList(this, list, writer);
    }

    public <T> @NotNull List<T> readList(@NotNull Function<FriendlyByteBuf, T> reader) {
        return BufUtils.readList(this, reader);
    }

    public @NotNull Vec3 readVec3() {
        return BufUtils.readVec3(this);
    }

    public void writeVec3(@NotNull Vec3 vec) {
        BufUtils.writeVec3(this, vec);
    }

    public void writeAny(@Nullable Object value) {
        if (value == null) {
            this.writeByte(NetProperty.NULL.getId());
        } else {
            NetProperty prop = NetProperty.fromClass(value.getClass());
            if (prop != NetProperty.NULL) {
                this.writeByte(prop.getId());
                prop.write(this, value);
            } else {
                throw new IllegalArgumentException("Unsupported network property type: " + value.getClass().getName());
            }
        }
    }

    public @Nullable Object readAny() {
        Object result = null;
        int id = this.readByte();
        NetProperty property = NetProperty.fromId(id);
        if (property != NetProperty.NULL) {
            result = property.read(this);
        }
        return result;
    }

    @Getter
    @AllArgsConstructor
    @FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
    public enum NetProperty {
        NULL(0, Void.class, (buf, val) -> {
        }, buf -> null),
        INT(1, Integer.class, (buf, val) -> buf.writeVarInt((Integer) val), FriendlyByteBuf::readVarInt),
        BOOLEAN(2, Boolean.class, (buf, val) -> buf.writeBoolean((Boolean) val), FriendlyByteBuf::readBoolean),
        FLOAT(3, Float.class, (buf, val) -> buf.writeFloat((Float) val), FriendlyByteBuf::readFloat),
        STRING(4, String.class, (buf, val) -> buf.writeUtf((String) val), FriendlyByteBuf::readUtf),
        DOUBLE(5, Double.class, (buf, val) -> buf.writeDouble((Double) val), FriendlyByteBuf::readDouble),
        LONG(6, Long.class, (buf, val) -> buf.writeVarLong((Long) val), FriendlyByteBuf::readVarLong),
        UUID(7, UUID.class, (buf, val) -> buf.writeUUID((UUID) val), FriendlyByteBuf::readUUID),
        VECTOR3F(8, Vector3f.class, (buf, val) -> buf.writeVector3f((Vector3f) val), FriendlyByteBuf::readVector3f),
        VEC3(9, Vec3.class, (buf, val) -> {
            Vec3 vec = (Vec3) val;
            buf.writeDouble(vec.x);
            buf.writeDouble(vec.y);
            buf.writeDouble(vec.z);
        }, buf -> new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())),
        ITEM_STACK(10, ItemStack.class, (buf, val) -> buf.writeItem((ItemStack) val), FriendlyByteBuf::readItem);

        int id;
        Class<?> clazz;
        BiConsumer<ExtendedFriendlyByteBuf, Object> writer;
        Function<ExtendedFriendlyByteBuf, Object> reader;

        public void write(@NotNull ExtendedFriendlyByteBuf buf, Object value) {
            this.writer.accept(buf, value);
        }

        public Object read(@NotNull ExtendedFriendlyByteBuf buf) {
            return this.reader.apply(buf);
        }

        public static @NotNull NetProperty fromId(int id) {
            return Arrays.stream(values()).filter(property -> property.id == id).findFirst().orElse(NULL);
        }

        public static @NotNull NetProperty fromClass(@NotNull Class<?> clazz) {
            return Arrays.stream(values()).filter(property -> property.clazz.isAssignableFrom(clazz)).findFirst().orElse(NULL);
        }
    }
}
