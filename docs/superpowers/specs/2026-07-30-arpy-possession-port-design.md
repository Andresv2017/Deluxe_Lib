# Port de la posesión (Athena's Sight) a ArpyEntity — Forge 1.20.1

**Fecha:** 2026-07-30
**Origen:** `Deluxelib-Neoforge-26.1`, mecánica "Ocular de Atenea" sobre `OwlEntity`
**Destino:** `Deluxe_Lib` (MC 1.20.1 / Forge 47.4.10 / Parchment 2023.09.03)

## Objetivo

Poder hacer click derecho sobre una `ArpyEntity` para pilotarla en primera persona
(cámara sobre la arpía, cuerpo congelado en el suelo) y ejecutar su ataque en picada
con el click izquierdo. Nada más.

## Alcance

### Dentro

- Activación por right-click sobre la entidad (`mobInteract`).
- Sesión **sin límite de tiempo**: dura lo que el jugador quiera y termina con la tecla `H`.
- Cámara bloqueada en tercera persona durante toda la sesión, para que la arpía se vea
  siempre.
- Cuerpo del jugador invulnerable mientras pilota.
- Control estilo elytra: `W` empuja a lo largo del vector 3D de la mirada; todo el
  giro es con el ratón. `S`/`A`/`D`/espacio/shift se envían pero se ignoran.
- Ataque en picada con click izquierdo: auto-picada de 16 ticks + recuperación de 14.
- Correa de 56 bloques horizontales / 40 de techo respecto al punto de activación.
- Ocultar barra de XP y barra de salto del HUD mientras se pilota.
- Al soltar, la arpía vuelve a su IA de monstruo hostil normal.

### Fuera (se queda en 26.1)

Estatua y bloque, bonding/owner por UUID, upgrade con catalejo, perch en el brazo,
screech sónico, marcado con glow, visión nocturna, sistema de de-aggro (`grudgeMobs`
/ `forceStopTargeting`), cooldown de re-posesión, gate de "sin hostiles a 10 bloques",
y el feedback de acción por `PossessionGate`.

## Estado del arte en el proyecto destino

Tres cosas ya existentes reducen mucho el trabajo:

1. **El ataque ya está construido.** `ArpyEntity` tiene `DATA_IS_DIVING`, la animación
   `dive_attack` (`Loop.REPEATING`, 1.0417 s) y su `HitWindow`:

   ```java
   HitWindow.of(0, 20)
           .shape(AttackShape.sphere(1.9F))
           .anchor(0.0F, 0.0F, 0.0F)
           .damage(4.0F)
           .knockback(0.6F)
           .applyTo(diveAttack);
   ```

   El port **no escribe combate**: solo levanta `setDiving(true)` y deja que el
   `HitWindow` haga el golpe. Es la misma decisión que en 26.1.

2. **La capa de red es idéntica.** `NetworkCreator` / `AbstractNetworkPacket` /
   `@PacketSide` / `ExtendedFriendlyByteBuf` / `ServerPacketContext`. Los packets se
   portan casi literalmente.

3. **`AbstractFlyingEntity` ya expone lo necesario:** `startAirborne()`
   (= `switchToFlyNav()` + `setFlying(true)` + `setNoGravity(true)` + reinicio de
   temporizadores), `setFlying`/`setTakingOff`/`setLanding` (`protected`, accesibles
   desde la subclase), `isFlying()`, `getNavigation()`.

## Arquitectura

Seis archivos nuevos y tres modificados. La frontera de responsabilidades es la misma
que en 26.1 y ha demostrado aguantar: **el estado autoritativo vive en la entidad**,
el cliente solo mira un entero sincronizado y decide qué hacer con su cámara.

```
                     ┌─────────────────────────────────────┐
                     │ ArpyEntity (servidor)               │
   right-click ─────▶│  CONTROLLER_ID (EDA, -1 = libre)    │──── sincroniza ──┐
                     │  PossessionGoal (prio 0, MOVE+LOOK) │                  │
                     │  performControlledAttack()          │                  │
                     └───────────────┬─────────────────────┘                  │
                                     │                                         ▼
                     ┌───────────────▼──────────┐        ┌────────────────────────────┐
                     │ PossessionManager        │        │ ArpyPossessionClient       │
                     │  Map<UUID, ArpyEntity>   │        │  setCameraEntity(arpy)     │
                     └───────────────┬──────────┘        │  congela Input del cuerpo  │
                                     │                   │  tecla H / click izquierdo │
                     ┌───────────────▼──────────┐        └────────────┬───────────────┘
                     │ PossessionEvents         │                     │
                     │  LivingDamageEvent → 0   │◀──── packets ───────┘
                     └──────────────────────────┘
```

### Archivos nuevos

#### `entity/possession/PossessionManager.java`

Port 1:1 con `OwlEntity` → `ArpyEntity`. `HashMap<UUID, ArpyEntity>` estático,
`begin` / `end` / `isPossessing` / `getArpy`. Solo se toca desde el hilo del servidor,
así que un `HashMap` normal basta.

Es un lookup inverso: la verdad vive en el `CONTROLLER_ID` de la entidad. Este mapa
existe para que `PossessionEvents` pueda responder "¿este jugador está poseyendo?"
sin escanear el mundo.

#### `entity/possession/PossessionEvents.java`

```java
@Mod.EventBusSubscriber(modid = DeluxeLib.ID)
public final class PossessionEvents {
    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent event) {
        if (event.getEntity() instanceof Player player && PossessionManager.isPossessing(player)) {
            event.setAmount(0.0F);
        }
    }
}
```

`LivingDamageEvent` (post-armadura) y no `LivingHurtEvent` (pre-armadura), igual que
en 26.1: dejamos que armadura/encantamientos y la contabilidad de knockback corran su
curso, la entidad simplemente no pierde vida. `PoiseEvents` ya usa `LivingHurtEvent`
para el poise, así que los dos eventos conviven sin pisarse.

#### `network/packet/ArpyInputServerPacket.java`

Seis teclas empaquetadas en un `byte` + `yaw` y `pitch` como `float`, más el id de la
arpía. Diferencia con 26.1: allí el payload se reconstruía en un record
`net.minecraft.world.entity.player.Input`, que **no existe en 1.20.1** (el `Input` de
1.20.1 es `net.minecraft.client.player.Input`, marcado `@OnlyIn(Dist.CLIENT)` — no se
puede tocar desde código de servidor). Aquí el servidor guarda un `boolean forward`
suelto, que es lo único que el modelo elytra lee de todas formas.

Se envía cada tick del cliente mientras haya sesión activa. El servidor lo acepta solo
si `arpy.getControllerId() == context.player.getId()`.

`yaw`/`pitch` viajan **dentro de este packet** y no se leen de `ServerPlayer.getYRot()`.
Es la lección más cara de 26.1: la rotación del jugador servidor no se sincroniza de
forma fiable mientras la cámara del cliente es otra entidad, así que leerla hace que
el vuelo no siga al ratón.

#### `network/packet/ArpyCancelPossessionServerPacket.java`

Solo el id de la arpía. Verifica el mismo `getControllerId()` y llama a
`stopPossession()`.

#### `network/packet/ArpyAttackServerPacket.java`

Solo el id. Verifica controlador y llama a `performControlledAttack()`.

Los tres packets necesitan **constructor sin argumentos**: `NetworkCreator.decodeFast`
los instancia por reflexión vía `ReflectUtils.instantiate` antes de llamar a `decode`.

#### `client/ArpyPossessionClient.java`

`@Mod.EventBusSubscriber(modid = DeluxeLib.ID, value = Dist.CLIENT)` para el bus de
Forge, más una clase anidada `ModEvents` con `bus = Mod.EventBusSubscriber.Bus.MOD`
para el keybind (`RegisterKeyMappingsEvent` implementa `IModBusEvent`, así que **tiene**
que ir en el bus MOD).

Estado local: `@Nullable ArpyEntity possessedArpy` (hace de bandera de "enganchado") y
`@Nullable CameraType previousCameraType`.

Manejadores:

| Evento | Qué hace |
|---|---|
| `TickEvent.ClientTickEvent` (`phase == END`) | Busca en `mc.level.entitiesForRendering()` una `ArpyEntity` con `getControllerId() == player.getId()`. Si la hay: engancha la cámara la primera vez, **fuerza tercera persona cada tick** (ver abajo), drena `TOGGLE_KEY.consumeClick()` enviando `ArpyCancelPossessionServerPacket`, y envía `ArpyInputServerPacket`. Si no la hay: desengancha y restaura la cámara; la tecla `H` no hace nada (la activación es el right-click, no el keybind). |
| `TickEvent.RenderTickEvent` (`phase == START`) | Escribe la rotación del jugador sobre la arpía (`yRot`/`yRotO`/`xRot`/`xRotO`/`yBodyRot(O)`/`yHeadRot(O)`). **Es lo que mantiene la arpía centrada** — ver abajo. |
| `ViewportEvent.ComputeCameraAngles` | `event.setYaw(player.getViewYRot(pt))` / `setPitch(player.getViewXRot(pt))`. Con la predicción de rotación ya puesta esto escribe el mismo valor que la cámara calculó: queda como seguro de precisión, no como el arreglo. |
| `MovementInputUpdateEvent` | Pone a cero los ocho campos públicos de `Input`. Congela el cuerpo. |
| `InputEvent.InteractionKeyMappingTriggered` | Si `isAttack()`: `setCanceled(true)` **+ `setSwingHand(false)`** + `ArpyAttackServerPacket`. Cancelar también suprime el romper-bloques del cuerpo congelado (`Minecraft.continueAttack` pasa por el mismo hook). |
| `RenderGuiOverlayEvent.Pre` | Cancela `VanillaGuiOverlay.EXPERIENCE_BAR.type()` y `JUMP_BAR.type()`. |

Keybind: `new KeyMapping("key.deluxelib.athena_sight", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, KeyMapping.CATEGORY_GAMEPLAY)`.
Solo cancela; no activa. Como no hay temporizador, es la única salida voluntaria.

**Bloqueo de primera persona.** En primera persona la cámara queda dentro del propio
modelo de la arpía, así que no ves lo que estás pilotando. En vez de interceptar el
keybind F5 de vanilla (habría que verificar su campo exacto), el bloqueo trabaja sobre
el valor: cada tick, si `getCameraType() == FIRST_PERSON`, se fuerza a
`THIRD_PERSON_BACK`. Como F5 cicla FIRST → BACK → FRONT → FIRST, saltar siempre a `BACK`
(y no "a la anterior") hace que un segundo F5 desde `FRONT` rebote a `BACK` en lugar de
llegar a primera persona. Las dos terceras personas siguen libres; solo la primera queda
vetada. `disengage()` restaura la perspectiva que el jugador tuviera antes, primera
persona incluida.

La cámara es **puramente local**. Nunca se usa `ServerPlayer.setCamera()`, que engancha
el cuerpo a la entidad cada tick y lo arrastraría al peligro.

#### Por qué la arpía se salía del encuadre (y por qué el arreglo va en la entidad)

`Camera.setup()` monta el plano en este orden: toma `getViewYRot`/`getViewXRot` **de la
entidad de cámara**, pone la cámara en sus ojos, y la desplaza **hacia atrás a lo largo de
esa rotación**. Forge dispara `ComputeCameraAngles` *después*, y ese evento solo expone
`setYaw`/`setPitch`/`setRoll` — puede cambiar el ángulo, nunca la posición.

Por eso sobrescribir solo el ángulo no basta: la cámara quedaba **detrás de la rotación de
la arpía** (que llega del servidor un tick tarde y cuantizada a byte) mientras **miraba**
según la del jugador. Con el ratón quieto coinciden; al girar divergen, y la arpía se sale
del cuadro tanto más cuanto más rápido gires.

El arreglo es escribir la rotación del jugador **sobre la entidad**, cada frame, antes del
montaje de cámara: posición y ángulo pasan a derivarse del mismo valor, así que la arpía
queda centrada por construcción. Dos detalles que lo hacen funcionar:

- Se escriben **también los campos `O`** (`yRotO`, `xRotO`, …). `getViewYRot(pt)` interpola
  `lerp(pt, yRotO, yRot)`; si solo se escribe el actual, la interpolación arrastra hacia el
  valor viejo del servidor y aparece el temblor que hizo descartar esta técnica en 26.1.
- El evento es `RenderTickEvent` en fase `START`, no `ClientTickEvent`. En
  `Minecraft.runTick` ese punto cae **después** de `mouseHandler.turnPlayer()` (el ratón de
  este frame ya está aplicado) y **antes** de `gameRenderer.render()`. Escribir por tick
  arrastraría hasta un tick entero por detrás del ratón. Además `renderTickTime` es el mismo
  partial tick que usa el renderer, así que entidad y cámara concuerdan al frame.

### Archivos modificados

#### `test/ArpyEntity.java`

Datos sincronizados y campos:

```java
private static final EntityDataAccessor<Integer> CONTROLLER_ID =
        SynchedEntityData.defineId(ArpyEntity.class, EntityDataSerializers.INT);
// en defineSynchedData(): this.entityData.define(CONTROLLER_ID, -1);

private @Nullable ServerPlayer controller;
private @Nullable Vec3 possessionAnchor;
private boolean controlForward;
private float controlYaw, controlPitch;
private int controlAttackCooldown;
private int controlReturnTicks;
```

Ninguno se persiste: una posesión no sobrevive a un reinicio a propósito.

`mobInteract(Player, InteractionHand)`: si el lado es servidor, la arpía está viva y
`!isPossessed()`, arranca la sesión y devuelve `InteractionResult.SUCCESS`; si no,
`InteractionResult.PASS`.

`startPossession(ServerPlayer)`: fija `controller`, `CONTROLLER_ID`, ancla en
`player.position()`, siembra `controlYaw`/`controlPitch` con la rotación actual del
jugador, limpia los contadores de ataque y registra en `PossessionManager`.

`stopPossession()`: limpia todo, `setDiving(false)`, quita del `PossessionManager`,
`setTarget(null)`, y — si la arpía sigue viva — la deja en vuelo estable
(`setDeltaMovement(Vec3.ZERO)` + `startAirborne()`) para que sus goals normales la
recojan al tick siguiente.

`performControlledAttack()`: si ya hay picada o recuperación en curso, no hace nada;
si no, `controlAttackCooldown = 16` y `setDiving(true)`.

`PossessionGoal` (interna, `Flag.MOVE` + `Flag.LOOK`, `requiresUpdateEveryTick()`):

- `canUse()` / `canContinueToUse()` → `isPossessed()`.
- `start()`: `getNavigation().stop()`, `startAirborne()`, `setTakingOff(false)`,
  `setLanding(false)`, `setDiving(false)`, `setAggressive(false)`, `setTarget(null)`,
  y un saltito de `0.3` en Y si está en el suelo.
- `tick()`: valida controlador (si se fue, `stopPossession()`), avanza la máquina de
  estados, aplica `yaw`/`pitch` a la entidad, calcula el vector de mirada y mezcla la
  velocidad. No hay cuenta atrás de sesión.

La máquina de estados de movimiento, con las constantes portadas tal cual de 26.1:

| Rama | Condición | Velocidad deseada | Mezcla |
|---|---|---|---|
| PICADA | `controlAttackCooldown > 0` | `(look.x, look.y − 0.7, look.z).normalize() × 0.95` | 0.5 |
| RETORNO | `controlReturnTicks > 0` | horizontal de `look` × 0.25, Y = 0.55 | 0.35 |
| CRUCERO | resto | `look × (W ? 1 : 0) × 0.5` | 0.2 |

`next = current + (desired − current) × accel`, y luego `clampToLeash(next)`.

Al agotarse `controlAttackCooldown` se hace `setDiving(false)`, se arma
`controlReturnTicks = 14` y se dispara `animator.play(animator.getByName("dive_attack_return"))`
— exactamente el mismo encadenado que ya usa `DiveAttackGoal.tickDive()`.

El vector de mirada se calcula **a partir de `controlYaw`/`controlPitch` crudos**, no
de `getViewVector()`. En 26.1 esto fue un bug real: el `LookControl` de vanilla corre
cada tick desde `Mob.aiStep()`, justo después del selector de goals, y devuelve `xRot`
hacia 0 si nadie ha llamado a `lookAt(...)`. Leer `getXRot()` da un pitch siempre plano.

`clampToLeash(Vec3)`: port 1:1. Radio horizontal 56, techo 40 sobre el ancla. Recorta
solo la componente radial saliente, así que dentro de la correa no se nota.

`die(DamageSource)` y `remove(RemovalReason)`: sueltan al controlador antes de llamar a
`super`. Sin esto, matar la arpía a mitad de sesión deja al jugador marcado como
poseyendo y su cuerpo invulnerable para siempre.

Registro de goals — **el orden importa**:

```java
this.goalSelector.addGoal(0, new PossessionGoal());   // primero: gana el flag MOVE
this.goalSelector.addGoal(0, new FloatGoal(this));
// ... resto igual
```

Con la misma prioridad, el selector de vanilla resuelve a favor del primero registrado.
`FloatGoal` usa `JUMP` + `MOVE` y solo se activa en agua, pero el orden lo deja
inequívoco.

Gates añadidos:

- `ArpyTakeoffGoal.canUse()` → `&& !isPossessed()`. **Necesario**: el `TakeoffGoal` base
  no declara flags a propósito (`// No MOVE flag — does not block ground walking goals`),
  así que correría en paralelo a `PossessionGoal` y llamaría `beginTakeoff()` por debajo.
- `DiveAttackGoal.canUse()` → `&& !isPossessed()`. Redundante (prioridad 2 con MOVE+LOOK
  ya queda bloqueada por la 0), pero explícito.

Los goals del `targetSelector` (`FlyingNearestAttackableTargetGoal` sobre `Cow`,
`HurtByTargetGoal`) usan el flag `TARGET`, que no choca con `MOVE`/`LOOK`, así que
siguen corriendo. `PossessionGoal.tick()` hace `setTarget(null)` cuando encuentra uno.
Al terminar la sesión no se limpia nada más: la arpía vuelve a ser hostil, que es el
comportamiento pedido.

#### `DeluxeLib.java`

Tres líneas en `commonSetup`:

```java
NETWORK.regPacket(ArpyInputServerPacket.class);
NETWORK.regPacket(ArpyCancelPossessionServerPacket.class);
NETWORK.regPacket(ArpyAttackServerPacket.class);
```

#### Lang

`key.deluxelib.athena_sight` → "Ocular de Atenea" / "Athena's Sight", en el generador
de lang de `TestDatagen`.

## Flujo

```
right-click arpía
  └─ mobInteract → startPossession(serverPlayer)
       ├─ CONTROLLER_ID = playerId          (se sincroniza a todos los clientes)
       └─ PossessionManager.begin           (cuerpo invulnerable)

cliente ve CONTROLLER_ID == su id
  ├─ mc.setCameraEntity(arpy) + THIRD_PERSON_BACK
  ├─ primera persona vetada cada tick (F5 rebota a THIRD_PERSON_BACK)
  ├─ Input del cuerpo a cero cada frame
  ├─ cámara rotada desde el jugador local por frame
  └─ ArpyInputServerPacket cada tick (W + yaw + pitch)

PossessionGoal.tick (prio 0, MOVE+LOOK)
  ├─ yaw/pitch del packet → entidad
  ├─ PICADA → RETORNO → CRUCERO
  └─ clampToLeash

click izquierdo → ArpyAttackServerPacket → setDiving(true) 16 ticks
  └─ el HitWindow de dive_attack aplica daño/knockback

tecla H, controlador ido, o muerte de la arpía
  └─ stopPossession → CONTROLLER_ID = -1 → el cliente restaura cámara y perspectiva
```

## Manejo de errores

Toda ruta que pueda dejar al jugador marcado como poseyendo está cubierta:

| Situación | Dónde se resuelve |
|---|---|
| El jugador se desconecta o muere | `PossessionGoal.tick()` valida el controlador cada tick |
| La arpía muere | `die(DamageSource)` |
| La arpía se descarga o se descarta | `remove(RemovalReason)` |
| Se pierde el packet de cancelación | Volver a pulsar `H`. Al no haber temporizador, no hay red de seguridad automática — es el precio consciente de que la sesión dure lo que el jugador quiera |
| Llega un packet de otro jugador | Los tres packets comprueban `getControllerId() == sender.getId()` |
| El cliente pierde el nivel o el jugador | `ClientTickEvent` desengancha y restaura cámara |

## Verificación

No hay tests automáticos en este proyecto; la comprobación es en juego (el usuario
compila y prueba). Secuencia:

1. `/summon deluxelib:arpy` cerca del jugador. La arpía vuela entre 6 y 12 bloques de
   altura por su `getMinFlightAltitude()`, así que conviene alcanzarla en creativo o
   invocarla y hacer click derecho antes de que despegue.
2. Right-click → la cámara salta a la arpía, el cuerpo se queda quieto, tercera persona.
3. `W` + ratón → vuelo tipo elytra. Sin `W` la arpía frena y planea.
4. Click izquierdo sobre un mob → picada visible, golpe, y recuperación subiendo.
5. Alejarse más de 56 bloques del punto de activación → la arpía deja de avanzar hacia
   fuera pero sigue maniobrable.
6. **Girar el ratón rápido en todas las direcciones** → la arpía se queda centrada en el
   encuadre, sin salirse ni temblar. Es la comprobación del arreglo de cámara.
7. F5 durante la sesión → alterna entre las dos terceras personas, nunca entra en primera.
8. `H` → la cámara vuelve, la perspectiva anterior se restaura (incluida primera persona
   si era la que había antes), y la arpía retoma su vuelo hostil. La sesión no caduca
   sola: sin pulsar `H` se pilota indefinidamente.
9. Recibir daño mientras se pilota → el cuerpo no pierde corazones.
10. Matar la arpía mientras se pilota → cámara restaurada y el cuerpo vuelve a ser
    vulnerable.

## APIs verificadas contra fuente

Todas las de Forge/Minecraft que toca este port se han leído del descompilado de 1.20.1,
no se han asumido:

| API | Confirmado |
|---|---|
| `InputEvent.InteractionKeyMappingTriggered` | `@Cancelable`; `isAttack()` (button 0), `isUseItem()` (1), `isPickBlock()` (2), `getKeyMapping()`, `setSwingHand(boolean)`, `shouldSwingHand()`, `getHand()` |
| `MovementInputUpdateEvent` | `getInput()` → `Input` |
| `net.minecraft.client.player.Input` | Campos públicos `up`, `down`, `left`, `right`, `jumping`, `shiftKeyDown`, `forwardImpulse`, `leftImpulse` (y `getMoveVector()`) |
| `ViewportEvent.ComputeCameraAngles` | `setYaw(float)`, `setPitch(float)`, `setRoll(float)`, `getPartialTick()` → `double`. Solo expone ángulos: **no hay forma de mover la cámara desde aquí**, que es la razón de que el encuadre se arregle en la entidad |
| `TickEvent.RenderTickEvent` | Campo `phase` + `renderTickTime`; disparado desde `Minecraft.runTick` vía `ForgeEventFactory.onRenderTickStart`, tras `mouseHandler.turnPlayer()` y antes de `gameRenderer.render()` |
| `Minecraft` | `setCameraEntity(Entity)`, y campos públicos `player`, `level`, `options`, `screen` |
| `Options` | `getCameraType()`, `setCameraType(CameraType)`, `keyAttack` |
| `RenderGuiOverlayEvent.Pre` | `@Cancelable`, `getOverlay()` → `NamedGuiOverlay` |
| `VanillaGuiOverlay` | `EXPERIENCE_BAR`, `JUMP_BAR`, método `type()` |
| `RegisterKeyMappingsEvent` | `register(KeyMapping)`; implementa `IModBusEvent` → va en el bus MOD |
| `KeyMapping` | ctor `(String, InputConstants.Type, int, String)`; constante `CATEGORY_GAMEPLAY`; `consumeClick()`, `isDown()` |
| `LivingDamageEvent` | Familia confirmada vía el `setAmount()` que ya usa `PoiseEvents` sobre `LivingHurtEvent` |

### Trampa encontrada leyendo `Minecraft.java`

En `startAttack()`, `shouldSwingHand()` se evalúa **fuera** del guard de
`isCanceled()`, y `handSwing` arranca en `true`:

```java
if (!inputEvent.isCanceled()) { ...resolver el ataque... }
if (inputEvent.shouldSwingHand()) { this.player.swing(InteractionHand.MAIN_HAND); }
```

Cancelar el evento evita el ataque pero **no** el manotazo: el cuerpo congelado
agitaría el brazo en cada click. En `continueAttack()` además añadiría partículas de
romper bloque. Por eso el manejador llama a `setSwingHand(false)` junto al
`setCanceled(true)`.
