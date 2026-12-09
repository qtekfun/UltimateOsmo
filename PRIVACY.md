# Privacy policy

*Español más abajo.*

UltimateOsmo talks only to your own DJI camera or drone. It has no servers, no accounts, no ads, no analytics and no telemetry, and it does not use Google Play Services or Firebase. It works with mobile data off.

## What data goes where

- **Bluetooth:** the app pairs with the camera and reads the name and password of the camera's own Wi‑Fi.
- **Wi‑Fi:** the phone joins the camera's Wi‑Fi (no internet) and downloads the files you choose over it.
- **On the device:** the cameras you paired, their Wi‑Fi passwords and your livestream settings are kept in the app's private storage. Backups are disabled. Downloaded files go to `Movies/Osmosis`, `Pictures/Osmosis` or `Download/Osmosis`.
- **Logs** are only written if you turn them on, stay on the device and are only shared if you share them.
- **Livestream (RTMP)** sends video from the camera to the server address you type in, over the Wi‑Fi network you give it.
- **GPS sync** sends the phone's location to the camera once per second while it is active, so the camera can tag your footage. It is not sent anywhere else.

## Permissions and why

| Permission | Why |
|---|---|
| Nearby devices (Bluetooth scan and connect) | To find and pair with the camera. |
| Location | Bluetooth scanning on Android 11 and older, and GPS sync. |
| Nearby Wi‑Fi devices, Wi‑Fi and network state | To join the camera's Wi‑Fi. |
| Network (`INTERNET`) | To reach the camera on its Wi‑Fi. On GrapheneOS the **Network** permission must stay on. |
| Notifications and foreground service | The notification shown while GPS sync is running. |

## Contact

Open an issue in the project repository.

---

## Política de privacidad (español)

UltimateOsmo solo habla con tu propia cámara o dron DJI. No tiene servidores, cuentas, anuncios, analítica ni telemetría, y no usa Google Play Services ni Firebase. Funciona con los datos móviles apagados.

- **Bluetooth:** empareja con la cámara y lee el nombre y la contraseña de su Wi‑Fi.
- **Wi‑Fi:** el móvil se une a la Wi‑Fi de la cámara (sin internet) y descarga por ella los archivos que elijas.
- **En el dispositivo:** las cámaras emparejadas, sus contraseñas Wi‑Fi y los ajustes de emisión se guardan en el almacenamiento privado de la app. Las copias de seguridad están desactivadas. Las descargas van a `Movies/Osmosis`, `Pictures/Osmosis` o `Download/Osmosis`.
- **Registros:** solo se escriben si los activas, se quedan en el dispositivo y solo salen si los compartes.
- **Emisión RTMP:** la cámara envía vídeo al servidor que escribas, por la red Wi‑Fi que indiques.
- **GPS sync:** mientras está activo envía la ubicación del móvil a la cámara una vez por segundo, para etiquetar las grabaciones. No se envía a ningún otro sitio.
- **Permiso Red de GrapheneOS:** tiene que estar concedido para llegar a la cámara.

Contacto: abre una incidencia en el repositorio del proyecto.
