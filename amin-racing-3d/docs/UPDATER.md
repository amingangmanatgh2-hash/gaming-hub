# In-game updater

There are two builds (Gradle product flavors) made from the same code:

| Build | APK | How it updates |
|---|---|---|
| **direct** (GitHub) | `AminRacing3D-1.0.0-build<N>-direct-release.apk` | Downloads the new APK from the GitHub release inside the game, checks its SHA-256, and gives it to the Android installer. |
| **myket** | `AminRacing3D-1.0.0-build<N>-myket-release.apk` | Never downloads APKs. It opens Myket's own update dialog (`myket://check-update?id=com.amin.racing3d`) or the game's Myket page. This build has no `REQUEST_INSTALL_PACKAGES` permission, as Myket's publishing rules require. CI checks this. |

Both builds use the same `applicationId` (`com.amin.racing3d`), `versionName` **1.0.0** and a
`versionCode` that grows with every release. The updater compares only `versionCode`.

## Update manifest

The game reads this file over HTTPS only:

```
https://github.com/amingangmanatgh2-hash/gaming-hub/releases/download/amin-racing-update/update-manifest.json
```

You can override this URL at build time with `-PupdateManifestUrl=...`.

`amin-racing-update` is a fixed release that holds only the manifest. When a release tagged
`amin-racing-v*` is **published**, CI does the following:

1. It builds the direct debug and release APKs and the myket release APK, verifies their signatures,
   and checks that the myket build has no install permission.
2. It runs `tools/make-update-manifest.py`, which writes `update-manifest.json` with the APK URLs, sizes
   and SHA-256 hashes, plus the settings from `update/update-config.json`.
3. It attaches the APKs, `SHA256SUMS.txt` and the manifest to the release.
4. It copies the manifest to `amin-racing-update`. Installed games see the update from then on.

Draft releases and test builds never touch the update channel.

### `update/update-config.json` (edit before a release)

| Key | Meaning |
|---|---|
| `mandatory` | `true` means players must update; the dialog has no *Later* button. |
| `minSupportedVersionCode` | Builds below this number must update, even if `mandatory` is false. |
| `notes.fa` / `notes.en` | What's new, shown in the dialog. |
| `myket.versionCode` | The build that is **live on Myket**. Set it only after Myket approves the build. `0` means Myket players are not told about an update. |
| `myket.mandatory`, `myket.minSupportedVersionCode` | The same as above, for the Myket build. |
| `services.giftApi` | The gift-code Worker URL (`https://…workers.dev`). The game reads it from the manifest, so you can change the backend without a new APK. |

## Direct build: what the player sees

1. **Check.** The game checks while loading (this can be turned off) and when you tap *Settings → Updates
   → Check for updates now*. When offline, the check is skipped without an error dialog.
2. **Dialog.** The dialog shows the version, size and notes, with the buttons *Update* and *Later*.
   *Skip this version* hides an optional update until the next build.
3. **Download.** The download runs in the app's cache folder. It shows real progress, the speed and the
   bytes downloaded. *Cancel* stops it.
   - After a network error, *Retry* resumes the download with an HTTP `Range` request.
   - Redirects must stay on HTTPS.
4. **Verify.** The file's SHA-256 must match the manifest; otherwise the file is deleted and an error is
   shown. The APK's package name must be `com.amin.racing3d`, its versionCode must be newer, and its
   signing certificate must match the installed app.
5. **Install permission.** On Android 8+, if *Install unknown apps* is not allowed, the game explains
   why and opens that settings page. When the player comes back, the install continues.
6. **Install.** The game uses the official `PackageInstaller` session, so Android shows its normal
   confirmation. **There is no silent install.** Saves are kept because the package and signing key
   stay the same.

Every error has its own message: no network, server error, hash mismatch, wrong package, wrong
signature, not enough storage, install cancelled, install failed.

## Signing: important

Android installs an update only if it is signed with **the same key** as the installed app. All APKs
up to and including this release are signed with the **public debug key** in `signing/debug.keystore`
(certificate SHA-256 `54fd5511…6232755b9`) because no release key secret has been added to the
repository yet.

To switch to your own release key:

1. Create the key once and **back it up**. If you lose it, you can never update the game on Myket again.
   ```bash
   keytool -genkeypair -v -keystore amin-release.p12 -storetype PKCS12 -alias amin -keyalg RSA -keysize 4096 -validity 10000
   base64 -w0 amin-release.p12 > amin-release.b64
   ```
2. Add these repository secrets: `AMIN_KEYSTORE_BASE64`, `AMIN_KEYSTORE_PASSWORD`, `AMIN_KEY_ALIAS`
   (`amin`) and `AMIN_KEY_PASSWORD`.
3. **Players who installed a build signed with the debug key must uninstall it once.** Android refuses
   a different signer, and uninstalling deletes the save. Switch keys **before** the first Myket
   upload, and use the same key for every build after that.
