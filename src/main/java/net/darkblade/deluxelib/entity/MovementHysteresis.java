package net.darkblade.deluxelib.entity;

import net.minecraft.world.entity.Entity;

/**
 * Bandera de movimiento en suelo, sincronizable y sin parpadeos.
 *
 * <p>Dos problemas resueltos aquí. Uno: {@code deltaMovement} no se sincroniza para mobs, así que
 * una play condition que lo lea directamente evalúa distinto en cliente y servidor y hace
 * parpadear el crossfade idle/walk cada pocos ticks — por eso el resultado se espeja en un
 * {@code EntityDataAccessor<Boolean>} con un temporizador de retención.</p>
 *
 * <p>Dos: {@code deltaMovement} miente. Un mob con {@code NoAI} nunca llega a {@code travel()}, así
 * que nadie consume su Motion, pero {@code pushEntities()} sí se la escribe: un empujón y se queda
 * con Motion no nula para siempre, andando en el sitio. Lo mismo pasa con un mob encajado contra
 * una pared o atrapado en un tumulto. Por eso se mide desplazamiento real entre ticks y no
 * velocidad, igual que hace {@code PegasusEntity#updateTravelSpeed}, que es el único mob que hoy
 * posa bien precisamente por eso.</p>
 *
 * <p>La posición se muestrea aquí y no con {@code xOld} de vanilla para no depender del punto del
 * tick en que vanilla la actualiza.</p>
 *
 * <p><b>Visibilidad:</b> la rama 26.1 estrechó esta clase y sus métodos a package-private. Aquí
 * siguen siendo públicos porque Wild_Bond y DiversityOfCritters la importan directamente;
 * estrecharla rompería a ambos sin ganar nada.</p>
 */
public final class MovementHysteresis {

    private static final int HOLD_TICKS = 6;

    private int holdTicks;
    private double lastX;
    private double lastZ;
    private boolean primed;

    /**
     * Llamar una vez por tick de servidor.
     *
     * @param entity     entidad a muestrear
     * @param epsilonSqr desplazamiento horizontal al cuadrado por encima del cual se considera
     *                   que se está moviendo
     * @return el valor (posiblemente retenido) que hay que escribir en el dato sincronizado
     */
    public boolean tick(Entity entity, double epsilonSqr) {
        final double dx = entity.getX() - this.lastX;
        final double dz = entity.getZ() - this.lastZ;
        this.lastX = entity.getX();
        this.lastZ = entity.getZ();

        // Primer tick tras spawn, carga de chunk o reset: no hay ventana anterior que medir.
        if (!this.primed) {
            this.primed = true;
            this.holdTicks = 0;
            return false;
        }

        return tick(dx * dx + dz * dz > epsilonSqr);
    }

    /** Alimenta el temporizador con una muestra ya calculada. */
    public boolean tick(boolean movingNow) {
        if (movingNow) {
            this.holdTicks = HOLD_TICKS;
            return true;
        }

        if (this.holdTicks > 0) {
            this.holdTicks--;
            return true;
        }

        return false;
    }

    /**
     * Olvida la retención y la posición muestreada. Llamar cuando el movimiento en suelo deja de
     * ser aplicable (por ejemplo al despegar), para que al volver no se cuente el salto de
     * posición acumulado como un desplazamiento enorme.
     */
    public void reset() {
        this.holdTicks = 0;
        this.primed = false;
    }

}
