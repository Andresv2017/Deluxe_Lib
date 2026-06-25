package net.darkblade.deluxelib.network.packet;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.darkblade.deluxelib.anim.BaseAnimation;
import net.darkblade.deluxelib.anim.IAnimateable;
import net.darkblade.deluxelib.anim.IAnimation;
import net.darkblade.deluxelib.network.AbstractNetworkPacket;
import net.darkblade.deluxelib.network.ExtendedFriendlyByteBuf;
import net.darkblade.deluxelib.network.PacketSide;
import net.darkblade.deluxelib.network.ServerPacketContext;
import net.darkblade.deluxelib.network.Side;
import org.jetbrains.annotations.NotNull;

@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@PacketSide(side = Side.SERVER)
public final class AnimationSyncServerPacket extends AbstractNetworkPacket<AnimationSyncServerPacket> {
    int entityId;
    String animationName;
    boolean stopFlag;
    String next;

    @Override
    protected void read(@NotNull ExtendedFriendlyByteBuf buf) {
        this.entityId = buf.readVarInt();
        this.animationName = buf.readUtf();
        this.stopFlag = buf.readBoolean();
        this.next = buf.readBoolean() ? buf.readUtf() : null;
    }

    @Override
    protected void write(@NotNull ExtendedFriendlyByteBuf buf) {
        buf.writeVarInt(this.entityId);
        buf.writeUtf(this.animationName);
        buf.writeBoolean(this.stopFlag);
        if (this.next != null) {
            buf.writeBoolean(true);
            buf.writeUtf(this.next);
        } else {
            buf.writeBoolean(false);
        }
    }

    @Override
    protected void executeServer(@NotNull ServerPacketContext context) {
        Level level = context.level;
        if (level != null) {
            Entity entity = level.getEntity(this.entityId);
            if (entity instanceof IAnimateable<?> animateable) {
                IAnimation animation = animateable.getAnimator().getByName(this.animationName);
                if (animation instanceof BaseAnimation base) {
                    if (this.stopFlag) {
                        base.stopInternal();
                        base.syncStop((LivingEntity) entity);
                    } else {
                        base.setNextAnimation(this.next);
                        base.startInternal();
                        base.syncPlay((LivingEntity) entity, this.animationName, this.next);
                    }
                }
            }
        }
    }
}
