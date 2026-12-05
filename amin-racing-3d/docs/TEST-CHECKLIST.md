# Physical-device test checklist — AMIN RACING 3D 1.0.0 (build 4)

Automated tests and the CI emulator do **not** replace these checks. Tick each line on real phones
before you publish on Myket. Use at least two different Android phones, ideally different brands and
Android versions (for example Android 9 and Android 14).

Write down for each run: phone model, Android version, build (direct or myket) and the result.

## 0. Install and identity
- [ ] Install `AminRacing3D-1.0.0-build4-direct-release.apk` over the previous GitHub version (2.1.0). It installs as an update, and coins, cars, upgrades and story progress are still there.
- [ ] The About / Settings page, the loading screen and the update dialog show **AMIN RACING 3D** and **1.0.0**. No “2.x” label appears anywhere.
- [ ] Android Settings → Apps → AMIN RACING 3D shows version 1.0.0.
- [ ] The game starts in landscape and rotates automatically between the two landscape directions.

## 1. Gift codes (needs the deployed Worker; see `amin-racing-gift-codes/README.md`)
- [ ] The menu shows the 🎁 tile and the gift-code screen opens. The layout is RTL in Persian and LTR in English.
- [ ] A valid code shows a loading indicator, then the success animation and a reward summary. The coins, car or upgrade is actually in the save, so check the garage.
- [ ] Each error shows the right message:
  - [ ] invalid code
  - [ ] expired code
  - [ ] a code you already redeemed
  - [ ] disabled code
  - [ ] maximum uses reached
  - [ ] code for another player
- [ ] With flight mode on, you get a network-error message and nothing is applied.
- [ ] Double-tap Redeem or lose the network during the request, then retry. The reward is applied only once (idempotency).
- [ ] The history lists redeemed codes. After reinstalling, the history and the player identity are kept as long as app data is kept.
- [ ] *EVERYTHING MAX*, unlimited money, mythic levels 1–15 (open each model in the garage), all cars, upgrades and the custom upgrade builder with a time limit (the temporary upgrade expires).
- [ ] The admin dashboard (`<worker>/admin`): log in, create, edit, disable, delete, bulk generate 10, 100 or 500 codes, CSV/TXT export, stats and the audit log.

## 2. Local multiplayer (2–4 phones)
Network setups to test:
- (a) same Wi-Fi router without internet;
- (b) host phone hotspot, mobile data **off**;
- (c) a router with AP isolation, if you have one. There, discovery is expected to fail; use the hotspot.

- [ ] The host creates a room. The others see it in **Find rooms** within about 3 s, with the right name, host, players/max, mode and status.
- [ ] Join by IP works: type the IP shown in the host's lobby.
- [ ] A password-protected room rejects a wrong password and accepts the right one.
- [ ] A full room is rejected. A room that is already playing shows “playing” and can't be joined.
- [ ] Lobby:
  - [ ] ready and unready;
  - [ ] the host can't start until everyone is ready;
  - [ ] a car change shows up for the others;
  - [ ] ping values are plausible (under 50 ms on a good LAN);
  - [ ] kick works and the kicked phone can't rejoin;
  - [ ] room settings changed by the host show up for everyone.
- [ ] Each mode, at least once:
  - [ ] free roam
  - [ ] street race
  - [ ] time trial (cars pass through each other)
  - [ ] drift
  - [ ] taxi
  - [ ] cruise
- [ ] In every mode: same start, countdown in sync (±0.2 s), the others' cars move smoothly with the right car model and colour, name tags, minimap dots and the standings and timer update.
- [ ] Race: checkpoints in order, finish banner, the race ends when everyone has finished or 45 s after the winner, and the results are the same on every phone.
- [ ] Contact on: cars push each other and nobody gets stuck. Contact off: cars pass through each other.
- [ ] Coins are paid only on each player's own phone, and only for matches over 45 s. Other players' saves are unchanged.
- [ ] Walk 50 m away from the router or hotspot. The banner shows “connection lost… retrying”, and play recovers when you come back within 12 s.
- [ ] Turn Wi-Fi off on a client. It returns to the menu with a message after about 12 s, and the others see it as “lost”.
- [ ] The host closes the room or force-stops the app. Every client gets a message and returns to the multiplayer menu (no host migration).
- [ ] Press Home during a match, then come back. The match is still running and the client is still connected.
- [ ] Four phones together: frame rate and battery are acceptable for 10 minutes.
- [ ] Hotspot settings button: it opens the hotspot or wireless settings page, or shows the fallback message.

## 3. In-game updater
**Direct (GitHub) build**
- [ ] With a newer build in the manifest, the loading screen or menu shows the update dialog with the notes, size and version.
- [ ] Download:
  - [ ] the percentage, speed and size are real;
  - [ ] Cancel works;
  - [ ] cutting the network and retrying resumes the download.
- [ ] The SHA-256 check passes. A corrupted file (wrong hash in a test manifest) is rejected with a message.
- [ ] If the unknown-sources permission is missing, the explanation is shown, the system settings page opens, and returning continues the install.
- [ ] The system installer opens. After updating, progress is kept.
- [ ] You can skip an optional update. A mandatory update (`minSupportedVersionCode` above the installed build) explains why and can't be skipped.
- [ ] Offline at start: no error dialog, and the game starts normally.

**Myket build**
- [ ] It has no direct APK download. “Update” opens Myket via `myket://check-update` or the Myket page, and without Myket installed it shows a message.

## 4. Regression
- [ ] Highway modes, story missions, garage, paint and customization, drift, taxi, open city, phone, photo mode and settings all still work.
- [ ] There are no crashes in 30 minutes of mixed play. If one happens, capture logcat.
