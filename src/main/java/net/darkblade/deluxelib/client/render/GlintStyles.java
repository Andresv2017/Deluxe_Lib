package net.darkblade.deluxelib.client.render;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.logging.LogUtils;
import net.darkblade.deluxelib.mixin.client.BufferSourceFixedBuffersAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The registry for {@link GlintStyle}: which stacks glint, and with which texture.
 *
 * <p><b>Indexed by a predicate, not by an {@code Item}.</b> 26.1 indexes by data component, for a
 * reason that survives the version: the case this feature exists for — marinated food — is a mark
 * that attaches to <i>any</i> food, so indexing by item would mean keeping an exhaustive list.
 * 1.20.1 has no data components, and the honest equivalent of "does this stack carry the mark" is a
 * predicate over the stack. A mod registers {@code MarinatedFood::is} and nothing else changes.
 *
 * <p>Registration order resolves ties: if a stack matches two predicates, the one registered first
 * wins.
 *
 * <p><b>Register from {@code FMLClientSetupEvent}</b> — from its {@code enqueueWork}, so it runs on
 * the render thread. Registering is what claims the style's render buffers, and that needs a
 * {@code Minecraft} to claim them from. 26.1 has a deadline here and this does not: there the claim
 * goes through {@code RegisterRenderBuffersEvent} and a style declared after it drew nothing, while
 * here the map stays writable for as long as the client runs. What both versions share is that the
 * claim is <i>mandatory</i>; {@link #claimBuffers} says what breaks without it.
 */
public final class GlintStyles {

    private static final Logger LOGGER = LogUtils.getLogger();

    private record Entry(Predicate<ItemStack> matches, GlintStyle style) { }

    private static final List<Entry> STYLES = new ArrayList<>();

    public static synchronized void register(@NotNull Predicate<ItemStack> matches,
                                             @NotNull GlintStyle style) {
        STYLES.add(new Entry(matches, style));
        claimBuffers(style);
    }

    /**
     * Gives each of the style's five render types a {@code BufferBuilder} of its own.
     *
     * <p>Without this the glint shares one builder with every other unclaimed render type, and
     * {@code ItemRenderer.getFoilBufferDirect} — which asks for the glint and then for the item
     * sheet, and hands both to a single {@code VertexMultiConsumer} — closes it between the two
     * calls. Every item drawn then throws "BufferBuilder not started" out of the hotbar overlay.
     * Vanilla's own five glints are claimed the same way, in {@code RenderBuffers}' constructor.
     *
     * <p>Claiming also settles the draw order: {@code endBatch} flushes the shared builder first and
     * the claimed ones after, in the order they were claimed, so a styled glint lands after the item
     * it sits on — which is what its <i>equal</i> depth test requires to be visible at all.
     *
     * <p>Only the source behind {@code RenderBuffers.bufferSource()} may be written to; the
     * crumbling one holds an immutable map. {@code putIfAbsent} so a style registered twice, or two
     * styles sharing a texture, claim once.
     */
    private static void claimBuffers(GlintStyle style) {
        Minecraft minecraft = Minecraft.getInstance();
        RenderBuffers buffers = minecraft == null ? null : minecraft.renderBuffers();
        if (buffers == null) {
            LOGGER.error("[DLXGLINT] the glint style for {} was registered before the client had its "
                    + "render buffers, so it could not claim one and will crash the item renderer. "
                    + "Register from FMLClientSetupEvent.enqueueWork, not from the mod constructor.",
                    style.texture());
            return;
        }
        Map<RenderType, BufferBuilder> fixed =
                ((BufferSourceFixedBuffersAccessor) buffers.bufferSource()).deluxelib$fixedBuffers();
        for (RenderType type : style.renderTypes()) {
            fixed.putIfAbsent(type, new BufferBuilder(type.bufferSize()));
        }
    }

    public static @Nullable GlintStyle forStack(@NotNull ItemStack stack) {
        if (STYLES.isEmpty() || stack.isEmpty()) {
            return null;
        }
        for (Entry entry : STYLES) {
            if (entry.matches().test(stack)) {
                return entry.style();
            }
        }
        return null;
    }

    /** Whether anything at all is registered, so the hot paths can bail on one field read. */
    public static boolean isEmpty() {
        return STYLES.isEmpty();
    }

    private GlintStyles() {
    }
}
