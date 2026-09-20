package net.darkblade.deluxelib.entity.ai.cortex;

import net.darkblade.deluxelib.entity.ai.cortex.routine.Routine;
import net.darkblade.deluxelib.entity.ai.cortex.sense.Sense;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the whole FSM without booting Minecraft.
 *
 * <p>{@link Cortex} is generic in {@code E} and names {@code DamageSource}, {@code LivingEntity}
 * and {@code MobEffectInstance} only as {@code @Nullable} parameters it never dereferences, so a
 * plain POJO stands in for the entity and {@code null} for the rest. That is what makes the
 * riskiest piece of the port testable now instead of waiting for a mob to exist.
 */
class CortexTest {

    /** Test subject: a POJO. The cortex never dereferences it. */
    static final class Dummy {
        final List<String> log = new ArrayList<>();
    }

    enum St implements CortexState {
        IDLE(0), CHASE(1), SWING(2), STAGGER(3);

        private final int id;

        St(int id) {
            this.id = id;
        }

        @Override
        public int id() {
            return this.id;
        }
    }

    /** Routine that records its lifecycle and asks to move on once stateAge reaches the threshold. */
    static Routine<Dummy, St> recording(String name, int switchOnAge, St target) {
        return new Routine<>() {
            @Override
            public St run(Dummy e, Blackboard bb) {
                e.log.add(name + ":run");
                return bb.stateAge() >= switchOnAge ? target : null;
            }

            @Override
            public void enter(Dummy e, Blackboard bb) {
                e.log.add(name + ":enter");
            }

            @Override
            public void exit(Dummy e, Blackboard bb, boolean interrupted) {
                e.log.add(name + ":exit" + (interrupted ? "(int)" : ""));
            }
        };
    }

    static Routine<Dummy, St> inert(String name) {
        return recording(name, Integer.MAX_VALUE, null);
    }

    @Test
    void engageEntersTheInitialRoutine() {
        Dummy e = new Dummy();
        Cortex<Dummy, St> c = Cortex.<Dummy, St>builder(St.IDLE)
                .bind(St.IDLE, inert("idle"))
                .build();
        c.engage(e);

        assertEquals(List.of("idle:enter"), e.log);
        assertEquals(St.IDLE, c.activeState());
    }

    @Test
    void aRoutineReturningAStateDrivesTheTransition() {
        Dummy e = new Dummy();
        Cortex<Dummy, St> c = Cortex.<Dummy, St>builder(St.IDLE)
                .bind(St.IDLE, recording("idle", 1, St.CHASE))
                .bind(St.CHASE, inert("chase"))
                .build();
        c.engage(e);
        c.tick(e);

        assertEquals(St.CHASE, c.activeState());
        assertTrue(e.log.contains("idle:exit"), e.log.toString());
        assertTrue(e.log.contains("chase:enter"), e.log.toString());
    }

    @Test
    void stateAgeResetsOnEveryTransition() {
        Dummy e = new Dummy();
        Cortex<Dummy, St> c = Cortex.<Dummy, St>builder(St.IDLE)
                .bind(St.IDLE, recording("idle", 1, St.CHASE))
                .bind(St.CHASE, inert("chase"))
                .build();
        c.engage(e);
        c.tick(e);

        assertEquals(0, c.stateAge());
    }

    @Test
    void aDeniedTransitionIsRefused() {
        Dummy e = new Dummy();
        Cortex<Dummy, St> c = Cortex.<Dummy, St>builder(St.IDLE)
                .bind(St.IDLE, recording("idle", 1, St.SWING))
                .bind(St.SWING, inert("swing"))
                .deny(St.IDLE, St.SWING)
                .build();
        c.engage(e);
        c.tick(e);

        assertEquals(St.IDLE, c.activeState(), "the denied transition was applied anyway");
    }

    @Test
    void aReflexPreemptsTheActiveRoutine() {
        Dummy e = new Dummy();
        Cortex<Dummy, St> c = Cortex.<Dummy, St>builder(St.IDLE)
                .bind(St.IDLE, inert("idle"))
                .bind(St.STAGGER, inert("stagger"))
                .reflex((entity, bb, active) -> active == St.IDLE ? St.STAGGER : null)
                .build();
        c.engage(e);
        c.tick(e);

        assertEquals(St.STAGGER, c.activeState());
    }

    @Test
    void theFirstReflexToFireWinsAndTheRestAreSkipped() {
        Dummy e = new Dummy();
        Cortex<Dummy, St> c = Cortex.<Dummy, St>builder(St.IDLE)
                .bind(St.IDLE, inert("idle"))
                .bind(St.CHASE, inert("chase"))
                .bind(St.STAGGER, inert("stagger"))
                .reflex((entity, bb, active) -> active == St.IDLE ? St.CHASE : null)
                .reflex((entity, bb, active) -> active == St.IDLE ? St.STAGGER : null)
                .build();
        c.engage(e);
        c.tick(e);

        assertEquals(St.CHASE, c.activeState(), "the second reflex won instead of the first");
    }

    @Test
    void superArmorRejectsAQueuedInterrupt() {
        Dummy e = new Dummy();
        Routine<Dummy, St> armored = new Routine<>() {
            @Override
            public St run(Dummy en, Blackboard bb) {
                return null;
            }

            @Override
            public boolean allowsInterrupt(Dummy en, Blackboard bb, St incoming) {
                return false;
            }
        };
        Cortex<Dummy, St> c = Cortex.<Dummy, St>builder(St.SWING)
                .bind(St.SWING, armored)
                .bind(St.STAGGER, inert("stagger"))
                .build();
        c.engage(e);
        c.queueSwitch(St.STAGGER);
        c.tick(e);

        assertEquals(St.SWING, c.activeState(), "super armor did not hold the state");
    }

    @Test
    void anInterruptedExitIsFlaggedAsSuch() {
        Dummy e = new Dummy();
        Cortex<Dummy, St> c = Cortex.<Dummy, St>builder(St.IDLE)
                .bind(St.IDLE, inert("idle"))
                .bind(St.STAGGER, inert("stagger"))
                .build();
        c.engage(e);
        c.queueSwitch(St.STAGGER);
        c.tick(e);

        assertTrue(e.log.contains("idle:exit(int)"),
                "the interrupted exit was not flagged: " + e.log);
    }

    @Test
    void signalDamageRecordsTheAmountAndDefersTheTransitionToTheTick() {
        Dummy e = new Dummy();
        Routine<Dummy, St> hurt = new Routine<>() {
            @Override
            public St run(Dummy en, Blackboard bb) {
                return null;
            }

            @Override
            public St onDamaged(Dummy en, Blackboard bb, float amount) {
                return amount > 5.0F ? St.STAGGER : null;
            }
        };
        Cortex<Dummy, St> c = Cortex.<Dummy, St>builder(St.IDLE)
                .bind(St.IDLE, hurt)
                .bind(St.STAGGER, inert("stagger"))
                .build();
        c.engage(e);
        c.signalDamage(e, null, 9.0F);

        assertEquals(9.0F, c.lastDamage());
        assertEquals(St.IDLE, c.activeState(), "the transition was applied outside the tick drain");

        c.tick(e);
        assertEquals(St.STAGGER, c.activeState());
    }

    @Test
    void stateOfResolvesTheEnumConstantFromItsNetworkId() {
        Cortex<Dummy, St> c = Cortex.<Dummy, St>builder(St.IDLE)
                .bind(St.IDLE, inert("idle"))
                .build();

        assertEquals(St.SWING, c.stateOf(2));
    }

    @Test
    void aSenseIsAttachedUpdatedBeforeTheRoutineAndDetached() {
        Dummy e = new Dummy();
        Sense<Dummy> spy = new Sense<>() {
            @Override
            public void attach(Dummy en) {
                en.log.add("sense:attach");
            }

            @Override
            public void update(Dummy en) {
                en.log.add("sense:update");
            }

            @Override
            public void detach(Dummy en) {
                en.log.add("sense:detach");
            }
        };

        Cortex<Dummy, St> c = Cortex.<Dummy, St>builder(St.IDLE)
                .bind(St.IDLE, inert("idle"))
                .sense(spy)
                .build();

        c.engage(e);
        c.tick(e);
        c.disengage(e);

        assertEquals(List.of("sense:attach", "idle:enter", "sense:update", "idle:run",
                "idle:exit", "sense:detach"), e.log);
    }
}
