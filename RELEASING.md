# Releasing

## Versions

- The version lives in one place: `appVersion` in `gradle.properties`, as SemVer (`1.2.3`), or `1.2.3-rc.N` for a release candidate.
- The Android version code is derived from it, never set by hand: `(MAJOR*10000 + MINOR*100 + PATCH) * 100 + N`, with `N = 99` for a final release. So `0.1.0-rc.1` is `1001` and `0.1.0` is `1099`: a final version always sorts after its release candidates.
- The app starts at `0.1.0-rc.1`. Its id is `com.qtekfun.ultimateosmo`, so it installs next to Osmosis (`dev.konraditurbe.osmosis`) and does not update it. Debug builds are `com.qtekfun.ultimateosmo.debug`.

## Signing (one time, done by the owner)

Releases are signed with the project's own key, and the builds are reproducible: F-Droid can build the same source, check that its APK matches the one published here and then ship ours.

1. Create the key, and keep the file and passwords somewhere safe and **backed up**: if the key is lost, users would have to uninstall to update.
   ```sh
   keytool -genkeypair -v -keystore ultimateosmo-release.jks -alias ultimateosmo \
     -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Add these secrets to the GitHub repository (Settings → Secrets and variables → Actions):
   - `UO_KEYSTORE_BASE64`: `base64 -w0 ultimateosmo-release.jks`
   - `UO_KEYSTORE_PASSWORD`, `UO_KEY_ALIAS` (`ultimateosmo`), `UO_KEY_PASSWORD`
3. For F-Droid, the certificate fingerprint (`AllowedAPKSigningKeys`):
   ```sh
   keytool -list -v -keystore ultimateosmo-release.jks -alias ultimateosmo | grep SHA256
   ```

Gradle reads `UO_KEYSTORE_FILE` (the path of the decoded keystore), `UO_KEYSTORE_PASSWORD`, `UO_KEY_ALIAS` and `UO_KEY_PASSWORD`. Without them `./gradlew assembleRelease` builds an unsigned APK. Key files (`*.jks`, `*.keystore`, `keystore.properties`) are ignored by git and must never be committed.

## Making a release

1. Move the `[Unreleased]` notes in `CHANGELOG.md` under `## [X.Y.Z] - YYYY-MM-DD`.
2. Set `appVersion=X.Y.Z` in `gradle.properties`.
3. Commit (`chore: release X.Y.Z`), merge to `master`, then tag and push the tag:
   ```sh
   git tag vX.Y.Z && git push origin vX.Y.Z
   ```
4. The **Release** workflow checks that the tag matches `appVersion`, runs `./gradlew check`, builds the signed APK and publishes a GitHub Release with `UltimateOsmo-X.Y.Z.apk` and the notes of that version. Release candidates (`-rc.N`) are marked as pre-releases.

## What the pipelines check

| Workflow | When | What |
|---|---|---|
| **CI** (`ci.yml`) | Every PR and push to `master` | `./gradlew check` (lint and unit tests), the debug APK as an artifact, and `scripts/check-forbidden.sh`: no Play Services, Firebase, analytics or crash reporting in the dependencies or in the dex code. |
| **CI**, job `reproducible` | Same | `scripts/check-reproducible.sh`: builds the unsigned release twice, in two directories and without the build cache, and fails unless both APKs are identical. If they differ, both are uploaded so the differing entries can be inspected. |
| **Workflow security** (`zizmor.yml`) | PRs and pushes that touch `.github/` | zizmor: permissions, template injection, unpinned actions, cache poisoning, Dependabot cooldown. |
| **Release** (`release.yml`) | Tag `v*` | Tag matches `appVersion`, `check`, signed build without the Gradle cache, forbidden dependencies, `apksigner verify`, a `.sha256` file and a signed build provenance attestation, then the GitHub Release. |

Both scripts run locally as well. To check a downloaded release:

```sh
sha256sum -c UltimateOsmo-X.Y.Z.apk.sha256
gh attestation verify UltimateOsmo-X.Y.Z.apk -R qtekfun/UltimateOsmo
```

## Merging upstream (Osmosis)

```sh
git remote add upstream https://github.com/KonradIT/osmosis.git   # once
git fetch upstream
git switch -c merge/upstream-YYYYMMDD master
git merge upstream/main
```

Expected conflicts and how to solve them:

| File | Resolution |
|---|---|
| `app/build.gradle` | Keep our `applicationId`, the `appVersion` block, the `UO_*` signing and the Compose dependencies. Drop upstream's `versionCode`/`versionName` and `keystore.properties` signing. Take upstream's new dependencies and SDK levels. |
| `build.gradle` | Keep the higher Kotlin version and the Compose compiler plugin. |
| `.github/workflows/build_app.yml`, `test.yml` | Deleted here: keep them deleted. |
| `README.md` | Keep ours; check upstream's for new supported cameras. |
| `app/src/main/AndroidManifest.xml` | Keep our launcher activity; take upstream's new permissions or components. |
| `ui/MainActivity.kt`, `ui/MediaPreviewActivity.kt` and the other old views, `res/layout/*` | Deleted here (the Compose interface replaced them): port the change to `state/` or `compose/` as described below, then keep them deleted. |

The engine packages (`ble/`, `net/`, `duml/`, `dcf/`, `camera/`, `rsdk/`, `drone/`, `stream/`, `core/`) are not modified here, so they merge cleanly. Any seam added to them is listed in `docs/costuras.md`.

**Connection logic lives in upstream's `ui/MainActivity.kt`.** That file is deleted here, so a merge that touches it stops with a modify/delete conflict, which is the reminder. Our `state/` layer carries a copy of it, marked with `// upstream: MainActivity.<function>` comments. After every merge, review the diff of that file and port each change by hand:

```sh
git diff ORIG_HEAD..upstream/main -- app/src/main/java/dev/konraditurbe/osmosis/ui/MainActivity.kt
```

The upstream history contains commit messages with attribution trailers written by the original author. They are published as they are; the local `pre-push` hook reports them on each upstream merge.
