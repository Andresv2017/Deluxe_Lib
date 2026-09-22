package net.darkblade.deluxelib.client.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * A custom-textured enchantment glint: vanilla's glint exactly, sampled from a different PNG, so it
 * scrolls and blends the same way and only the colour changes.
 *
 * <p>This exists because <b>the glint's colour lives inside the texture file</b>, not in any
 * parameter. Vanilla's five glint {@link RenderType}s are {@code private static final} fields whose
 * texture is baked into a {@code TextureStateShard} at class-init time, so the only way to recolour
 * one is to build a parallel set. That is all this class is.
 *
 * <p><b>Why five and not one.</b> Vanilla picks between them, and the choice has to be mirrored or
 * the glint draws wrong in some contexts. {@code ItemRenderer.getFoilBuffer} picks the translucent
 * one under shader transparency on the translucent item sheet, and otherwise the item or the entity
 * one; {@code getFoilBufferDirect}, which the GUI goes through, picks between the two <i>direct</i>
 * variants, which differ from their siblings only in the shader. {@link #forFoilBuffer} and
 * {@link #forFoilBufferDirect} reproduce those two decisions line for line.
 *
 * <p><b>Why it extends {@code RenderType} without ever being used as one.</b> The shard constants
 * this needs — {@code RENDERTYPE_GLINT_SHADER}, {@code GLINT_TRANSPARENCY}, {@code GLINT_TEXTURING}
 * and their siblings — are {@code protected static} in {@link RenderStateShard}, which
 * {@code RenderType} extends. Subclassing is how they become reachable. The arguments handed to
 * {@code super} are placeholders and are never drawn with.
 *
 * <p><b>Built lazily</b>, on first use rather than in the constructor. A style is declared while the
 * mod is being constructed, which on a client is before {@code Minecraft} exists; building a render
 * type that early would force the shader shards to initialise ahead of their time.
 *
 * <p>The texture wants an {@code .mcmeta} beside it containing {@code "blur": true}, exactly as
 * vanilla's does: without it the glint streaks look aliased as they scroll.
 *
 * <p>One 26.1 concern does <b>not</b> apply here. There, a style had to claim a fixed render buffer
 * through {@code RegisterRenderBuffersEvent} or it would draw nothing. Forge 1.20.1 has no such
 * event and needs none: {@code MultiBufferSource.BufferSource} falls back to its shared builder for
 * any render type it does not know, and flushes the previous one when it switches — which, for a
 * glint drawn with an <i>equal</i> depth test, is exactly the order it needs.
 */
public class GlintStyle extends RenderType {

    private final ResourceLocation texture;

    private RenderType glint;
    private RenderType glintDirect;
    private RenderType entityGlint;
    private RenderType entityGlintDirect;
    private RenderType glintTranslucent;

    public GlintStyle(@NotNull ResourceLocation texture) {
        super("deluxelib:glint_style_holder", DefaultVertexFormat.POSITION_TEX,
                VertexFormat.Mode.QUADS, 256, false, false, () -> { }, () -> { });
        this.texture = texture;
    }

    public @NotNull ResourceLocation texture() {
        return this.texture;
    }

    private void ensureBuilt() {
        if (this.glint != null) {
            return;
        }
        String name = this.texture.getNamespace() + "/" + this.texture.getPath();
        this.glint = this.build(name + "#glint",
                RENDERTYPE_GLINT_SHADER, GLINT_TEXTURING, false);
        this.glintDirect = this.build(name + "#glint_direct",
                RENDERTYPE_GLINT_DIRECT_SHADER, GLINT_TEXTURING, false);
        this.entityGlint = this.build(name + "#entity_glint",
                RENDERTYPE_ENTITY_GLINT_SHADER, ENTITY_GLINT_TEXTURING, true);
        this.entityGlintDirect = this.build(name + "#entity_glint_direct",
                RENDERTYPE_ENTITY_GLINT_DIRECT_SHADER, ENTITY_GLINT_TEXTURING, false);
        this.glintTranslucent = this.build(name + "#glint_translucent",
                RENDERTYPE_GLINT_TRANSLUCENT_SHADER, GLINT_TEXTURING, true);
    }

    /**
     * Vanilla's composite state with our texture in place of theirs.
     *
     * <p>The five differ in only three things — the shader, the texturing, and whether they target
     * the item-entity buffer — so those are the three parameters. Everything else is copied from
     * vanilla's own definitions and must stay copied: the equal depth test in particular is what
     * makes a glint sit exactly on the item's pixels instead of floating over them.
     */
    private RenderType build(String name, ShaderStateShard shader, TexturingStateShard texturing,
                             boolean itemEntityTarget) {
        CompositeState.CompositeStateBuilder state = CompositeState.builder()
                .setShaderState(shader)
                .setTextureState(new RenderStateShard.TextureStateShard(this.texture, true, false))
                .setWriteMaskState(COLOR_WRITE)
                .setCullState(NO_CULL)
                .setDepthTestState(EQUAL_DEPTH_TEST)
                .setTransparencyState(GLINT_TRANSPARENCY)
                .setTexturingState(texturing);
        if (itemEntityTarget) {
            state = state.setOutputState(ITEM_ENTITY_TARGET);
        }
        // La sobrecarga de cinco argumentos que usa vanilla es de paquete; la publica es esta, y
        // los dos booleanos son los que aquella le pasa: ni afecta al desmoronado ni se ordena al
        // subir.
        return create(name, DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.QUADS, 256,
                false, false, state.createCompositeState(false));
    }

    /** Mirrors {@code ItemRenderer.getFoilBuffer}'s choice. */
    public @NotNull RenderType forFoilBuffer(@NotNull RenderType base, boolean isItem) {
        this.ensureBuilt();
        if (Minecraft.useShaderTransparency() && base == Sheets.translucentItemSheet()) {
            return this.glintTranslucent;
        }
        return isItem ? this.glint : this.entityGlint;
    }

    /** Mirrors {@code ItemRenderer.getFoilBufferDirect}'s choice. */
    public @NotNull RenderType forFoilBufferDirect(boolean noEntity) {
        this.ensureBuilt();
        return noEntity ? this.glintDirect : this.entityGlintDirect;
    }
}
