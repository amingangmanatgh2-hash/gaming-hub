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

Android installs an update only if it is signed with **the same key** as the installed app. Builds 1–4
were signed with the **public debug key** in `signing/debug.keystore` (certificate SHA-256
`54fd5511…6232755b9`).

### Release key: what the owner does
You only need to add **one** secret. CI creates and stores the key for you.

1. Add the repository secret **`AMIN_KEYSTORE_PASSWORD`** (CI also accepts the name `SEC`): a random
   password of 12 or more characters.
   Write it down somewhere safe.
2. The next **push build** of the branch does the following:
   - creates an RSA-4096 release key;
   - encrypts it with that password (AES-256, PBKDF2 600k);
   - stores it as `amin-release.p12.enc` in the **draft** release `amin-racing-signing-key`, which only
     repository writers can see;
   - downloads the stored copy again and checks it matches the key before using it.

   To start this push build yourself without a code change, open *Actions → AMIN RACING 3D → latest run →
   Re-run all jobs*.
3. Every later build, including release builds, restores the key from that draft and signs the release
   APKs with it. An existing key is never replaced.
4. **Make a backup.** Download `amin-release.p12.enc` from the draft release. Keep it, together with the
   password, in two safe places (for example Google Drive and a USB stick). Without both you can never
   update the game on Myket again. To decrypt it on a computer:
   ```bash
   openssl enc -d -aes-256-cbc -pbkdf2 -iter 600000 -in amin-release.p12.enc -out amin-release.p12
   ```
   openssl asks for the password exactly as stored in the secret. Java only accepts ASCII keystore
   passwords, so the password of `amin-release.p12` itself (alias `amin`) is derived from it:
   `printf %s 'YOUR-PASSWORD' | sha256sum | cut -c1-32`.
   Current key (since build 5): cert SHA-256 `4F:0A:BB:95:BF:8F:EE:B1:31:56:A7:BD:75:06:D1:BF:7B:52:DD:0A:67:B4:F6:C1:A6:E7:43:83:BE:9A:3B:D7`.
5. **Never publish** the draft `amin-racing-signing-key`, and never change the signing secret (`SEC` / `AMIN_KEYSTORE_PASSWORD`)
   after the key exists.

If you prefer to make the key yourself, create it with `keytool` and add these secrets instead:
`AMIN_KEYSTORE_BASE64` (base64 of the .p12), `AMIN_KEYSTORE_PASSWORD`, `AMIN_KEY_ALIAS` and
`AMIN_KEY_PASSWORD`. When `AMIN_KEYSTORE_BASE64` is set, it takes precedence.

**Switching keys once.** A phone that has a debug-signed build (1–4) installed cannot update to a
release-signed build. You must uninstall the game once and install the new APK, and this deletes the
save on that phone. Do this **before** the first Myket upload. Every build after that uses the same key.
