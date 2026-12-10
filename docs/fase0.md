# UltimateOsmo — Fase 0: análisis

Base analizada: `upstream/main` de KonradIT/osmosis, commit `0de3bfc` (2026-12-05, «Identify camera model by first bytes (#62)», versión 1.6.1-rc1, versionCode 46).
Rutas relativas a `app/src/main/java/dev/konraditurbe/osmosis/`. Los números de línea son de esa revisión.

Resumen en una frase: la interfaz actual no solo pinta, también **orquesta el protocolo**. Casi todo el flujo de conexión (emparejado BLE, lectura de credenciales, unión a la Wi‑Fi, arranque del datalink, reconexiones y descargas) vive en `ui/MainActivity.kt`. Por eso la capa de estado nueva tiene que heredar ese código, no solo envolver al motor.

---

## 1. Inventario de funciones y pantallas

### 1.1 Pantallas y estructura

| Pantalla / estado | Dónde | Notas |
|---|---|---|
| Selector de cámaras (inicio) | `ui/MainActivity.kt` grupo `selectorGroup`; `rebuildCameraList` L634, `switchToSelector` L1009 | Lista `cameraList` + `selectorHint` + `btnRescan` + barra `connectBar` (progreso de conexión) |
| Galería | grupo `gridGroup`; `showGrid` L1555, `switchToGrid` L1007 | Cuadrícula 3 col. vertical / 6 horizontal (`gridColumns` L1626), cabeceras de fecha, chips, FAB descargar/borrar, área de progreso |
| Píldora de estado | `ui/StatusPillView.kt` `render` L75; desde `showGrid` y `onCameraStatus` L1849 | Nombre, batería (barra de color, carga), una fila por almacenamiento (SD / interna) con libre/total, fila de energía solo en Nano (`isNano` L1856). Oculta en horizontal (`applyOrientationChrome` L522) |
| Banner de bloqueo | `renderLock` L534; clic en `lockBanner` (onCreate ~L376) | Rojo: GPS activo / RTMP en directo (+ batería). Ámbar: GPS arrancando / RTMP conectando (paso actual). Tocar = parar GPS o RTMP |
| Visor | `ui/MediaPreviewActivity.kt` (actividad aparte, `exported=false`) | Ver 1.4 |
| Atajos de lanzador | `ui/CameraShortcuts.kt` `refresh` L28 | Hasta 4 cámaras recientes, extra `shortcut_mac` → autoconexión (`onCreate`, `onNewIntent` L458) |
| Tema Material You | `OsmosisApp.kt` | `DynamicColors.applyToActivitiesIfAvailable` |

### 1.2 Selector de cámaras y conexión

| Función | Dónde | Detalle |
|---|---|---|
| Escaneo BLE (~4 s) | `startCameraScan` L584 | Pide permisos (`requiredPerms` L1126: SCAN+CONNECT, o FINE_LOCATION < API 31). Para a los 4 s y reconstruye la lista; autoselección por `autoPickMac`/`autoPick` |
| Botón reescanear | `btnRescan` → `startCameraScan(select=true)` | No hay «tirar para refrescar» |
| Fila de cámara | `ui/CameraListAdapter.kt` `onBindViewHolder` L150‑186 | Nombre de modelo, matraz si `!verified`, señal en rango/fuera, etiqueta NUEVA (`!saved`), etiqueta LIVE (`liveMac`) |
| Tocar fila → conectar | `onCamRowClick` L656 → `onCameraChosen` L1022 → `connectAndOffload` L1063 | Bloqueado si GPS activo (toast `gps_active_select_blocked`) o RTMP; fuera de rango → toast `camera_not_in_range` |
| Deslizar fila: Stream / GPS / Borrar | `ui/SwipeRevealLayout.kt`; acciones `onCamRowLivestream` L674, `onCamRowGps` L692, `onCamRowDelete` L716 | Gesto oculto. Hay acciones de accesibilidad equivalentes (`syncAction` L197 del adaptador) |
| Modo bloqueado | `CameraListAdapter.applyLock` L189 | Filas atenuadas y sin deslizar mientras GPS/RTMP ocupan el BLE |
| Borrar cámara guardada | `onCamRowDelete` L716 (diálogo `delete_camera_title/message`) → `forgetCamera` L733 | Borra `SavedCameras`, `pass_<mac>` y refresca atajos |
| Modelo no reconocido | `warnUnrecognized` L1048 | Diálogo `unrecognized_model_title/message`, botón `connect_anyway` |
| Emparejado: aprobar en cámara | `showPairingApproval` L1177, `dismissPairingApproval` L1215 | Diálogo no cancelable `pairing_approval_title`. En drones, vista `dialog_drone_approval` con animación de parpadeo del botón (`startPowerBlink` L1204) |
| Cámara sin activar | `showNotActivated` L1099 (temporizador de 4,5 s en `onPaired` L1220) | Diálogo `camera_not_activated_title/message`, solo OK |
| Contraseña Wi‑Fi | `promptPasswordFor` L1107 | Diálogo con campo; guarda `pass_<mac>` |
| Bluetooth apagado | `promptEnableBluetooth` L616 | Diálogo `bluetooth_off_*`, `ACTION_REQUEST_ENABLE` o ajustes de BT |
| Wi‑Fi apagada | `promptEnableWifi` L1327 | Diálogo no cancelable `wifi_off_*`, abre `Settings.Panel.ACTION_WIFI` |
| Consentimiento del sistema Wi‑Fi | `promptWifiConsent` L1317 → `startWifiFlow` L1344 (`ApJoiner`) | Ventana del propio Android (WifiNetworkSpecifier). Por eso `FLAG_KEEP_SCREEN_ON` |
| No se pudo unir a la Wi‑Fi | `onWifiJoinFailed` L1493 | Reintento WPA3→WPA2 silencioso; luego diálogo `couldnt_join_wifi` + `reenter_password` / `back_to_cameras`. **Sin contraseña guardada no se muestra nada** |
| Red bloqueada (VPN, cortafuegos, permiso Red) | `reportUnreachable` L1533 | Diálogo `camera_network_blocked_*` con solo OK: el caso de GrapheneOS que cita la especificación. Sin `BindFailure` → toast `camera_unreachable` |
| Progreso de conexión | `setConnectProgress` L1863 | 15 GATT listo · 28 emparejado · 35 pidiendo Wi‑Fi · 58 unido · 60‑98 leyendo manifiesto · 100 galería · 0 oculto |
| Pérdida de BLE | `onDisconnected` L2333 | Con galería visible vuelve al selector sin aviso |
| Pérdida de Wi‑Fi | `ApJoiner.onLost` (L1382) | Hasta 3 reuniones (`MAX_WIFI_REJOINS`); reanuda la descarga (`maybeResumeAfterRejoin` L2061) |
| Volver | `OnBackPressedCallback` (onCreate L307) | En galería → `switchToSelector` (desmonta todo) |
| Ganchos de prueba por Intent | onCreate | `pin`, `nojoin`, `nowriterefresh`, `pageforce`, `pagesize`, `pageauto`, `autoscan`, `wifi`+`ssid`+`pass`, `offload`+`pick` |

### 1.3 Galería

| Función | Dónde | Detalle |
|---|---|---|
| Cuadrícula + cabeceras de fecha | `ui/MediaGridAdapter.kt` `headerLabel` L120, `setRows` L96 (DiffUtil) | HOY / AYER / «30 JUL 2026» / FECHA DESCONOCIDA |
| Celda | `MediaGridAdapter` + `net/ImageLoader`, `net/MetaLoader` | Miniatura, número `%04d`, duración `m:ss` y tamaño; un único icono por prioridad: favorito > ráfaga > panorámica > vídeo > foto; tijeras si va recortado; casilla si está en cola. **No muestra resolución, fps ni «descargado»** |
| Filtros | `wireGalleryChips` L1653, `applyChipsToAdapter` L1709 | Fotos / Vídeos (excluyentes), Favoritos, Seleccionar |
| Seleccionar | chip `chipSelect`; pulsación larga en el chip = seleccionar todo visible / limpiar | En modo selección, tocar el cuarto superior derecho marca (`inCheckboxZone` L223 del adaptador). Ráfagas siempre abren el visor. **No hay arrastre ni «seleccionar día»** |
| Pulsación larga en celda | `onGridLongPress` L1903 | Lista: favorito/quitar favorito, borrar (si `deletable`) |
| Favorito | `toggleFavorite` L1918 | Optimista; toasts `favoriting`, `favorite_failed`, `favorite_no_handle` |
| Borrar uno | `confirmDelete` L1936 | Diálogo con handle en hex; toasts `deleting`, `deleted`, `delete_no_response`, `delete_failed` |
| Borrado en lote | `onBulkDeleteClicked` L1978, `runBulkDelete` L2003 | FAB visible con selección; diálogo con los 6 primeros nombres y cuántos se omiten |
| Cargar más (paginación) | `installPullToLoadMore` L1785, `loadMorePages` L1823 | Tirar hacia arriba al final (88 dp) |
| Almacenamiento por archivo | `applyStorageAndSort` L1728, `resolveStorage` L1752, `probeStorage` L1773 | Adivina SD/interna y lo confirma con HEAD |
| Cámara vacía | `showGrid` | Toast `no_media_found` |

### 1.4 Visor (`ui/MediaPreviewActivity.kt`)

| Función | Dónde |
|---|---|
| Vídeo por streaming del proxy LRF/LRV/XRF con `VideoView`, en bucle, alternativas si falla | `loadVideo` L743, `startStream` L761 |
| Foto (HTTP → Bitmap) con zoom por pellizco y doble toque (`ui/PhotoZoom.kt`) | `loadPhoto` L792 |
| Barra superior: número, n/N del grupo, fecha, resolución · fps | `renderTop` L641 |
| Gestos: toque = mostrar/ocultar controles; deslizar rápido = anterior/siguiente (no con zoom) | `installSwipeAndTap` L216, `loadItem` L253 |
| Reproducir/pausa, ±5 s, barra de progreso, tiempos | `togglePlay` L558, `seekBy` L563, `seekToMs` L736 |
| Burbuja con fotograma al arrastrar (`ui/ScrubFrames.kt`, solo ≥ 6 s) | `startScrubFrames` L673, `showScrubPreview` L692 |
| Highlights en la barra (`ui/HighlightSeekBar.kt`) | `loadHighlights` L660 |
| Recorte con botones `[` y `]` | `setupTrimListeners` L505‑547 |
| Añadir/quitar de la cola (con o sin recorte); gris si ya descargado | `commitQueue` L307, `refreshQueueButton` L450 |
| Archivos auxiliares (.DNG de una foto, .WAV de un vídeo): diálogo `sidecar_title` | `offerSidecar` L338, `dropSidecar` L362 |
| Ráfagas, intervalos y capítulos de grabación en bucle: tira de miniaturas | `setupBurstStrip` L375, `selectFrame` L392, `switchChapter` L403 |
| Capturar fotograma (en pausa) → `Pictures/Osmosis` | `captureFrame` L586 |
| Compartir / Editar la copia guardada | `sendSavedCopy` L484 |
| Errores: `no_preview`, `cant_play_clip`, `preview_unavailable` | `showStatus` L831 |

### 1.5 Descargas

| Función | Dónde | Detalle |
|---|---|---|
| Cola | `MediaGridAdapter` (`selected` por ruta, `selectedEntries` L272) | Sobrevive a reconstrucciones de la cuadrícula |
| Descargar | `onDownloadClicked` L2069 → `net/MediaDownloader.run` en un `Thread` | Destino fijo: `Movies/Osmosis`, `Pictures/Osmosis`, `Download/Osmosis` (MediaDownloader L257‑260) |
| Progreso | callbacks `onStart` L2098, `onFileStart` L2107, `onTick` L2115, `onFileDone` L2094, `onComplete` L2127 | Barras total y por archivo; resumen `download_done` (guardados, omitidos, fallidos) que desaparece a los 3 s |
| Duplicados | `MediaDownloader.downloadOne` L96 | Siempre se omiten si ya existen en la carpeta Osmosis |
| Reanudación | MediaDownloader (prefs `osmosis_dl`) + `maybeResumeAfterRejoin` | Reanuda archivos a medias |
| Recorte | `MediaDownloader` (MediaExtractor/MediaMuxer) | Exporta el tramo |
| **No existe** | — | Cancelar, pausar, reintentar, velocidad, notificación |

### 1.6 GPS sync, RTMP, drones y registros

| Función | Dónde |
|---|---|
| GPS sync: permisos (ubicación + notificaciones), aviso si hay RTMP (`rtmp_stop_for_gps_*`), servicio en primer plano | `onCamRowGps` L692, `startGpsMode` L742; `rsdk/GpsService.kt` |
| Notificación de GPS sync (canal `gps_sync`, id 42, acción Parar) | `rsdk/GpsService.kt` L131‑270 (**en el motor**) |
| RTMP: formulario (URL, SSID, clave, resolución, calidad, EIS), validación, preferencias `rtmp_*` | `promptRtmp` L819, `rtmpPref` L903, `startRtmp` L911, `rtmpListenerFor` L961 |
| Drones: emparejado con identidad propia, aprobación con animación, serie por BLE, `DroneSession` | `pairIdentity` L1166, `onPaired` L1220, `onNotification` 0x51/0x01, `startDatalink` L1414 |
| Guardar registros (interruptor) y compartirlos comprimidos | `btnSaveLogs` (onCreate), `offerToShareLogs` L2375, `shareLogGzipped` L2385 (FileProvider, sin destinatario fijo) |
| Autoprueba DUML al arrancar | `selfTestDuml` L562 |

### 1.7 Notificaciones, permisos y otras superficies

- Única notificación: la del servicio de GPS sync (motor). No hay notificaciones de descarga.
- Permisos del manifiesto: BLUETOOTH_SCAN/CONNECT (+ legados ≤ 30), ACCESS_FINE_LOCATION, FOREGROUND_SERVICE(_LOCATION), POST_NOTIFICATIONS, WIFI/NETWORK state y change, INTERNET, NEARBY_WIFI_DEVICES.
- `networkSecurityConfig` permite texto claro (la cámara sirve HTTP en 192.168.2.1).
- Preferencias (`osmosis`): `save_logs`, `pass_<mac>`, `rtmp_url/ssid/psk/res/quality/eis`, `saved_cameras`, `cam_ts_<mac>`, `rsdk_device_id`, `drone_app_identity`; (`osmosis_dl`): reanudación de descargas.
- Textos: 169 cadenas en inglés, 168 en es/de/uk/zh‑rCN (solo falta `app_name`, que no se traduce). Sin plurales.

---

## 2. Mapa interfaz ↔ motor

### 2.1 Llamadas de la interfaz al motor

| Paquete | Llamadas | Desde |
|---|---|---|
| `ble/` | `OsmoScanner(adapter, listener).start/stop/isScanning` | `startCameraScan`, `onDestroy` |
| | `GattClient(ctx, listener).connect/disconnect/close/writeCommand` | `connectAndOffload`, keepalive L259, `onPaired`, `onReady`, `teardownOffload` |
| | `Brand.of`, `CameraModel.resolve/DEFAULT/alternate()` y sus campos (`livestream`, `gpsSync`, `recognized`, `pairingToken`, `isDrone`, `wpa3`, `datalinkPort`, `tcpPoke`, `djiStreamType`, `verified`, `singleSdStorage`) | selector, conexión, RTMP |
| `duml/` | `OsmoCommands.sessionPing/session5310/wifiQuery/setPairingPin/connectWifi`, tablas `STREAM_*`; `DjiMessage(...).encode()/fromBytes/format`, `DjiPairMessagePayload` | `onReady`, `onPaired`, `onNotification` (respuestas automáticas), `maybeStartOffload` L1280, `selfTestDuml` |
| `net/` | `ApJoiner(ctx, l).join/rejoin/release`, `BindFailure.describe` | `startWifiFlow`, `onLost`, `teardownOffload` |
| | `HttpClient("192.168.2.1").headCode/head/getBytes` | `probeStorage`, visor |
| | `ImageLoader.load(path, ImageView)`, `MetaLoader.load(file, TextView)` | adaptador de cuadrícula, visor |
| | `MediaDownloader(ctx, http, log).run(jobs, progress)`, `downloadedUri`, `mimeOf` | `onDownloadClicked`, visor |
| | `FrameCapture.capture(f, ms)`, `captureName` | visor |
| | `PreviewNav.items/isQueued/trimFor/setQueued/clear`, `Highlights.provider` | `showGrid` L1606, `launchPreview` L1889, `teardownOffload`; leídos en el visor |
| `camera/` | `CameraSession(log, port, tcpPoke)` como `MediaSession`; `PathAddressing.byPath` | `startDatalink`; `resolveStorage`, visor |
| `drone/` | `DroneSession(log, port, serial)`, `DronePairing.identifier/sendBleSetup`, `DroneSerial.inTunnelFrame` | `startDatalink`, `onPaired`, `onNotification` |
| `core/` | `MediaSession.fetchFileList/fetchNextPage/startKeepAlive/close/expandBurstGroup/getHighlights/setFavorite/deleteFiles`, `handshakeOk`, `moreAvailable` | `startDatalink`, `loadMorePages`, `openPreview` L1878, `toggleFavorite`, `confirmDelete`, `runBulkDelete` |
| | `SavedCameras.all/recent/save/remove`, `StorageRules.mountGuess`, `FileLog.start/stop/write/currentFile`, `CameraFile`, `CameraStatus`, `TrimRange`, `VideoFormats.label`, `urlPath/thumbUrlPath/previewCandidates` | varios |
| `rsdk/` | `GpsService.start/stop`, `GpsSyncState.addListener/removeListener/locked/phase/cameraName` | `startGpsMode`, `lockBanner`, `onStart/onStop` |
| `stream/` | `RtmpStreamer(ctx, l).start(device, StreamSettings)/stop` | `startRtmp`, banner, `startGpsMode`, `onDestroy` |
| `dcf/` | ninguna directa (solo a través de `MediaAddressing`) | — |

### 2.2 Callbacks del motor hacia la interfaz

| Origen | Callback | Hilo | Efecto actual |
|---|---|---|---|
| `OsmoScanner.Listener` | `onHit(device, rssi, name, modelGuess, modelId)`, `onLog` | hilo del escáner | `rebuildCameraList`; autoconexión por atajo |
| `GattClient.Listener` | `onReady`, `onNotification(char, raw, DjiMessage?)`, `onDisconnected`, `onLog` | hilo binder BLE | Máquina de estados de emparejado en `onNotification` L2223: estado 0x07/0x45 (1 = ya emparejado, 2 = aprobar), 0x07/0x46 aprobado, 0x07/0x07 SSID, 0x07/0x0E contraseña, 0x00/0x32 estado de activación, 0x51/0x01 serie del dron |
| `ApJoiner.Listener` | `onNetwork(net, link, BindFailure?)`, `onFailed(reason)`, `onLost`, `onLog` | hilo de ConnectivityManager | Arranca datalink; diálogo de fallo; reuniones |
| `MediaSession` | `onStatus(CameraStatus)`, `onFetchProgress(0..100)` | hilo de sesión/keep‑alive | Píldora de estado; barra de conexión |
| `MediaDownloader.Progress` | `onStart`, `onFileStart`, `onTick`, `onFileDone`, `onComplete` | hilo que llama a `run` | Área de progreso |
| `RtmpStreamer.Listener` | `onStep(texto)`, `onStreaming`, `onBattery(%)`, `onDone(motivo)`, `onLog` | mezclado (hilo propio, BLE, quien llama) | Banner, toast del motivo, reescaneo |
| `GpsSyncState.Listener` | `onGpsSyncState(phase, name)` | quien llama a `set` (principal) | Banner, bloqueo del selector |
| `RsdkController.Listener` | — (solo lo usa `GpsService`) | principal | — |
| `ImageLoader` / `MetaLoader` | `view.post {}` sobre la vista recibida | pool propio → principal | Miniatura y metadatos |
| `Highlights.provider`, `PreviewNav.*` | puentes globales, extracción | quien lee | Visor |

---

## 3. Propuesta de capa de estado

### 3.1 Principios

1. **Una sola actividad Compose** (`compose/UltimateActivity`) con Navigation Compose: Cámaras → Conexión → Galería → Visor, y Descargas y Ajustes como hoja/pantalla. Al estar en la misma actividad, el visor no necesita los puentes globales `PreviewNav` y `Highlights`.
2. **Código nuevo en paquetes nuevos**, nunca en los del motor ni editando la interfaz antigua: `state/` (controladores, repositorios y ViewModels, sin Compose) y `compose/` (pantallas). Archivos nuevos = cero conflictos de merge.
3. **El código de orquestación de `MainActivity` se traslada a `state/` casi línea a línea**, con comentarios `// upstream: MainActivity.<función>` para poder portar a mano cada arreglo futuro de upstream. Es la parte más delicada y la que más tiene que conservar el comportamiento.
4. Todo lo que hoy llega por callbacks en hilos variados se convierte en `StateFlow` (estado) y `SharedFlow`/`Channel` (eventos de un solo uso) en un único hilo; la interfaz solo observa.
5. Los objetos con vida de proceso (sesión BLE, datalink, cola de descargas) viven en un **`AppGraph`** creado en la `Application` (inyección manual, sin Hilt: menos dependencias y menos tiempo de compilación), no en los ViewModels, para sobrevivir a rotaciones y a la navegación.

### 3.2 Componentes

| Componente | Responsabilidad | Envuelve | Origen en upstream |
|---|---|---|---|
| `state/ScanRepository` | Escaneo BLE, lista fusionada guardadas + detectadas, permisos y estado del adaptador | `OsmoScanner`, `SavedCameras`, `Brand`, `CameraModel` | `startCameraScan`, `rebuildCameraList`, `onHit`, `forgetCamera` |
| `state/ConnectionController` | Máquina de estados de conexión: GATT → emparejado → credenciales → Wi‑Fi → datalink → manifiesto; keepalive BLE; reuniones Wi‑Fi; desmontaje | `GattClient`, `OsmoCommands`, `DjiMessage`, `DronePairing`, `DroneSerial`, `ApJoiner`, `CameraSession`/`DroneSession` | `onCameraChosen`…`startDatalink`, `onReady`, `onNotification`, `onDisconnected`, `teardownOffload` |
| `state/MediaRepository` | Lista de archivos, paginación, almacenamiento, ráfagas, highlights, favorito y borrado (serializados en un `Executor` como `cmdExec`) | `MediaSession`, `StorageRules`, `PathAddressing`, `HttpClient` | `showGrid`, `applyStorageAndSort`, `loadMorePages`, `toggleFavorite`, `confirmDelete`, `runBulkDelete`, `openPreview` |
| `state/DownloadQueue` | Cola por ruta (con recorte y miembro de ráfaga), ejecución **archivo a archivo** con `MediaDownloader.run(listOf(job))` para poder pausar y cancelar entre archivos, velocidad calculada con `onTick`, reanudación tras reunión | `MediaDownloader` | `MediaGridAdapter.selected*`, `onDownloadClicked`, `maybeResumeAfterRejoin` |
| `state/ThumbnailLoader` | Miniaturas y metadatos como `ImageBitmap`/texto para Compose, con caché LRU | `HttpClient`, `thumbUrlPath`, `EmbeddedJpeg` | sustituye a `ImageLoader`/`MetaLoader`, que exigen `ImageView`/`TextView` |
| `state/LiveServicesRepository` | GPS sync y RTMP: fase, paso, batería, bloqueo | `GpsService`, `GpsSyncState`, `RtmpStreamer` | `startGpsMode`, `promptRtmp`, `startRtmp`, `rtmpListenerFor`, `renderLock` |
| `state/SettingsRepository` | Tema, registros, preferencias de RTMP | `FileLog`, SharedPreferences `osmosis` (mismas claves, para conservar datos al actualizar) | `btnSaveLogs`, `rtmpPref` |
| `state/AppGraph` | Crea y comparte lo anterior | — | — |

### 3.3 ViewModels y modelos de estado

```kotlin
// Cámaras
data class CamerasUiState(
    val cameras: List<CameraCard>, val scanning: Boolean, val bluetooth: AdapterState,
    val lock: LockState?, val missingPermissions: Set<String>,
)
data class CameraCard(
    val mac: String, val name: String, val model: ModelInfo, val inRange: Boolean,
    val saved: Boolean /* NUEVA si false */, val live: Boolean,
    val battery: Int?, val storage: StorageInfo?, // último CameraStatus conocido
    val actions: Set<CardAction>, // CONNECT, GPS, RTMP, FORGET según CameraModel
)
sealed interface LockState { data class Gps(val phase, val name); data class Rtmp(val step: String?, val live: Boolean, val battery: Int?, val host: String) }
sealed interface CamerasEvent { Scan; Connect(mac); ConfirmUnrecognized(mac); StartGps(mac); StartRtmp(mac, RtmpForm); Forget(mac); StopLock; RequestPermissions(...) }

// Conexión
data class ConnectionUiState(val camera: CameraCard?, val step: ConnectionStep, val error: ConnectionError?, val progress: Float)
enum class ConnectionStep { BLUETOOTH, PAIRING, AWAITING_APPROVAL, WIFI, READING, DONE }
sealed interface ConnectionError {
    data object BluetoothOff; data object WifiOff            // acción: encender
    data object NotActivated                                 // texto: activar una vez con DJI Mimo
    data class WrongPassword(val ssid: String, val wpa3Tried: Boolean) // campo en la tarjeta
    data class NetworkBlocked(val vpn: Boolean, val detail: String)    // acción: ajustes de la app
    data class Unreachable(val ssid: String); data object LinkLost; data object UnrecognizedModel
}

// Galería
data class GalleryUiState(
    val header: CameraHeader /* nombre, conexión, batería, almacenamiento */, val filter: Filter /* ALL/PHOTOS/VIDEOS/FAVORITES */,
    val sections: List<DaySection>, val selection: Set<String>, val loadingMore: Boolean, val moreAvailable: Boolean,
)
data class MediaItem(val path: String, val thumb: String, val kind: Kind, val duration: Int?, val resolution: String?, val fps: String?,
    val favorite: Boolean, val downloaded: Boolean, val queued: Boolean, val trimmed: Boolean, val groupSize: Int)

// Visor
data class ViewerUiState(val items: List<MediaItem>, val index: Int, val group: List<MediaItem>, val trim: TrimRange?,
    val highlights: List<Int>, val savedUri: Uri?, val sidecarOffer: Sidecar?, val capture: CaptureState)

// Descargas
data class DownloadsUiState(val jobs: List<JobState>, val totalBytes: Long, val doneBytes: Long, val bytesPerSec: Long,
    val running: Boolean, val paused: Boolean, val summary: Summary?)
```

Eventos de un solo uso (mensajes cortos, abrir ajustes, compartir, hápticos) por `Channel<UiEffect>` en cada ViewModel.

### 3.4 Costuras en el motor

Con el diseño anterior **no hace falta tocar el motor en las Fases 1‑3**. Detalle:

| Necesidad | Solución sin costura | Costura mínima, solo si hiciera falta |
|---|---|---|
| Miniaturas en Compose (`ImageLoader`/`MetaLoader` piden vistas) | `ThumbnailLoader` propio sobre `HttpClient` | Sobrecarga `load(path, (Bitmap?) -> Unit)` |
| Cancelar/pausar descargas | Ejecutar archivo a archivo; la pausa espera al final del archivo en curso | `@Volatile var cancelled` comprobado en `onTick` de `MediaDownloader` (permitiría cancelar a mitad) |
| Carpeta de destino configurable | No se ofrece (ver dudas) | Parámetro `folder = "Osmosis"` en `MediaDownloader` y `FrameCapture` |
| Duplicados: «mantener ambos» o «sobrescribir» | Solo «omitir», como ahora | Parámetro de política en `downloadOne` |
| Motivos de fallo en inglés fijo (`RtmpStreamer.onDone`, `ApJoiner.onFailed`) | Se clasifican por texto en `state/` con respaldo al texto original | Enum de motivo junto al texto |
| Notificación de GPS sync (usa `R.string` del motor) | Se deja igual; las cadenas ya están traducidas | — |

Toda costura que se añada se documentará en `docs/costuras.md` con el diff exacto, para resolver los merges rápido.

---

## 4. Riesgos

### 4.1 Merge con upstream

| Riesgo | Probabilidad | Mitigación |
|---|---|---|
| Upstream sigue arreglando el flujo de conexión dentro de `MainActivity` (es donde vive) y esos arreglos no llegan solos a `state/` | Alta | Traslado línea a línea con marcas `// upstream:`; `MainActivity.kt` se queda en el árbol sin tocar hasta la Fase 4, así cada `git merge` muestra su diff y se porta a mano. Lista de comprobación en `RELEASING.md` |
| Conflictos en `app/build.gradle` (firma, versión, dependencias, applicationId) | Seguro | Se mantiene Groovy (no `.kts`) y los cambios se agrupan en bloques marcados; resolución documentada en `RELEASING.md` |
| Conflictos en `build.gradle` raíz por subir Kotlin (1.9.24 → 2.x, obligatorio para Compose actual) | Media | Un solo bloque `plugins`; si upstream sube también, se toma la versión mayor |
| Flujos de CI de upstream (`build_app.yml`, `test.yml`) borrados aquí y modificados allí | Media | Conflicto modificar/borrar trivial: se mantiene el borrado |
| `AndroidManifest.xml` (lanzador, label, nueva actividad) | Media | Cambios mínimos y agrupados |
| `values/strings.xml` | Baja | Todas las cadenas nuevas van en `values*/strings_ultimate.xml`; solo cambia `app_name` |
| Retirada de las Views en la Fase 4 | — | Produce conflictos modificar/borrar en `ui/`; se resuelven manteniendo el borrado tras portar el cambio |
| Historia de upstream con líneas de atribución | — | Se publica tal cual (decidido); el hook `pre-push` local la detecta en cada merge con upstream |

### 4.2 Igualdad de funciones

| Riesgo | Mitigación |
|---|---|
| Regresiones en la conexión al reescribir la orquestación (temporizadores 100/900/1400/4500 ms, reintentos 2500/5000 ms, WPA3→WPA2, puertos alternativos, keepalive 1 Hz, respuestas automáticas a peticiones) | Traslado literal y pruebas unitarias de la máquina de estados con un `GattClient` falso |
| `bindProcessToNetwork` es global: la miniatura, el reproductor y la descarga dependen de él | Mismo orden de vida que ahora; una sola instancia de `ApJoiner` en `AppGraph` |
| Reproducción: `VideoView` sobre proxy del AP de la cámara | Se conserva `VideoView` dentro de `AndroidView` (sin ExoPlayer, que añadiría otra pila de red) |
| Drones (Mavic 3, etc.) y modelos que no podemos probar | Se mantiene el mismo código; se marca «sin probar en hardware» en el CHANGELOG |
| Ganchos de prueba por Intent (`autoscan`, `wifi`, `offload`…) | Se reimplementan en `UltimateActivity` con los mismos nombres |
| La interfaz antigua no tenía funciones que pide la especificación (arrastrar para seleccionar, seleccionar día, pausar descargas, velocidad, resolución/fps en la miniatura) | Son añadidos; se hacen sin costuras (ver 3.4) |
| Resolución y fps en la miniatura: hoy solo se conocen en el visor (`resLabel`, `resolution` de `CameraFile`) | Están en `CameraFile`; se muestran si vienen en el manifiesto |

---

## 5. Decisiones tomadas (sujetas a revisión)

| # | Decisión | Motivo |
|---|---|---|
| D1 | Base `upstream/main` 0de3bfc. Rama principal `main`, como upstream | Merges directos |
| D2 | Se mantiene `app/build.gradle` en Groovy; la lógica de versión y firma de UltimateDeck se porta a Groovy | Menos conflictos que renombrar a `.kts` |
| D3 | Kotlin 2.x con el plugin de Compose, Compose BOM y Material 3 recientes; compileSdk se sube solo si el BOM lo exige | Compose actual no compila con Kotlin 1.9 |
| D4 | Paquetes nuevos `state/` y `compose/` dentro de `dev.konraditurbe.osmosis` | Cero conflictos y aislamiento para un posible PR a upstream |
| D5 | Una actividad Compose nueva como lanzador; las actividades antiguas siguen compiladas, sin lanzador, hasta la Fase 4 | Merges y respaldo durante la transición |
| D6 | Inyección manual (`AppGraph`), sin Hilt ni Koin | Menos dependencias, compatible con F‑Droid |
| D7 | Miniaturas con cargador propio; sin Coil, OkHttp ni Media3 | «Sin dependencias de red nuevas» |
| D8 | Descargas archivo a archivo para pausar/cancelar sin tocar el motor; la pausa actúa al terminar el archivo en curso | Motor intacto |
| D9 | Destino fijo `Movies|Pictures|Download/Osmosis` y duplicados siempre omitidos (se informa en Ajustes) | Es lo que hace el motor; los usuarios conservan su biblioteca |
| D10 | Cadenas nuevas en `strings_ultimate.xml` por idioma; es y en completas, de/uk/zh‑rCN con las nuevas en inglés hasta traducirlas | Conflictos mínimos |
| D11 | `applicationId` `com.qtekfun.ultimateosmo`; las compilaciones debug usan el sufijo `.debug` | Instalar debug junto a la release |
| D12 | Las instrucciones para asistentes no se versionan (se excluyen con `.git/info/exclude`); el archivo de instrucciones que pide la especificación queda fuera del repo | Reglas de publicación del propietario |
| D13 | Se borran `build_app.yml` y `test.yml` de upstream y se añaden `ci.yml`, `release.yml`, `dependabot.yml` al estilo UltimateDeck (rama `main`) | Especificación 5 bis |
| D14 | No se usa `verification-metadata.xml` al principio (Dependabot sin flujo de verificación) | Menos fricción; se puede añadir después |
| D15 | Compartir registros sigue usando el selector del sistema, sin destinatario fijo | Sin correo en el repo; ver duda P3 |

## 6. Dudas para el propietario

- ~~**P1.**~~ Resuelta: carpetas fijas como en Osmosis; lo ya guardado se omite (D9). **P1. Carpeta de destino y duplicados.** ¿Basta con lo fijo (D9) o quieres poder elegir carpeta y política de duplicados? Lo segundo exige una costura pequeña en `MediaDownloader` y `FrameCapture`.
- ~~**P2.**~~ Superada: la interfaz antigua se retiró (D32). **P2. Interfaz clásica.** ¿Quieres un acceso «interfaz clásica» en Ajustes mientras dura la migración, o la oculto del todo?
- ~~**P3.**~~ Resuelta: sin destinatario y con título neutro, «Compartir registros». **P3. Destinatario de los registros.** ¿Qué dirección pongo como destinatario al compartir registros, o se deja sin destinatario?
- ~~**P4.**~~ Resuelta: se prueba con la Osmo Pocket 4P. **P4. Hardware.** Solo podré probar con la Osmo Pocket 4P que tengas tú. ¿Hay alguna otra cámara o dron con la que puedas probar?
- ~~**P5.**~~ Hecho. **P5. Primer push.** El hook `pre-push` impide publicar la historia de upstream; tienes que hacer tú el primer `git push` de `main` (ver el mensaje del chat).
