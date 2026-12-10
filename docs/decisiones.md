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
| D21 | ~~Livestream RTMP desactivado hasta la Fase 4~~ Hecho: formulario, banner con progreso, batería y botón Parar | El formulario RTMP es parte de la Fase 4; mientras, la interfaz antigua sigue en el APK pero sin lanzador |
| D22 | Todos los ganchos de prueba de upstream con los mismos nombres (`pin`, `nojoin`, `autoscan`, `wifi`, `offload`/`pick`, `pageforce`, `pagesize`, `pageauto`, `nowriterefresh`) y el atajo de cámara, en `state/TestHooks.kt`. `autoscan` no hace nada porque la pantalla de cámaras ya busca al abrirse | Solo afectan a pruebas con `adb` |
| D23 | La tarjeta de cámara muestra la última batería y almacenamiento conocidos, con «hace X» | Se guardan en `uo_last_<mac>` (prefs) en cada aviso de estado; se borran al olvidar la cámara |
| D25 | La cola de descargas llama a `MediaDownloader.run` con un archivo cada vez | Permite pausar, cancelar y reintentar sin tocar el motor. Pausar y cancelar actúan al terminar el archivo en curso; el parcial queda reanudable |
| D26 | Selección y cola separadas: «Descargar (n)» pone en cola lo seleccionado y empieza ya | Upstream usa la selección como cola. Separarlo deja seguir navegando y seleccionando mientras descarga |
| D27 | Si cae el Wi‑Fi de la cámara la cola se pausa sola y reintenta los fallidos al reconectar | Igual que `maybeResumeAfterRejoin` de upstream, pero visible en la hoja de descargas |
| D28 | El visor recorre la lista filtrada que había al abrirlo; las ráfagas y grabaciones en bucle se ven con una tira de fotogramas | Equivale al deslizar de `MediaPreviewActivity` |
| D29 | El visor sigue usando `VideoView` (MediaPlayer), sin ExoPlayer | Es lo que usa upstream y no añade dependencias. Las miniaturas al arrastrar la barra reutilizan `ui.ScrubFrames` |
| D30 | Al cerrar la sesión con la cámara, lo que quedaba en cola pasa a «fallido» para reintentarlo después | Upstream perdía la cola |
| D31 | El menú de la tarjeta sigue activo con GPS o RTMP en marcha; cada acción comprueba y avisa | Así se llega al diálogo «¿Parar la emisión?» antes de iniciar GPS, como en upstream |
| D32 | ~~La interfaz antigua se queda en el APK sin lanzador~~ Retirada a petición del propietario (P7): fuera `ui/MainActivity`, `ui/MediaPreviewActivity`, sus vistas, layouts y los recursos que solo usaban ellas | Se conserva `ui/ScrubFrames` porque lo usa el visor. Para portar arreglos de upstream, las marcas `// upstream:` siguen apuntando a la función de origen en la historia de upstream |
| D33 | El PR de Dependabot que toca los workflows no se fusiona solo | Cambiar CI necesita tu visto bueno |
| D24 | Los textos de la interfaz están en `values*/strings_ultimate.xml` con prefijo `uo_`; de, uk y zh‑rCN usan el inglés hasta traducirse | Conflictos mínimos con upstream |
| D34 | Al retirar la interfaz antigua se recuperan dos detalles que faltaban: la ilustración del dron con el botón de encendido parpadeando al aprobar el emparejamiento, y en la Osmo Nano la línea de energía (voltaje, corriente, base) en los chips de estado | Paridad con `dialog_drone_approval` y `StatusPillView.powerLabel` |
| D35 | El PR de Dependabot que sube Gradle 9, AGP 9 y Kotlin 2.5 no se fusiona | Es un salto de versión mayor, el CI falla con él y es la decisión abierta P6. Se retoma si respondes que sí a P6. El #12 es la misma subida y sigue el mismo criterio |
| D36 | Pipelines añadidos: dependencias prohibidas (CI y release), build reproducible (CI), zizmor (workflows), y en la release `apksigner verify`, suma SHA-256 y atestación de procedencia | Pedido por el propietario. La release ya no usa la caché de Gradle y Dependabot espera 7 días antes de proponer una versión nueva, ambos por indicación de zizmor. Detalle en `RELEASING.md` |
| D37 | Tests de `state/`: las decisiones se sacan a funciones puras (`QueueRules`, `GalleryRules`, `ConnectionRules` y las de RTMP) y la cola se prueba entera con un descargador y una conexión falsos. Los tests unitarios devuelven valores por defecto desde las clases de Android | Así se prueban en la JVM, sin Robolectric ni emulador. La lista de cámaras y los ViewModels quedan sin tests porque dependen de `BluetoothDevice` y de `Application`; se cubren probando en el dispositivo |
| D38 | Cadena de compilación propia: AGP 9.5, Gradle 9.9 (con la suma SHA-256 de la distribución fijada), Kotlin 2.5 integrado en AGP, compileSdk 37.1 y targetSdk 36. Con ella, Material 3 1.5 Expressive: tema y movimiento expresivos, indicador de carga con formas, botones conectados para el tema, barra flotante para la selección y campos de contraseña seguros | Respuesta del propietario a P6. El build sigue siendo reproducible y sin dependencias prohibidas. `LoadingIndicator` sigue siendo experimental y su opt-in vive solo en `compose/Loading.kt`. targetSdk no cambia, para no alterar el comportamiento en ejecución |
| D39 | Fase 5: un servicio en primer plano (`dataSync`) mantiene viva la app mientras la cola tiene trabajo y muestra el progreso con pausar, reanudar y cancelar; al terminar deja una notificación con el resumen. El permiso de notificaciones se pide una vez, al descargar por primera vez | La cola sigue siendo la misma (`DownloadQueue`); el servicio solo la observa, así no se toca el motor. Sin permiso de notificaciones las descargas funcionan igual, solo que sin aviso |

## Dudas abiertas

Ver `docs/fase0.md`, sección 6 (P1 a P5), y además:

- ~~**P6.**~~ Resuelta: sí, se sube a Gradle 9, AGP 9, Kotlin 2.5 y compileSdk 37 para Material 3 Expressive (D38).
- **Fase 5:** sí, descargas en segundo plano con notificación (D39).
- ~~**P7.**~~ Resuelta: interfaz antigua retirada (D32).
