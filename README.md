# DeluxeLib

[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
![Minecraft 1.20.1](https://img.shields.io/badge/Minecraft-1.20.1-brightgreen)
![Forge 47](https://img.shields.io/badge/Forge-47.x-orange)
[![CurseForge](https://img.shields.io/badge/CurseForge-deluxe--lib-f16436)](https://www.curseforge.com/minecraft/mc-mods/deluxe-lib)

**DeluxeLib** is a Minecraft Forge library for building creature mods: animation, combat, AI,
flying mobs, rendering helpers and more. It powers the mobs in Darkblade's mods and is free for
anyone to use under the [MIT License](LICENSE).

This repository is the **Forge 1.20.1** line of the library.

## Features

**Animation**
- `MobAnimator`: per-mob animation controller with layers, priorities, loops and blending
- Death, falling-death, stagger and walk animation slots
- Client rig with additive components (idle blink, idle head, look-at, turn lean)
- Keyframe blending and humanoid pose application

**Combat**
- Poise and stagger system (`Staggerable`, `PoiseTracker`) with guard break
- Attack hitboxes, shapes, anchors and hit windows synced to animations
- Data-driven weapon poise values (`data/<namespace>/deluxelib/weapon_poise`)
- Poise bar rendering

**AI**
- `Cortex`: a finite-state "combat brain" with routines, senses, reflexes and a transition queue
- Ready-made routines (pursue, swing, wander, poise, scripted) and senses (nearest entity,
  hurt-by-attacker, owner assist)
- Animation-aware melee goals, animation lock, stagger and phased activity goals
- Smooth body rotation, directional move control and path following

**Entities**
- `AbstractFlyingEntity`: base for creatures that both walk and fly, with dual navigation,
  takeoff/landing lifecycle and flight tilt
- Perching (a creature riding on the player's raised arm)
- Possession (the player pilots a creature's camera and movement)
- Thrown weapons, guarding melee mobs and armored entities

**Client and rendering**
- Custom and flying mob renderers, rider pose and passenger layers
- Statue blocks with item rendering
- Camera shake profiles (`ScreenShakes`)
- Enchantment glint styles, item display tuning and particle effects

**Utilities**
- Per-biome spawn registration that generates `forge:add_spawns` biome modifiers during datagen
- Loot table and language data generators
- Motion debugging tools (`/deluxelib debug probe`)

## For players

Download DeluxeLib from [CurseForge](https://www.curseforge.com/minecraft/mc-mods/deluxe-lib) and
put it in your `mods` folder together with the mod that requires it. It does nothing on its own.

## For mod developers

Add DeluxeLib through [CurseMaven](https://www.cursemaven.com/) in your `build.gradle`:

```gradle
repositories {
    maven {
        url = "https://cursemaven.com"
        content { includeGroup "curse.maven" }
    }
}

dependencies {
    // Replace <fileId> with the CurseForge file ID of the DeluxeLib version you build against
    implementation fg.deobf("curse.maven:deluxe-lib-1594910:<fileId>")
}
```

Then declare the dependency in your `mods.toml`:

```toml
[[dependencies.yourmodid]]
    modId = "deluxelib"
    mandatory = true
    versionRange = "[1.0.3,1.1)"
    ordering = "AFTER"
    side = "BOTH"
```

### Examples

Register a camera shake once and play it anywhere:

```java
public static final ShakeProfile STOMP = ScreenShakes.register("stomp",
        ShakeProfile.builder().durationTicks(12).fadeOutTicks(8)
                .frequency(14f).amplitude(0.35f).easing(Interpolation.EASE_OUT).build());

ScreenShakes.play(serverLevel, STOMP);   // every player in the level
ScreenShakes.play(serverPlayer, STOMP);  // a single player
```

Build an AI state machine from an enum of states (`MyState` implements `CortexState`):

```java
Cortex<MyMob, MyState> cortex = Cortex.<MyMob, MyState>builder(MyState.IDLE)
        .bind(MyState.IDLE, new WanderRoutine<MyMob, MyState>(1.0)
                .onTargetFound(MyState.CHASE))
        .bind(MyState.CHASE, new PursueRoutine<MyMob, MyState>(1.2, null))
        .build();
```

## Versioning

DeluxeLib follows `MAJOR.MINOR.PATCH-<Minecraft version>`, for example `1.0.3-1.20.1`:

- **PATCH** only adds API or fixes bugs. Mods built against an older patch keep working.
- **MINOR** (or MAJOR) means something public changed in a breaking way.

Declare your range as `[MINIMUM,NEXT_MINOR)`, for example `[1.0.3,1.1)`. Avoid `[1.0.3,1.0.4)`,
which breaks on every patch, and `[1.0.3,)`, which accepts future breaking releases. Each release
is checked against the previous published jar with [`tools/api_diff.py`](tools/api_diff.py).
The full release process is in [`docs/VERSIONING.md`](docs/VERSIONING.md) (in Spanish).

## Building

```bash
./gradlew build
```

Requires Java 17. The built jar is written to `build/libs/`.

## Used by

- [Mythos & Mortals](https://www.curseforge.com/minecraft/mc-mods/mythos-mortals)
- [Spectacular Mobs Of Peligoro](https://www.curseforge.com/minecraft/mc-mods/spectacular-mobs-of-peligro-legacy-version)
- [Dawn of the Hunt](https://www.curseforge.com/minecraft/mc-mods/megafauna)
- [Pachyderms](https://www.curseforge.com/minecraft/mc-mods/pachyderms)
- [Diversity of Life](https://www.curseforge.com/minecraft/mc-mods/diversity-of-life)
- More than 40 modpacks ([full list](https://www.curseforge.com/minecraft/mc-mods/deluxe-lib/relations/dependents))

## Contributing

Bug reports and pull requests are welcome. Please open an issue first for larger changes, and
read [`docs/VERSIONING.md`](docs/VERSIONING.md) before changing anything public.

## License

DeluxeLib is released under the [MIT License](LICENSE).
Copyright (c) 2026 Andrés Eduardo Valladares Mendoza and contributors.
