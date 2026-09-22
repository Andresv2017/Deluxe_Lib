package net.darkblade.deluxelib.client.render;

import net.minecraft.ChatFormatting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import java.util.EnumMap;
import java.util.Map;

/**
 * Live, in-game tuner for item {@code display} transforms — the item-render counterpart of
 * {@link RiderPoseTuner}. Run {@code /itempose}, cycle to the display context you care about, and
 * nudge the item with the NUMPAD until it sits right, then press {@code 0} to print a ready-to-paste
 * {@code display.<context>} block. Debug tool: client-side only, state is global and not persisted.
 * Built on {@link NumpadAxisTuner} for the toggle/dispatch/status/print skeleton shared with the
 * library's other numpad tuners — but keeps its own per-item/per-context targeting layer on top
 * (cycled with {@code *}/{@code /}, selected with {@link #setTarget}), since no other tuner needs
 * that second dimension and forcing it into the shared base would only complicate it for one caller.
 *
 * <p>Values are <b>absolute</b>: {@code ItemRendererMixin} seeds each context from the model's
 * current transform the first time it renders (so you start from what the model already has), then
 * <b>replaces</b> that transform with the tuner's, for the targeted item and selected context only.
 * Because the tuner edits the same {@link ItemTransform} the model bakes, the numbers printed by
 * {@code 0} drop straight into {@code display.<context>} with no delta math.</p>
 *
 * <p>26.1 hooks this in through {@code ItemStackRenderStateMixin}, part of the 1.21.4+ item render
 * rework. 1.20.1 has no render-state object to seed from: {@code ItemRenderer.render} still reads
 * the transform straight off the {@link net.minecraft.client.resources.model.BakedModel} and hands
 * it to {@code ForgeHooksClient.handleCameraTransforms}, so {@code ItemRendererMixin} redirects that
 * one call instead — same seed-then-replace contract, one call site earlier in the pipeline.</p>
 *
 * <p>Numpad controls while active:
 * <ul>
 *   <li>{@code 5} — cycle mode MOVE → ROTATE → SCALE</li>
 *   <li>{@code *} / {@code /} — cycle the target display context forward / backward</li>
 *   <li>MOVE: {@code 8}/{@code 2} Z, {@code 4}/{@code 6} X, {@code 9}/{@code 3} Y (texels)</li>
 *   <li>ROTATE: {@code 8}/{@code 2} pitch (X), {@code 4}/{@code 6} yaw (Y), {@code 7}/{@code 1} roll (Z)</li>
 *   <li>SCALE: {@code 8}/{@code 2} uniform, {@code 4}/{@code 6} X, {@code 9}/{@code 3} Y, {@code 7}/{@code 1} Z</li>
 *   <li>{@code 0} — print the current context as a {@code display} JSON block</li>
 *   <li>{@code .} — reset the current context back to the model's baked value</li>
 * </ul>
 */
public final class ItemDisplayTuner extends NumpadAxisTuner {

    /** Translation step in texels (1/16 block) — matches the units of {@code display} translation in JSON. */
    private static final float POS_STEP = 0.5F;
    private static final float ROT_STEP = 5.0F;
    private static final float SCALE_STEP = 0.05F;
    private static final float TEXELS_PER_BLOCK = 16.0F;

    private enum Mode { MOVE, ROTATE, SCALE }

    private static final ItemDisplayContext[] CONTEXTS = {
        ItemDisplayContext.FIRST_PERSON_LEFT_HAND,
        ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,
        ItemDisplayContext.THIRD_PERSON_LEFT_HAND,
        ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
        ItemDisplayContext.HEAD,
        ItemDisplayContext.GUI,
        ItemDisplayContext.GROUND,
    };

    private static final class Xform {
        final Vector3f t = new Vector3f();
        final Vector3f r = new Vector3f();
        final Vector3f s = new Vector3f(1.0F, 1.0F, 1.0F);
    }

    // Constructed only after CONTEXTS above is assigned: the constructor initializes contextIndex via
    // indexOf(HEAD), which reads CONTEXTS — Java runs static field initializers in textual declaration
    // order, so this must stay below CONTEXTS (this bit us for real: INSTANCE used to be declared
    // first, and CONTEXTS was still null when the constructor ran, crashing every screen that opens an
    // item tooltip with a NullPointerException in indexOf).
    private static final ItemDisplayTuner INSTANCE = new ItemDisplayTuner();

    private final Map<ItemDisplayContext, Xform> xforms = new EnumMap<>(ItemDisplayContext.class);
    private final Map<ItemDisplayContext, ItemTransform> bases = new EnumMap<>(ItemDisplayContext.class);

    private Mode mode = Mode.MOVE;
    private int contextIndex = indexOf(ItemDisplayContext.HEAD);
    @Nullable
    private Item targetItem;

    private ItemDisplayTuner() {}

    public static boolean toggle() {
        INSTANCE.active = !INSTANCE.active;
        return INSTANCE.active;
    }

    public static boolean isActive() {
        return INSTANCE.active;
    }

    public static void setTarget(@Nullable Item item) {
        if (INSTANCE.targetItem != item) {
            INSTANCE.targetItem = item;
            INSTANCE.clearSeeds();
        }
    }

    public static boolean matchesTarget(ItemStack stack) {
        return INSTANCE.targetItem == null ? !stack.isEmpty() : stack.is(INSTANCE.targetItem);
    }

    public static boolean shouldApply(ItemDisplayContext ctx, boolean tuned) {
        return INSTANCE.active && ctx == context() && (INSTANCE.targetItem == null || tuned);
    }

    public static void seedIfNeeded(ItemDisplayContext ctx, ItemTransform base) {
        if (!INSTANCE.bases.containsKey(ctx)) {
            INSTANCE.bases.put(ctx, base);
            INSTANCE.xforms.put(ctx, fromTransform(base));
        }
    }

    public static ItemTransform buildTransform(ItemDisplayContext ctx) {
        Xform x = INSTANCE.valuesFor(ctx);
        return new ItemTransform(
            new Vector3f(x.r.x, x.r.y, x.r.z),
            new Vector3f(x.t.x / TEXELS_PER_BLOCK, x.t.y / TEXELS_PER_BLOCK, x.t.z / TEXELS_PER_BLOCK),
            new Vector3f(x.s.x, x.s.y, x.s.z));
    }

    public static void resetCurrent() {
        INSTANCE.resetValues();
    }

    public static void onKey(int key, int action) {
        INSTANCE.handleInput(key, action);
    }

    @Override
    protected void resetValues() {
        ItemTransform base = this.bases.get(context());
        if (base != null) {
            this.xforms.put(context(), fromTransform(base));
        } else {
            Xform x = current();
            x.t.zero();
            x.r.zero();
            x.s.set(1.0F, 1.0F, 1.0F);
        }
    }

    @Override
    protected boolean handleKey(int key) {
        switch (key) {
            case GLFW.GLFW_KEY_KP_5 -> cycleMode();
            case GLFW.GLFW_KEY_KP_MULTIPLY -> cycleContext(1);
            case GLFW.GLFW_KEY_KP_DIVIDE -> cycleContext(-1);
            default -> {
                return switch (this.mode) {
                    case MOVE -> nudgeMove(key);
                    case ROTATE -> nudgeRotate(key);
                    case SCALE -> nudgeScale(key);
                };
            }
        }
        return true;
    }

    private void cycleMode() {
        this.mode = Mode.values()[(this.mode.ordinal() + 1) % Mode.values().length];
    }

    private void cycleContext(int dir) {
        this.contextIndex = (this.contextIndex + dir + CONTEXTS.length) % CONTEXTS.length;
    }

    private boolean nudgeMove(int key) {
        Vector3f t = current().t;
        return nudge(key,
            new KeyAxis(GLFW.GLFW_KEY_KP_8, GLFW.GLFW_KEY_KP_2, POS_STEP, d -> t.z += d),
            new KeyAxis(GLFW.GLFW_KEY_KP_4, GLFW.GLFW_KEY_KP_6, POS_STEP, d -> t.x += d),
            new KeyAxis(GLFW.GLFW_KEY_KP_3, GLFW.GLFW_KEY_KP_9, POS_STEP, d -> t.y += d));
    }

    private boolean nudgeRotate(int key) {
        Vector3f r = current().r;
        return nudge(key,
            new KeyAxis(GLFW.GLFW_KEY_KP_8, GLFW.GLFW_KEY_KP_2, ROT_STEP, d -> r.x += d),
            new KeyAxis(GLFW.GLFW_KEY_KP_4, GLFW.GLFW_KEY_KP_6, ROT_STEP, d -> r.y += d),
            new KeyAxis(GLFW.GLFW_KEY_KP_7, GLFW.GLFW_KEY_KP_1, ROT_STEP, d -> r.z += d));
    }

    private boolean nudgeScale(int key) {
        Vector3f s = current().s;
        return nudge(key,
            // 8/2 scales all three axes at once — the "apply a delta" shape covers that as easily
            // as a single field.
            new KeyAxis(GLFW.GLFW_KEY_KP_2, GLFW.GLFW_KEY_KP_8, SCALE_STEP, d -> s.add(d, d, d)),
            new KeyAxis(GLFW.GLFW_KEY_KP_4, GLFW.GLFW_KEY_KP_6, SCALE_STEP, d -> s.x += d),
            new KeyAxis(GLFW.GLFW_KEY_KP_3, GLFW.GLFW_KEY_KP_9, SCALE_STEP, d -> s.y += d),
            new KeyAxis(GLFW.GLFW_KEY_KP_7, GLFW.GLFW_KEY_KP_1, SCALE_STEP, d -> s.z += d));
    }

    private static String targetName() {
        return INSTANCE.targetItem == null ? "ALL" : INSTANCE.targetItem.toString();
    }

    @Override
    protected Component status() {
        Xform x = current();
        return Component.literal(String.format(
                        "[%s | %s | %s] t %.1f %.1f %.1f  r %.0f %.0f %.0f  s %.2f %.2f %.2f",
                        targetName(), context().getSerializedName(), this.mode,
                        x.t.x, x.t.y, x.t.z, x.r.x, x.r.y, x.r.z, x.s.x, x.s.y, x.s.z))
                .withStyle(switch (this.mode) {
                    case MOVE -> ChatFormatting.YELLOW;
                    case ROTATE -> ChatFormatting.AQUA;
                    case SCALE -> ChatFormatting.GREEN;
                });
    }

    @Override
    protected void printValues(@NotNull LocalPlayer player) {
        Xform x = current();
        String block = String.format(
                "\"%s\": { \"rotation\": [%.1f, %.1f, %.1f], \"translation\": [%.2f, %.2f, %.2f], \"scale\": [%.3f, %.3f, %.3f] }",
                context().getSerializedName(),
                x.r.x, x.r.y, x.r.z, x.t.x, x.t.y, x.t.z, x.s.x, x.s.y, x.s.z);
        player.sendSystemMessage(Component.literal("[itempose] paste into the model's \"display\":")
                .withStyle(ChatFormatting.GOLD));
        player.sendSystemMessage(Component.literal(block).withStyle(ChatFormatting.GREEN));
    }

    public static Component helpMessage(boolean enabled) {
        if (!enabled) {
            return Component.literal("[itempose] tuner OFF").withStyle(ChatFormatting.GRAY);
        }
        return Component.literal("[itempose] ON — target " + targetName()
                        + ". NUMPAD: 5 mode (move/rotate/scale), */ cycle context, "
                        + "8/2 4/6 9/3 7/1 nudge, 0 prints display JSON, . resets to model value. "
                        + "Starts on HEAD. Hold/wear an item then re-run /itempose to target it, or /itempose all.")
                .withStyle(ChatFormatting.GOLD);
    }

    private static Xform fromTransform(ItemTransform t) {
        Xform x = new Xform();
        x.t.set(t.translation.x() * TEXELS_PER_BLOCK, t.translation.y() * TEXELS_PER_BLOCK, t.translation.z() * TEXELS_PER_BLOCK);
        x.r.set(t.rotation.x(), t.rotation.y(), t.rotation.z());
        x.s.set(t.scale.x(), t.scale.y(), t.scale.z());
        return x;
    }

    private void clearSeeds() {
        this.bases.clear();
        this.xforms.clear();
    }

    private Xform current() {
        return valuesFor(context());
    }

    private Xform valuesFor(ItemDisplayContext ctx) {
        return this.xforms.computeIfAbsent(ctx, k -> new Xform());
    }

    private static ItemDisplayContext context() {
        return CONTEXTS[INSTANCE.contextIndex];
    }

    private static int indexOf(ItemDisplayContext ctx) {
        for (int i = 0; i < CONTEXTS.length; i++) {
            if (CONTEXTS[i] == ctx) {
                return i;
            }
        }
        return 0;
    }
}
