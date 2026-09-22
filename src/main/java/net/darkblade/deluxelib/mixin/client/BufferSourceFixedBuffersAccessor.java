package net.darkblade.deluxelib.mixin.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/**
 * Reaches {@code BufferSource.fixedBuffers} so a {@link net.darkblade.deluxelib.client.render.GlintStyle}
 * can claim one for each of its render types.
 *
 * <p><b>Why a style needs a fixed buffer at all.</b> {@code BufferSource} keeps one shared
 * {@code BufferBuilder} for every render type that has no buffer of its own, and asking it for a
 * second such type <i>ends</i> the first. {@code ItemRenderer.getFoilBufferDirect} asks for the
 * glint and then for the item and hands both to one {@code VertexMultiConsumer}, so a glint on the
 * shared builder is closed before a single vertex reaches it — "BufferBuilder not started", once per
 * item drawn. Vanilla never trips on this because {@code RenderBuffers} reserves a buffer for all
 * five of its glint types up front.
 *
 * <p><b>Why the map, and not the constructor.</b> Forge 1.20.1 has no {@code RegisterRenderBuffersEvent}
 * — that is real, and it is why 26.1's registration deadline has no counterpart here. But a mixin on
 * {@code RenderBuffers.<init>} would be no use either: it runs before mod setup, when no style has
 * been declared yet. What makes claiming a buffer late possible is that the map handed to
 * {@code immediateWithBuffers} is stored, not copied, so it is still the live one afterwards.
 *
 * <p>Order matters as much as existence. {@code endBatch} draws the shared builder first and then
 * the fixed buffers in insertion order, which is what puts a glint on top of the item it belongs to;
 * appending at the end keeps a styled glint after both the item and vanilla's own glints, exactly
 * where the equal depth test needs it.
 *
 * <p>The map behind this is a {@code Object2ObjectLinkedOpenHashMap} and mutable. The one behind
 * {@code crumblingBufferSource} is an {@code ImmutableMap}, so only the source reached through
 * {@code RenderBuffers.bufferSource()} may be written to.
 */
@Mixin(MultiBufferSource.BufferSource.class)
public interface BufferSourceFixedBuffersAccessor {

    @Accessor("fixedBuffers")
    Map<RenderType, BufferBuilder> deluxelib$fixedBuffers();
}
