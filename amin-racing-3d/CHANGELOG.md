# Changelog — AMIN RACING 3D

Players always see version **1.0.0**. Builds are told apart by `versionCode`. Internal release
numbers appear only in git tags (`amin-racing-v<internal>`).

## Build 6 — internal 2.3.2 (`amin-racing-v2.3.2`)
- **Fix: the open city lost its ground after returning to the game.** When Android recreated the
  graphics context (app sent to the background, screen off, screenshot overlay…), the city kept using
  GL objects of the old context: streets, pavements and grass were not drawn (only the sky colour
  showed) and stray triangles appeared in the sky. The city is now rebuilt with the new context.
  The emulator run covers this (screenshots 77/78: before and after going to the home screen).

## Build 5 — internal 2.3.1 (`amin-racing-v2.3.1`)
- **Release signing without handling key files:** the owner adds one secret, `AMIN_KEYSTORE_PASSWORD`.
  CI creates an RSA-4096 key, stores it encrypted in a private draft release and signs every later
  release with it. See [docs/UPDATER.md](docs/UPDATER.md#signing-important).
- **Gift codes work as soon as the server is deployed.** The deploy writes the server URL into the
  live update manifest. Installed games read it, and the gift screen now asks the manifest when the URL
  is unknown, even with the update check turned off.
- The gift screen shows the player id (tap to copy), which the admin needs for codes issued to a single
  player.
- **Launcher icon fix:** the badge read "ED" instead of "3D".
- Store material: a 512×512 icon (`docs/store/icon-512.png`) and a privacy policy
  ([docs/PRIVACY.md](docs/PRIVACY.md)).
- A step-by-step guide for the owner: [docs/OWNER-GUIDE-FA.md](docs/OWNER-GUIDE-FA.md).

## Build 4 — internal 2.3.0 (`amin-racing-v2.3.0`)

### New
- **Online gift codes** (menu → 🎁 کد هدیه).
  - Codes are checked only on the server (Cloudflare Worker + D1); the APK contains no code list.
  - Persian RTL screen with a loading state, success animation, reward summary and redemption history.
  - Separate messages for: invalid, not started yet, expired, already redeemed, disabled, maximum
    uses reached, not for this player, too many attempts, and network error.
  - Redeeming is atomic and idempotent. Each reward is applied to the save exactly once, even after
    retries or a lost connection.
- **Reward types:** coins (fixed amount, or a safe *unlimited money* mode); unlocks (story missions,
  chapters, or all); mythic cars levels 1–15; vehicles (one, several, all, a category or random);
  upgrades (one category or all, to a level or max, permanent or timed); the custom upgrade builder;
  *EVERYTHING MAX*.
- **15 mythic cars** (Simorgh … Jamshid), each with its own 3D model and stats. You get them only from
  gift codes.
- **8 upgrade categories:** engine, acceleration, top speed, handling, brakes, suspension, tires
  and nitro.
- **Admin dashboard and backend** (`amin-racing-gift-codes/`):
  - log-in and an audit log;
  - create, edit, disable and delete codes; bulk generation of 10, 100 or 500 codes in the AR7K-X92P-MQ5L
    format; CSV/TXT export; bulk enable and disable;
  - statistics;
  - per code: start and end dates, maximum uses or unlimited, one per player, an optional player
    restriction, description and campaign.
- **Local multiplayer «چندنفره»**: 2–4 phones on the same Wi-Fi or a phone hotspot, without internet.
  - Rooms with a name, optional password and up to 4 players. Players find rooms automatically or join
    by IP.
  - Lobby with ready states, car choice, ping and kick.
  - Six host-selected modes in the open city: free roam, street race, time trial, drift, taxi and
    cruise.
  - The host runs the match and checks it. Remote cars are interpolated and show name tags and minimap
    dots. Standings, timer and results; coins are paid only on each player's own phone.
  - Disconnects are detected and the game reconnects when possible. When the host leaves, the match
    ends cleanly; there is no host migration.
  - See [docs/MULTIPLAYER.md](docs/MULTIPLAYER.md).
- **In-game updater** (GitHub build):
  - HTTPS manifest, real download progress and speed, cancel and resume;
  - SHA-256, package and signature checks; installs through the official Android installer;
  - optional and mandatory updates.
- **Myket build:** no APK download and no install permission. Updates go through Myket's own update
  dialog. See [docs/MYKET.md](docs/MYKET.md) and [docs/UPDATER.md](docs/UPDATER.md).
- **Public name and version:** «AMIN RACING 3D», version 1.0.0, everywhere. No visible 2.x labels.

### Changed / fixed
- Save schema 4, with a migration that keeps all existing progress. Coin arithmetic is safe from
  overflow.
- The HUD hides the score in taxi mode and in multiplayer.
- In the multiplayer pause menu, the car now parks and ignores tilt and auto-gas while the match keeps
  running.
- Players kicked from a room are blocked by address as well as by session token.

### Not verified yet
- Multiplayer has been tested only with real UDP on one machine and in the emulator with a scripted
  second player. It has **not** been tested on two or more physical phones.
- The gift-code backend passes its API tests locally but **is not deployed**, because the Cloudflare
  secrets are not set. Until it is deployed (the deploy workflow then writes its URL to
  `gift-api-url.txt`, and the next build and update manifest use it), the gift screen says the service
  is not set up yet.
- APKs are still signed with the public debug key (see [docs/UPDATER.md](docs/UPDATER.md#signing-important)).
- See [docs/TEST-CHECKLIST.md](docs/TEST-CHECKLIST.md).

## 2.1.0 — open-world city Golrokh and Taxi career
The open city with traffic lights, AI traffic and pedestrians; taxi career mode; city minimap and phone
map; drift rework; Low graphics preset; handbrake and steering wheel; HUD layout editor.

## 2.0.0
Four new cars, taxi jobs, walking in free roam, in-game phone (map, radio, camera), photo mode and a
redesigned main menu.

## 1.0.0
First release: endless highway racing with several environments, garage, upgrades, story mode and
Persian/English UI.
