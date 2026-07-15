package net.darkblade.deluxelib.network.packet;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.darkblade.deluxelib.anim.BaseAnimation;
import net.darkblade.deluxelib.anim.Animatable;
import net.darkblade.deluxelib.anim.Animation;
import net.darkblade.deluxelib.network.AbstractNetworkPacket;
import net.darkblade.deluxelib.network.ClientPacketContext;
import net.darkblade.deluxelib.network.ExtendedFriendlyByteBuf;
import net.darkblade.deluxelib.network.PacketSide;
import net.darkblade.deluxelib.network.Side;
import org.jetbrains.annotations.NotNull;

@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@PacketSide(side = Side.CLIENT)
public final class AnimationSyncClientboundPacket extends AbstractNetworkPacket<AnimationSyncClientboundPacket> {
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
    protected void executeClient(@NotNull ClientPacketContext context) {
        Level level = context.getLevel();
        if (level != null) {
            Entity entity = level.getEntity(this.entityId);
            if (entity instanceof Animatable<?> animatable) {
                Animation animation = animatable.animator().getByName(this.animationName);
                if (animation instanceof BaseAnimation base) {
                    if (this.stopFlag) {
                        base.stopInternal();
                    } else {
                        base.setNextAnimation(this.next);
                        base.setPlaying(true);
                        base.setTick(0);
                        base.setTicksRemaining(base.getDuration());
                        base.source().reset();
                        base.source().start(entity.tickCount);
                    }
                }
            }
        }
    }
}
