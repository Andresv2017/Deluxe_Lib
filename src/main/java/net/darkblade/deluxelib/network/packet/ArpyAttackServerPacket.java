package net.darkblade.deluxelib.network.packet;

import net.darkblade.deluxelib.network.AbstractNetworkPacket;
import net.darkblade.deluxelib.network.ExtendedFriendlyByteBuf;
import net.darkblade.deluxelib.network.PacketSide;
import net.darkblade.deluxelib.network.ServerPacketContext;
import net.darkblade.deluxelib.network.Side;
import net.darkblade.deluxelib.test.ArpyEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.NotNull;

/**
 * Client → server: the pilot left-clicked, so fire the arpy's dive strike.
 *
 * <p>No target id is needed. The attack is the arpy's own move, not a generic melee swing: the
 * server raises {@code isDiving()} for the length of one swing, which both plays {@code dive_attack}
 * and arms the {@code HitWindow} hanging off that animation — that window is what applies damage,
 * knockback and hit-once dedup, exactly as it does for the AI-driven {@code DiveAttackGoal}. The
 * pilot's job is to fly the arpy onto the target and click.
 */
@PacketSide(side = Side.SERVER)
public final class ArpyAttackServerPacket extends AbstractNetworkPacket<ArpyAttackServerPacket> {

    private int arpyId;

    /** Required by {@code NetworkCreator.decodeFast}, which instantiates packets reflectively. */
    public ArpyAttackServerPacket() {}

    public ArpyAttackServerPacket(int arpyId) {
        this.arpyId = arpyId;
    }

    @Override
    protected void read(@NotNull ExtendedFriendlyByteBuf buf) {
        this.arpyId = buf.readVarInt();
    }

    @Override
    protected void write(@NotNull ExtendedFriendlyByteBuf buf) {
        buf.writeVarInt(this.arpyId);
    }

    @Override
    protected void executeServer(@NotNull ServerPacketContext context) {
        ServerLevel level = context.level;
        if (level == null || context.player == null) {
            return;
        }
        Entity entity = level.getEntity(this.arpyId);
        if (entity instanceof ArpyEntity arpy && arpy.getControllerId() == context.player.getId()) {
            arpy.performControlledAttack();
        }
    }
}
