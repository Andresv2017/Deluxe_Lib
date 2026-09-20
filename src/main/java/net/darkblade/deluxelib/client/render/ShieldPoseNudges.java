package net.darkblade.deluxelib.client.render;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Items that opt in to the small first-person "you are blocking" tilt applied by
 * {@code ItemInHandRendererMixin}.
 *
 * <p><b>Why this exists.</b> Registering a custom shield as vanilla's {@code ShieldItem} is usually
 * the right call: {@code ItemInHandRenderer} applies a hardcoded "raise defensively" transform to
 * {@code BLOCKS_ATTACKS} items <em>except</em> {@code ShieldItem} instances, and that transform
 * rotates a custom shield's own grip into view. But skipping it leaves blocking looking identical to
 * simply holding the shield. The mixin adds a small nudge of its own instead — enough to read, without
 * the ugly vanilla fallback — and this is how an item says it wants it.
 *
 * <p>Opt-in rather than automatic because the nudge is only correct for a shield whose model is held
 * roughly like vanilla's; applying it to every {@code ShieldItem} in the game would move other mods'
 * shields around uninvited.
 *
 * <p>The tilt itself lives in the mixin, one shared set of numbers, not here. If a consumer ever needs
 * its own, this set can become a map without breaking anyone — whereas publishing per-item transforms
 * now would fix a shape nobody has asked for yet.
 *
 * <p>Registration is {@code synchronized} for the same reason {@code StatueRegistry.register} and
 * {@code HelmetInteriors.register} are: {@code FMLClientSetupEvent} extends
 * {@code ParallelDispatchEvent}, so two consumers can register at the same moment.
 */
public final class ShieldPoseNudges {

    /** Identity-based: items are singletons, and this is read once per hand per frame. */
    private static final Set<Item> OPTED_IN = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * Opts {@code item} in to the blocking nudge. Call from {@code FMLClientSetupEvent}.
     *
     * <p>Takes a {@link Supplier} rather than an {@link Item} so a {@code DeferredItem} can be passed
     * straight through — resolving it eagerly at field-init time would be too early.
     */
    public static synchronized void register(Supplier<? extends Item> item) {
        OPTED_IN.add(item.get());
    }

    /** Whether {@code stack}'s item asked for the blocking nudge. */
    public static boolean isRegistered(ItemStack stack) {
        return !OPTED_IN.isEmpty() && OPTED_IN.contains(stack.getItem());
    }

    private ShieldPoseNudges() {}
}
