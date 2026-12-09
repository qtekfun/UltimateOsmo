# UltimateOsmo

Free Android client to download photos and videos from DJI Osmo cameras (and some DJI drones), with no DJI account, no internet and no DJI SDK. Part of the Ultimate family of apps.

UltimateOsmo is a fork of [Osmosis](https://github.com/KonradIT/osmosis) by Konrad Iturbe. It keeps Osmosis's camera engine (Bluetooth, DUML, Wi‑Fi and downloads) unchanged and replaces its interface with a new one in Jetpack Compose and Material 3.

*Español más abajo.*

## Status

Work in progress. The phases and the decisions taken are in [`docs/`](docs/). Supported cameras, protocol notes and known limits are those of Osmosis: see its [README](https://github.com/KonradIT/osmosis#readme) and [`MEDIA_PROTOCOL.md`](MEDIA_PROTOCOL.md).

## Building

```sh
./gradlew assembleDebug      # app/build/outputs/apk/debug/
./gradlew check              # unit tests and lint
```

JDK 21 is required. Releases are described in [`RELEASING.md`](RELEASING.md).

## Privacy

No accounts, no analytics, no ads, no Google Play Services. The app only talks to your camera over Bluetooth and the camera's own Wi‑Fi. See [`PRIVACY.md`](PRIVACY.md).

## Credits and license

- Camera engine, protocol research and the original app: **Osmosis**, © 2026 Konrad Iturbe, MIT license.
- New interface: UltimateOsmo contributors.

MIT license, see [`LICENSE.txt`](LICENSE.txt). The original copyright notice is kept.

---

## Español

Cliente libre para Android que descarga fotos y vídeos de las cámaras DJI Osmo (y de algunos drones DJI) sin cuenta de DJI, sin internet y sin el SDK de DJI. Forma parte de la familia de apps Ultimate.

Es un fork de [Osmosis](https://github.com/KonradIT/osmosis), de Konrad Iturbe: conserva su motor de comunicación con las cámaras y sustituye la interfaz por una nueva en Jetpack Compose y Material 3. Licencia MIT, con el aviso de copyright original.
