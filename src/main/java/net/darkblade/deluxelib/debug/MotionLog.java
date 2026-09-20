package net.darkblade.deluxelib.debug;

import com.mojang.logging.LogUtils;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;

import java.util.Locale;

/**
 * Sumidero genérico de {@link MotionProbe}: vuelca una fila CSV por tick al log del servidor.
 *
 * <p>Funciona sobre cualquier {@link Mob}, use los controles de DeluxeLib o no. El formateador
 * tolera media muestra — un mob que solo tenga {@code SmoothBodyRotationControl} produce filas
 * válidas con las columnas de dirección a {@code -} —, así que no hace falta comprobar de antemano
 * qué controles lleva la entidad, cosa que además no se puede hacer limpiamente porque
 * {@code bodyRotationControl} no tiene getter público en vanilla.</p>
 */
public final class MotionLog implements MotionProbe.Sink {
    private static final Logger LOG = LogUtils.getLogger();

    /** El orden de esta cadena define los índices de columna. Ver el javadoc de la clase. */
    private static final String HEADER = "DLPROBEHEAD;tick;id;phase;src;snap;navDone"
            + ";speedMod;speedSet;curv;accel"
            + ";wantX;wantZ;steerX;steerZ;steerDist"
            + ";yRot0;yRot1;dYaw;targetYaw;yawErr;minTurn;maxTurn"
            + ";branch;body0;body1;dBody;bodyTarget;bodyDiff;bodyLag;bodyMax;head"
            + ";posX;posZ;disp;travelYaw;preVel;postVel"
            + ";bodyVsTravel;yRotVsTravel;bodyVsYRot;headVsBody"
            + ";onGround;horizColl";

    private static MotionLog installed;

    private final int watchedId;

    private int ticksLeft;

    private MotionProbe.Steer steer;

    /** Primer tick de la racha inerte que se está colapsando, o -1 si la última fila se emitió. */
    private int idleFrom = -1;

    private int idleCount;

    private int rows;

    private MotionLog(int watchedId, int ticks) {
        this.watchedId = watchedId;
        this.ticksLeft = ticks;
    }

    /** Instala el sumidero sobre {@code mob} durante {@code ticks} y devuelve el id vigilado. */
    public static int start(@NotNull Mob mob, int ticks) {
        if (installed != null) {
            // Sin esto, una corrida ya instalada se abandona en silencio: no se llama a su
            // flushIdle() ni se imprime su DLPROBEEND, así que su resumen inerte final y su
            // marcador de cierre se pierden.
            shutdown();
        }
        installed = new MotionLog(mob.getId(), ticks);
        MotionProbe.sink(installed);
        LOG.info(HEADER);
        return mob.getId();
    }

    /** Desinstala el sumidero. Devuelve false si no había ninguno. */
    public static boolean stop() {
        if (installed == null) {
            return false;
        }
        shutdown();
        return true;
    }

    /**
     * Descuenta un tick del presupuesto de la corrida, sin importar si esta entidad produjo o no
     * una muestra de {@code body} este tick. Ver {@link MotionLogEvents} para por qué el
     * presupuesto tiene que venir de aquí y no de {@link #body}.
     */
    static void tickBudget() {
        if (installed != null && installed.ticksLeft-- <= 0) {
            shutdown();
        }
    }

    /** Termina la corrida si vigilaba a {@code entityId}. Devuelve false si no había ninguna. */
    static boolean stopIfWatching(int entityId) {
        if (installed == null || installed.watchedId != entityId) {
            return false;
        }
        shutdown();
        return true;
    }

    private static void shutdown() {
        MotionLog probe = installed;
        installed = null;
        MotionProbe.sink(null);
        if (probe != null) {
            probe.flushIdle();
            if (probe.rows == 0) {
                LOG.info("DLPROBEEND;sin filas: la entidad no usa los controles de DeluxeLib");
                return;
            }
        }
        LOG.info("DLPROBEEND");
    }

    @Override
    public void steer(@NotNull Mob mob, @NotNull MotionProbe.Steer sample) {
        if (watches(mob)) {
            this.steer = sample;
        }
    }

    @Override
    public void body(@NotNull Mob mob, @NotNull MotionProbe.Body sample) {
        if (!watches(mob)) {
            return;
        }
        emit(mob, this.steer, sample);
        this.steer = null;
    }

    private boolean watches(Mob mob) {
        return mob.getId() == this.watchedId && !mob.level().isClientSide();
    }

    /**
     * Cierra una racha de ticks inertes con una sola fila.
     *
     * <p>Un mob parado emite una fila idéntica cada tick — cientos por corrida — y no llevan nada
     * que la cuenta no diga.</p>
     */
    private void flushIdle() {
        if (this.idleCount > 0) {
            LOG.info(String.format(Locale.ROOT, "DLPROBEIDLE;%d;%d;%d",
                    this.idleFrom, this.idleFrom + this.idleCount - 1, this.idleCount));
            this.idleFrom = -1;
            this.idleCount = 0;
        }
    }

    private void emit(Mob mob, MotionProbe.Steer steerSample, MotionProbe.Body body) {
        double dx = mob.getX() - mob.xo;
        double dz = mob.getZ() - mob.zo;
        double disp = Math.sqrt(dx * dx + dz * dz);

        // Inerte: ni se mueve, ni gira el rumbo, ni el cuerpo, ni la cabeza. La cabeza TIENE que
        // contar: un mob sujetando el cuerpo mientras la cabeza barre — la ventana de asentamiento
        // — es lo contrario de inerte, y colapsarla escondería justo lo que hay que ver.
        if (disp < 1.0E-5D
                && Math.abs(Mth.wrapDegrees(body.yBodyRotAfter() - body.yBodyRotBefore())) < 0.005F
                && Math.abs(Mth.wrapDegrees(body.yHeadRot() - body.yHeadRotO())) < 0.005F
                && (steerSample == null
                    || Math.abs(Mth.wrapDegrees(steerSample.yRotAfter() - steerSample.yRotBefore())) < 0.005F)) {
            if (this.idleCount == 0) {
                this.idleFrom = mob.tickCount;
            }
            this.idleCount++;
            return;
        }
        this.flushIdle();
        this.rows++;

        float travelYaw = disp > 1.0E-5D
                ? (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F
                : Float.NaN;

        Vec3 velocity = mob.getDeltaMovement();
        float speedSet = steerSample == null ? Float.NaN : steerSample.speedSet();

        LOG.info(String.format(Locale.ROOT,
                "DLPROBE;%d;%d;%s;%s;%d;%d"
                        + ";%.3f;%.4f;%.3f;%.5f"
                        + ";%.2f;%.2f;%.2f;%.2f;%.2f"
                        + ";%.2f;%.2f;%.2f;%.2f;%.2f;%.2f;%.2f"
                        + ";%s;%.2f;%.2f;%.2f;%.2f;%.2f;%.2f;%.2f;%.2f"
                        + ";%.3f;%.3f;%.5f;%.2f;%.5f;%.5f"
                        + ";%.2f;%.2f;%.2f;%.2f"
                        + ";%d;%d",
                mob.tickCount, mob.getId(),
                steerSample == null ? "-" : steerSample.phase(),
                steerSample == null ? "-" : steerSample.steerSource(),
                steerSample != null && steerSample.snapped() ? 1 : 0,
                steerSample != null && steerSample.navDone() ? 1 : 0,
                steerSample == null ? Double.NaN : steerSample.speedModifier(),
                speedSet,
                steerSample == null ? Float.NaN : steerSample.curvature(),
                speedSet * speedSet,
                steerSample == null ? Double.NaN : steerSample.wantedX(),
                steerSample == null ? Double.NaN : steerSample.wantedZ(),
                steerSample == null ? Double.NaN : steerSample.steerX(),
                steerSample == null ? Double.NaN : steerSample.steerZ(),
                steerSample == null ? Double.NaN : steerSample.steerDist(),
                steerSample == null ? Float.NaN : steerSample.yRotBefore(),
                steerSample == null ? Float.NaN : steerSample.yRotAfter(),
                steerSample == null ? Float.NaN
                        : Mth.wrapDegrees(steerSample.yRotAfter() - steerSample.yRotBefore()),
                steerSample == null ? Float.NaN : steerSample.targetYaw(),
                steerSample == null ? Float.NaN : steerSample.error(),
                steerSample == null ? Float.NaN : steerSample.minTurn(),
                steerSample == null ? Float.NaN : steerSample.maxTurn(),
                body.branch(),
                body.yBodyRotBefore(), body.yBodyRotAfter(),
                Mth.wrapDegrees(body.yBodyRotAfter() - body.yBodyRotBefore()),
                body.target(), body.diff(), body.factor(), body.maxStep(), body.yHeadRot(),
                mob.getX(), mob.getZ(), disp, travelYaw,
                steerSample == null ? Double.NaN : Math.hypot(steerSample.velX(), steerSample.velZ()),
                velocity.horizontalDistance(),
                Mth.wrapDegrees(body.yBodyRotAfter() - travelYaw),
                Mth.wrapDegrees(body.yRot() - travelYaw),
                Mth.wrapDegrees(body.yBodyRotAfter() - body.yRot()),
                Mth.wrapDegrees(body.yHeadRot() - body.yBodyRotAfter()),
                mob.onGround() ? 1 : 0,
                mob.horizontalCollision ? 1 : 0));
    }
}
