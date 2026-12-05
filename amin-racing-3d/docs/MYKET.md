# Publishing on Myket — راهنمای انتشار در مایکت

Upload **`AminRacing3D-1.0.0-build<N>-myket-release.apk`**, never the direct build. The myket build
has no `REQUEST_INSTALL_PACKAGES` permission, does no in-app APK download, and has no links to
third-party download sites, as Myket's
[publishing rules](https://myket.ir/docs/en/publishing-rules/publishing/app-performance/) require.

## Before the first upload
1. **Release key.** Create your own key and add it as the repository secrets described in
   [UPDATER.md](UPDATER.md#signing-important). Then rebuild the release (Actions → AMIN RACING 3D → Run
   workflow, with the release tag).
   - Myket ties the app to the key of the first upload, so don't upload a build signed with the debug key.
   - Back up the key in two safe places.
2. **Real-device tests.** Go through [TEST-CHECKLIST.md](TEST-CHECKLIST.md), at least sections 0, 3
   (Myket build) and 4. Test section 2 if you advertise multiplayer.
3. **Store listing.** You will need:
   - the name «AMIN RACING 3D», category Racing, and a Persian description;
   - screenshots (landscape, from `docs/screenshots/`, or better from a real phone);
   - a 512×512 icon;
   - a privacy policy URL, because the game sends a random player id to the gift-code server.
   - Myket requires target SDK 34 or higher from Aban 1405; the game targets 35.

## Each new version
1. In `app/build.gradle.kts`, raise `versionCode` by 1 and raise `internalVersion`. Keep
   `versionName = "1.0.0"`.
2. Publish the GitHub release `amin-racing-v<internalVersion>`. CI attaches the three APKs.
3. Upload the **myket-release** APK in the Myket developer panel (`developer.myket.ir`) and wait for
   approval.
4. After approval, in `update/update-config.json` set `myket.versionCode` to the new number and push.
   - Players with the Myket build then see the dialog «نسخهٔ جدید در مایکت»; the button opens Myket's
     own update screen (`myket://check-update`, Myket 9.8.9 or newer) or the game page.
   - Until the next release republishes the manifest, you can also edit `update-manifest.json` on the
     `amin-racing-update` release by hand. Only change the `myket` block.
5. Myket's rules say the latest version must be the same on every market, so publish the GitHub and
   Myket builds of the same `versionCode`.

## Notes
- The Myket build and the direct build have the same package name. A phone can have only one of them
  installed, and they update each other only if they are signed with the same key.
- The game does not use Myket in-app billing. If you add purchases later, Myket's billing SDK is
  required.
- This guide is based on Myket's public documentation. **Myket compatibility has not been verified by
  an actual upload.**
