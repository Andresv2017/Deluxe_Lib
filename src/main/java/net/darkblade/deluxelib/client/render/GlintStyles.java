package net.darkblade.deluxelib.client.render;

import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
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
 * <p>Unlike 26.1 there is <b>no deadline</b> for registering. That version had to claim a fixed
 * render buffer before {@code Minecraft} built them, and a style registered late drew nothing at
 * all; see the note on {@link GlintStyle}. Here {@code FMLClientSetupEvent} is early enough.
 */
public final class GlintStyles {

    private record Entry(Predicate<ItemStack> matches, GlintStyle style) { }

    private static final List<Entry> STYLES = new ArrayList<>();

    public static synchronized void register(@NotNull Predicate<ItemStack> matches,
                                             @NotNull GlintStyle style) {
        STYLES.add(new Entry(matches, style));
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
