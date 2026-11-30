# DeluxeLib — versionado y proceso de release

**Obligatorio para cada versión que se publique a partir del 2026-11-29.** Existe porque la 1.0.3
casi rompe a todos los jugadores que la instalaran: los mods publicados (SMOP 1.0.1, Mythos & Mortals
1.0.3) pedían `[1.0.2,1.0.3)` y Forge se negaba a arrancar con la 1.0.3, aunque su código era 100 %
compatible.

## 1. Qué significa cada número

`MAJOR.MINOR.PATCH-<versión de MC>` — p. ej. `1.0.3-1.20.1`.

| Sube | Cuándo | Qué pasa con los mods ya publicados |
|---|---|---|
| **PATCH** (`1.0.3` → `1.0.4`) | Solo se **añade** API o se **arreglan** bugs. | Siguen funcionando sin recompilar: su rango `[1.0.x,1.1)` la acepta. |
| **MINOR** (`1.0.x` → `1.1.0`) | Cualquier ruptura (ver §2). | Dejan de aceptarla a propósito: hay que publicar los mods actualizados **a la vez**. |
| **MAJOR** (`1.x` → `2.0.0`) | Reescritura (p. ej. cortex nuevo). | Igual que MINOR. |

Nunca se reutiliza un número ya publicado, ni siquiera para una build de prueba (usar
`1.0.4-local-1.20.1`, `-tilt5`, etc., y no publicarlas).

## 2. Qué es una ruptura (obliga a subir MINOR)

1. Quitar, renombrar o cambiar la firma de una clase, método, campo o constructor `public`/`protected`
   (también hacerlo `final`, cambiar su tipo de retorno o reducir su visibilidad).
2. Cambiar el formato de un paquete de red (`read`/`write`) o su orden de registro.
3. Renombrar o cambiar el tipo de una clave de config (`deluxelib-server.toml`) o de un JSON de datapack
   (`deluxelib/weapon_poise`, …).
4. Cambiar un comportamiento por defecto de forma que un mod publicado se vea o juegue distinto **sin
   haberlo pedido**. Lo correcto: hacerlo *opt-in* (método `protected` cuyo valor por defecto mantiene el
   comportamiento anterior). Si no se puede, va en una PATCH solo si es claramente un arreglo, y se
   anota en «Cambios visibles» del changelog.
   - Ejemplo real: la inclinación con muelles de la 1.0.3 cambió cómo se inclinan **todas** las
     `AbstractFlyingEntity` (Krifto, cormorán de M&M) sin que el mod lo pidiera. Se aceptó como mejora
     visual, pero es el tipo de cambio que hay que anotar.

Añadir cosas nuevas (clases, métodos, sobrecargas, claves de config con default) **no** es ruptura.

## 3. Checklist de release (en orden, sin saltarse pasos)

1. **Versión**: subir `mod_version` en `gradle.properties` según §1.
2. **Build limpia**: `gradlew clean build` → todos los tests en verde.
3. **Comparar API con la última versión publicada**:
   ```
   python tools/api_diff.py <deluxelib-PUBLICADA.jar> build/libs/deluxelib-<NUEVA>.jar
   ```
   El jar publicado se baja de CurseForge (o está en la caché de Gradle:
   `~/.gradle/caches/modules-2/files-2.1/curse.maven/deluxe-lib-1594910/<fileId>/`).
   - Exit `0` (OK) → puede ser PATCH.
   - Exit `1` (BREAKING) → o se arregla (volver a poner lo quitado, marcarlo `@Deprecated` y dejarlo
     funcionando), o se sube MINOR. La herramienta marca también *overrides* eliminados de métodos de
     Minecraft (`m_xxxxx_`): esos solos no rompen nada si la clase padre sigue teniendo el método;
     revisarlos a mano.
4. **Revisar a mano lo que `api_diff` no ve** (§2 puntos 2–4): paquetes, config, JSON, comportamiento.
5. **Revisar el jar**: `version` en `META-INF/mods.toml`, `deluxelib.refmap.json` presente y con
   nombres SRG (`m_xxxxx_`), bytecode reobfuscado, sin clases de test.
6. **Probar contra los mods publicados**, cada uno con la nueva lib (ver §5):
   - GameTests de cada mod con `-PdeluxelibLocal` apuntando a la build nueva.
   - Arranque del cliente: los 11 mixins de `deluxelib.mixins.json` se aplican sin errores.
7. **Changelog** del archivo en CurseForge con dos secciones: «Nuevo / arreglado» y «Cambios visibles».
8. **Publicar la lib primero.** Después, solo los mods que usen API nueva suben su mínimo (ver la guía
   de cada mod). Si fue MINOR, publicar todos los mods actualizados el mismo día.

## 4. Rango que deben declarar los mods

`[MÍNIMO,SIGUIENTE_MINOR)` — p. ej. `[1.0.3,1.1)`. Detalle en `docs/VERSIONING.md` de cada mod.
Nunca `[1.0.3,1.0.4)` (rompe con cada PATCH) ni `[1.0.3,)` (acepta rupturas futuras).

## 5. Mods que dependen de esta línea (1.20.1)

| Mod | Repo | Rango actual |
|---|---|---|
| Spectacular Mobs of Peligoro | `C:\Andrés\SMOP_1.20.1` (`master`) | `[1.0.3,1.1)` desde la 1.0.2 de SMOP |
| Mythos & Mortals | `C:\Andres\Trabajo\Mythos_Mortals_1.20.1` (`fixes-1.0.2`, `master`) | `[1.0.2,1.1)` desde la 1.0.4 de M&M |

Mantener esta tabla al día cuando cambie un rango o aparezca un mod nuevo.
