package net.darkblade.deluxelib.anim;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * A sound welded to one frame of an animation — see {@link BaseAnimation#sound(AnimSound)}.
 *
 * <p>The point is that the clip owns the sound. Trigger audio separately from the animation that
 * goes with it and the two drift apart the moment anything is asynchronous: the textbook case is
 * vanilla's own ambient-sound roll, which {@code Mob#baseTick} runs on the client and the server
 * independently, each with its own dice, so the sound fires with no relation to the animation the
 * server decided to play. Declared here instead, there is only one clock and one decision.
 *
 * <p><b>{@code frame} is the frame you authored</b>, in clip ticks (20 per second) — the number you
 * read off Blockbench — not the animation's internal logical tick. Those differ whenever
 * {@link BaseAnimation#playbackSpeed(float)} is not 1, because that multiplier is visual-only; the
 * library compensates, and does it when the sound fires rather than when it is declared, so the
 * order you chain the builder in cannot silently desynchronise it. See the class note on
 * {@code BaseAnimation#tickSounds} for the timing model.
 *
 * <p>Builder methods mutate and return {@code this}, like the rest of the library's builders —
 * configure once at registration and leave it. What this object deliberately does <em>not</em> hold
 * is any per-playback state (no "already fired", no cycle counter): that lives in the animation, so
 * one instance can be shared across clips without them treading on each other.
 */
public final class AnimSound {

    private final float frame;
    private final SoundEvent sound;

    private float volume = 1.0F;
    /** Unset means "use the entity's own voice". @see #pitch(float) */
    @Nullable
    private Float pitch;
    private float pitchJitter = 0.0F;
    @Nullable
    private SoundSource category;
    private Predicate<LivingEntity> condition = entity -> true;
    private boolean once = false;

    private AnimSound(float frame, @NotNull SoundEvent sound) {
        this.frame = frame;
        this.sound = sound;
    }

    /**
     * A sound at {@code frame} of the clip, in authored clip ticks (20 per second).
     *
     * <p>Fractional frames are meaningful: the crossing test runs against a continuous phase, so
     * {@code 3.5F} lands on whichever server tick actually straddles that point.
     */
    @NotNull
    public static AnimSound at(float frame, @NotNull SoundEvent sound) {
        return new AnimSound(frame, sound);
    }

    @NotNull
    public AnimSound volume(float volume) {
        this.volume = volume;
        return this;
    }

    /**
     * Fixes the pitch instead of taking the entity's.
     *
     * <p>Left unset — the usual case — the sound uses {@code LivingEntity#getVoicePitch()}, which is
     * what every vanilla mob sound uses and is worth having by default for two reasons: <b>babies
     * sound like babies</b> (vanilla puts them 50% higher, {@code 1.5} against {@code 1.0}), and it
     * already carries its own ±0.2 spread so repeated calls do not sound copy-pasted. An age-swapping
     * clip registered for both an adult and a chick therefore gets the right voice on each with no
     * work at all.
     *
     * <p>Set it and you take over completely: exact value, no baby scaling, no built-in spread. For a
     * sound that must land on a specific note, or when the spread is unwanted. {@link
     * #pitchJitter(float)} is how you add variation back on top.
     */
    @NotNull
    public AnimSound pitch(float pitch) {
        this.pitch = pitch;
        return this;
    }

    /**
     * Random spread applied to the pitch, ± this much.
     *
     * <p>Mostly for use alongside an explicit {@link #pitch(float)}, which has no spread of its own.
     * Stacking it on the default voice pitch works but is rarely wanted — that already jitters by
     * ±0.2.
     */
    @NotNull
    public AnimSound pitchJitter(float pitchJitter) {
        this.pitchJitter = pitchJitter;
        return this;
    }

    /** Defaults to the entity's own {@code getSoundSource()} when left unset. */
    @NotNull
    public AnimSound category(@Nullable SoundSource category) {
        this.category = category;
        return this;
    }

    /**
     * Extra gate checked at fire time. Usually unnecessary — the clip's own play condition already
     * decides whether any of this happens — so reach for it only when one clip needs a sound in some
     * states and not others.
     */
    @NotNull
    public AnimSound condition(@NotNull Predicate<LivingEntity> condition) {
        this.condition = condition;
        return this;
    }

    /**
     * On a {@code REPEATING} clip, play only on the first cycle instead of once per loop. No effect
     * on {@code PLAY_ONCE}.
     */
    @NotNull
    public AnimSound once() {
        this.once = true;
        return this;
    }

    public float frame() {
        return this.frame;
    }

    public boolean isOnce() {
        return this.once;
    }

    /**
     * Server-side: emits the sound at the entity's current position.
     *
     * <p>Positional and static, like every vanilla mob sound ({@code Entity#playSound} does the same
     * thing) — it does not follow the entity for the rest of the clip. Broadcast is handled by
     * {@code Level#playSound} with a null source player, which is what reaches every client in range.
     */
    public void play(@NotNull LivingEntity entity) {
        // Unset pitch defers to the entity, which is where baby scaling lives — see pitch(float).
        float finalPitch = this.pitch != null ? this.pitch : entity.getVoicePitch();
        if (this.pitchJitter > 0.0F) {
            finalPitch += (entity.getRandom().nextFloat() * 2.0F - 1.0F) * this.pitchJitter;
        }
        entity.level().playSound(null, entity.getX(), entity.getY(), entity.getZ(), this.sound,
                this.category != null ? this.category : entity.getSoundSource(),
                this.volume, Math.max(0.0F, finalPitch));
    }

    /** Whether this sound's own gate allows it right now. @see #condition(Predicate) */
    public boolean allows(@NotNull LivingEntity entity) {
        return this.condition.test(entity);
    }
}
