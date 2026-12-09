# Decisiones tomadas durante el desarrollo

Complementa la sección 5 de `docs/fase0.md`. Cada decisión se puede revisar; las que necesitan respuesta están en «Dudas abiertas».

## Fase 1

| # | Decisión | Motivo |
|---|---|---|
| D16 | Compose 1.11 (BOM 2026.06.01) y Material 3 1.4.0 | Son las últimas que compilan con AGP 8.13 y compileSdk 36, la cadena de upstream. Compose 1.12+ y Material 3 1.5 exigen AGP 9.1 y compileSdk 37 |
| D17 | Sin componentes Expressive (`MaterialExpressiveTheme`, `LoadingIndicator`, `MotionScheme`) | En Material 3 1.4.0 son internos. El aire «expresivo» se consigue con formas grandes, pesos de título más fuertes y animaciones propias. Se activan al pasar a Material 3 1.5 |
| D18 | Lista de cámaras ordenada por última conexión (`SavedCameras.recent`) | Upstream usa el orden de guardado; la reciente es la que se busca casi siempre |
| D19 | La tarjeta «No se pudo unir» aparece siempre, con campo de contraseña | Upstream no muestra nada si no había contraseña guardada y la conexión simplemente se para |
| D20 | Nuevo error «No se puede contactar con la cámara» si el BLE cae antes de emparejar | Upstream solo ocultaba la barra de progreso |
| D21 | Livestream RTMP visible en el menú pero desactivado hasta la Fase 4 | El formulario RTMP es parte de la Fase 4; mientras, la interfaz antigua sigue en el APK pero sin lanzador |
| D22 | Ganchos de prueba soportados: `pin`, `nojoin` y el atajo de cámara. `autoscan`, `wifi`, `offload`, `pageforce`, `pagesize`, `pageauto`, `nowriterefresh` quedan para la Fase 4 | Solo afectan a pruebas con `adb` |
| D23 | Batería y almacenamiento en la tarjeta de cámara: todavía no | Solo se conocen con la cámara conectada; se guardará el último estado conocido en la Fase 2 |
| D24 | Los textos de la interfaz están en `values*/strings_ultimate.xml` con prefijo `uo_`; de, uk y zh‑rCN usan el inglés hasta traducirse | Conflictos mínimos con upstream |

## Dudas abiertas

Ver `docs/fase0.md`, sección 6 (P1 a P5), y además:

- **P6.** ¿Subimos a AGP 9 y compileSdk 37 para tener Material 3 Expressive completo? Cambia la cadena de compilación respecto a upstream y a lo que F‑Droid usa hoy para Osmosis.
