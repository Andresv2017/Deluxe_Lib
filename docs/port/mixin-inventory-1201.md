# Inventario de mixins para el port a 1.20.1

Tarea 10 del plan de fase 1. Spike sin código: una decisión por mixin, que las Tareas 12 y 13
ejecutan al pie de la letra.

Fecha: 2026-09-19. Fuente: `C:\Andrés\Deluxelib-Neoforge-26.1` (14 mixins) más
`RiderRotationsMixin`, que solo existió en la rama 1.20.1 y se retiró en la Tarea 0b.

## Veredicto sobre el Riesgo 1 del spec

El spec decía: *«nueve mixins de 26.1 apuntan a clases que no existen en 1.20.1. No se traducen: hay
que decidir qué hace cada uno y reimplementarlo. Es la capa donde el plan puede resultar
optimista.»*

**Medido, el riesgo se desinfla: ninguno de los nueve necesita rediseño en la fase 1.** Se reparten
así:

- **Seis** existen únicamente para sostener los subsistemas que D4 difiere a la fase 3 — el glint de
  color propio, los interiores de casco y el afinador de display. Son andamiaje, no funcionalidad.
- **Dos** compensan la arquitectura de render state que D2 rechaza, así que aquí sobran por
  construcción.
- **Uno** es innecesario porque 1.20.1 ofrece la misma capacidad sin mixin.

Lo que sí habrá que rediseñar es el glint en la fase 3, pero ese problema es **más pequeño** en
1.20.1, no más grande: donde 26.1 necesita una cadena de cuatro mixins para llevar el estilo hasta
el punto donde se elige el `RenderType`, 1.20.1 elige el foil en `ItemRenderer.getFoilBuffer*`, que
es un único punto de enganche.

## Tabla de decisiones

| Mixin | Objetivo 1.20.1 | Qué consigue | Decisión |
|---|---|---|---|
| `InventoryFreeSlotMixin` | `Inventory#getFreeSlot()` ✅ | Un compañero posado ocupa su ranura de la barra, así que los objetos recogidos van a otra | **Portar** (Tarea 13) |
| `client/CameraInvoker` | `Camera#move` ✅ (protegido) | Deja que `CameraShaker` sacuda la cámara cada frame | **Portar** (Tarea 13) |
| `client/HumanoidModelMixin` | `HumanoidModel#setupAnim` ✅ | Publica `RiderPoseEvent` tras el posado, en `TAIL` y con prioridad 1100 | **Recuperar de git** (Tarea 13) |
| `client/LivingEntityRendererMixin` | `LivingEntityRenderer#getOverlayCoords` ✅ | Quita el tinte rojo de muerte para que una animación larga no parpadee | **Recuperar de git, solo esa mitad** (Tarea 13) |
| `client/ItemInHandRendererMixin` | `ItemInHandRenderer#renderItem` ✅ | Empujón de pose al bloquear con escudo, vía `ShieldPoseNudges` | **Portar, revisando firmas** (Tarea 13) |
| `client/RiderRotationsMixin` | `LivingEntityRenderer#setupRotations` ✅ | Publica `RiderRotationEvent` para orientar al jinete | **Recrear** (Tarea 12) |
| `client/ClientInputAccessor` | — | Acceso a `moveVector` para congelar el cuerpo poseído | **Descartar: innecesario** |
| `client/LivingEntityRendererAccessor` | — | `layers` + `shouldRenderLayers` para el pase anidado del pasajero | **Descartar: innecesario** |
| `client/LivingEntityRenderStateMixin` | ❌ no existe | Añade un hueco de vehículo al render state | **Descartar: obsoleto por D2** |
| `client/ItemSubmitMixin` | ❌ no existe | Lleva el `GlintStyle` en el record `ItemSubmit` | **Diferir a fase 3 (D4)** |
| `client/SubmitNodeCollectionMixin` | ❌ no existe | Pasa el estilo al `ItemSubmit` recién encolado | **Diferir a fase 3 (D4)** |
| `client/ItemFeatureRendererMixin` | ❌ no existe | Dibuja el brillo con el `RenderType` del estilo | **Diferir a fase 3 (D4)** |
| `client/ItemModelResolverMixin` | ❌ no existe | Marca el render state del ítem que afina el tuner | **Diferir a fase 3 (D4)** |
| `client/ItemStackRenderStateMixin` | ❌ no existe | Sustituye las transformadas para previsualizar el tuner | **Diferir a fase 3 (D4)** |
| `client/LayerRenderStateAccessor` | ❌ no existe | Lee `itemTransform` para sembrar el tuner | **Diferir a fase 3 (D4)** |

## Las decisiones que necesitan justificación

### `RiderRotationsMixin` — se conserva. Cierra la decisión abierta del spec

El spec dejó esto sin decidir: *«se decide al portar `client/render` si el camino de jinete de 26.1
lo subsume»*.

**No lo subsume.** El sustituto de 26.1 son `RiderRenderEntry` + `RiderStateAccess` +
`LivingEntityRendererMixin#extractRenderState`, y los tres descansan sobre el render state: el
mixin de extracción cuelga el vehículo del `LivingEntityRenderState` y `RiderRenderEvents` lo lee de
ahí. **D2 rechaza esa arquitectura entera**, así que en 1.20.1 no hay dónde colgar el dato.

La rotación del jinete necesita por tanto su propio enganche en `setupRotations`, que es justo lo
que hacía la versión 1.20.1. Se recrea desde el historial de git.

### `ClientInputAccessor` — innecesario

26.1 necesita el accessor porque su `ClientInput` guarda el movimiento horizontal en un `moveVector`
inalcanzable desde fuera del paquete.

En 1.20.1 no hace falta nada de eso: `net.minecraft.client.player.Input` tiene `leftImpulse`,
`forwardImpulse` y los flags de tecla **públicos**, y Forge ofrece `MovementInputUpdateEvent`, que
entrega el `Input` directamente. Es exactamente como lo hacía el `ArpyPossessionClient` de esta
rama antes de retirarlo. Un mixin menos.

### `LivingEntityRendererAccessor` — innecesario

Existe para que `RiderPassengerLayer.submitRider` reproduzca el pase de capas de vanilla sobre una
entidad renderizada de forma anidada, que es un mecanismo de 26.1.

La rama 1.20.1 tenía su propio `RiderPassengerLayer` funcionando con **solo tres mixins** y sin este
accessor. Si al portar `client/render` (Tarea 12) resultara hacer falta, se reabre; el punto de
partida es que no.

## Conocimiento operativo que hay que preservar

Dos cosas que el código borrado de la rama 1.20.1 documentaba y que se perderían si se portara desde
26.1 sin mirar atrás:

**`require = 0` en todos los mixins de render.** No es cautela genérica. El comentario original lo
atribuye a una causa concreta y observada: mods que reescriben a fondo el modelo o el render de
entidades — nombra Entity Model Features — vuelven estos puntos de inyección irresolubles mientras
están activos, y se confirmó con `HumanoidModelMixin` y `RiderRotationsMixin` reventando así en
entornos reales. Como todos estos efectos son cosméticos, fallar en silencio devuelve el
comportamiento de vanilla; fallar duro tira el juego.

**El refmap y el remapeo SRG.** `RiderRotationsMixin` lleva una nota de que `remap` debe quedarse en
`true`: el refmap hornea `setupRotations` a su nombre SRG (`m_7523_`), que resuelve en producción y
se traduce de vuelta en el entorno de desarrollo del consumidor vía `mixin.env.remapRefMap=true` más
`mixin.env.refMapRemappingFile`. Poner `remap = false` **compila y funciona en desarrollo pero no
hace nada en producción**, que es el peor modo de fallo posible. `deluxelib.mixins.json` debe
conservar su `"refmap": "deluxelib.refmap.json"`.

## Resultado para las Tareas 12 y 13

- **Seis mixins** en la fase 1: cinco portados o recuperados, uno recreado.
- **Tres** se descartan para siempre.
- **Seis** esperan a la fase 3 junto a los subsistemas a los que sirven.
- `deluxelib.mixins.json` quedó vacío en la Tarea 0b y se repuebla en la Tarea 13 con esos seis,
  manteniendo `JAVA_17` y el refmap.
