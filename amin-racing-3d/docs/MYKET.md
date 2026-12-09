# Publishing on Myket — راهنمای انتشار در مایکت

Upload **`AminRacing3D-1.0.0-build<N>-myket-release.apk`**, never the direct build. The myket build
has no `REQUEST_INSTALL_PACKAGES` permission, does no in-app APK download, and has no links to
third-party download sites, as Myket's
[publishing rules](https://myket.ir/docs/en/publishing-rules/publishing/app-performance/) require.

## Before the first upload
1. **Release key.** Add the secret `AMIN_KEYSTORE_PASSWORD` and let CI create the key, as described in
   [UPDATER.md](UPDATER.md#signing-important). Download a backup of the key.
   - The release on GitHub must say *"signed with release key"* in its build log. Don't upload a build
     signed with the debug key: Myket ties the app to the key of the first upload.
2. **Real-device tests.** Go through [TEST-CHECKLIST.md](TEST-CHECKLIST.md), at least sections 0, 3
   (Myket build) and 4. Test section 2 if you advertise multiplayer.
3. **Store listing material in this repository:**

| What | Where |
|---|---|
| Icon 512×512 | [`docs/store/icon-512.png`](store/icon-512.png) (rendered from the launcher icon by `tools/store-icon/make-icon.mjs`) |
| Screenshots (landscape 2280×1080) | `ci-output/amin-racing-3d/screens/`, for example `42-main-menu-v2.png`, `56-city-taxi-ride.png`, `60-city-night-rain.png`, `65-mp-free-roam-remote-car.png`, `69-mp-street-race-hud.png`, `75-garage-mythic-15-jamshid.png`. Screenshots taken on a real phone look better, because the emulator renders in software. |
| Privacy policy URL | `https://github.com/amingangmanatgh2-hash/gaming-hub/blob/arena/c01e8093-gaming-hub/amin-racing-3d/docs/PRIVACY.md` (this link stops working if the branch is ever deleted; merge it or copy the text to another page first) |
| Description (fa) | Use the "What's new" list in [CHANGELOG.md](../CHANGELOG.md) |

   - Name: «AMIN RACING 3D». Category: Games → Racing. Package: `com.amin.racing3d`.
   - Myket requires target SDK 34 or higher from Aban 1405; the game targets 35. Minimum Android
     version: 8.0.
   - Content: no ads, no in-app purchases, no personal data. Internet is used only for gift codes and the
     update check; multiplayer is local.

## Each new version
1. In `app/build.gradle.kts`, raise `versionCode` by 1 and raise `internalVersion`. Keep
   `versionName = "1.0.0"`.
2. Publish the GitHub release `amin-racing-v<internalVersion>`. CI attaches the three APKs.
3. Upload the **myket-release** APK in the Myket developer panel (`developer.myket.ir`) and wait for
   approval.
4. After approval, in `update/update-config.json` set `myket.versionCode` to the new number and push.
   - Players with the Myket build then see the dialog «نسخهٔ جدید در مایکت»; the button opens Myket's
     own update screen (`myket://check-update`, Myket 9.8.9 or newer) or the game page.
5. Myket's rules say the latest version must be the same on every market, so publish the GitHub and
   Myket builds of the same `versionCode`.

## Notes
- The Myket build and the direct build have the same package name. A phone can have only one of them
  installed, and they update each other only if they are signed with the same key.
- The game does not use Myket in-app billing.
- This guide is based on Myket's public documentation. **Myket compatibility has not been verified by
  an actual upload.**
