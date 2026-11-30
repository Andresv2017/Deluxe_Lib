# DeluxeLib (Forge 1.20.1)

## Versionado y releases — OBLIGATORIO

Esta librería la usan mods ya publicados. Antes de **cambiar `mod_version`, quitar o cambiar algo
`public`/`protected`, tocar un paquete de red, una clave de config o un JSON de datapack, o preparar un
jar para publicar**, leer y seguir `docs/VERSIONING.md` de principio a fin.

Resumen (no sustituye a la guía):
- PATCH (`1.0.x`) = solo añadir y arreglar. Cualquier ruptura = MINOR (`1.x.0`) y los mods se publican a la vez.
- Antes de publicar: `python tools/api_diff.py <jar publicado anterior> <jar nuevo>` tiene que dar OK
  (exit 0) para una PATCH.
- Probar la build nueva con cada mod consumidor de la tabla de `docs/VERSIONING.md` §5.
- Nunca reutilizar un número de versión publicado ni publicar builds `-local` / de prueba.
- Al terminar un cambio de versión, actualizar la tabla de consumidores de `docs/VERSIONING.md`.
