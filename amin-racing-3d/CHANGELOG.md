# Changelog — AMIN RACING 3D

Players always see version **1.0.0**. Builds are told apart by `versionCode`. Internal release
numbers appear only in git tags (`amin-racing-v<internal>`).

## Build 14 — internal 3.3.0 (`amin-racing-v3.3.0`)

### 📸 Speed cameras in Free Roam
- Eight speed cameras stand on the long straights of the city: the ring highway, Central Avenue
  and two inner streets. Each is a kerbside pole with a yellow camera on an arm over the road and a
  blue camera sign.
- Drive past one and it flashes: the screen blinks white, a shutter sound plays and the HUD shows your
  speed. From 60 km/h every pass pays coins ((km/h − 60) ÷ 2), and beating your own record at
  that camera by at least 5 km/h pays +100 more. Records are saved per camera.
- Cameras show as orange dots on the minimap and as 📸 badges on the phone map.
- Single-player Free Roam only (not in multiplayer, taxi or City Run).

### Tools
- `model-preview` can render street props too (`prop.speedCamera`, any no-arg `Models` mesh).
- Emulator shots 93–95: a camera flash on the avenue and the phone map with the cameras.

## Build 13 — internal 3.2.0 (`amin-racing-v3.2.0`)

### 🚗 New lights
- **LED daytime running lights** under the headlamps of the sports car, SUV, supercar, sport sedan,
  pickup, police car, hot hatch, electric GT and drift coupe — always lit, so they glow by day too.
- **Full-width LED tail bar** joining the tail lamps on the sports car, SUV, sport sedan, hot hatch
  and electric GT. It is lit with the tail lights and brightens when braking.
- Both are seated with the same ray probes as the number plates, so they follow every nose and tail.

### 📯 Multiplayer: hear the other players' horns
- When another player honks you hear it (a lower two-tone than your own), louder the closer they
  are, up to ~150 m, and a 📯 appears on their name tag. Works online and on Wi-Fi.

### 🏙️ City
- Only real high-rises (over ~48 m) are glass or office towers now; mid-rise towers mix in
  apartments with balconies and brick, so downtown is less uniform.

## Build 12 — internal 3.1.0 (`amin-racing-v3.1.0`)

### 🏙️ City: five kinds of buildings
- Buildings no longer share one window pattern. Every building gets one of five facades (chosen by
  its height and position, the same every time): **glass curtain wall** (tinted blue / bronze /
  green towers), **office ribbon windows**, **brick** with white frames and stone sills,
  **apartments with balconies and A/C units**, and the classic punched windows.
- Floors now count from the street up, so no ground floor is cut in half any more.
- One texture array, so this costs no extra draw calls.

### 🚗 Cars
- Every base car (and traffic sedans / taxis) now has **number plates** front and rear, in the
  Iranian layout — yellow on taxis. They are placed automatically on each car's bumper with ray
  probes, so they sit flush and never cover a lamp. (The race car has none, as on a real race car.)
- Shark-fin roof antenna on the modern cars, a **third brake light** at the top of the rear window
  on the sports car, sport sedan, SUV, hot hatch and electric GT.

### 💬 Multiplayer
- Quick-chat messages now pop up as a **speech bubble above the sender's car** for 4 s during
  the match (as well as the message at the top of the screen).
- Shorter quick-chat labels, so none of them is cut off on small phones any more.

### Tools
- CI: the emulator job may run 60 min (the v3 screenshot tour grew past 45 min).

## Build 11 — internal 3.0.0 (`amin-racing-v3.0.0`)

### 🌐 Online multiplayer — play with anyone over the internet
- **New:** Multiplayer → **Online**. Works on Wi-Fi or mobile data, from anywhere. The game's
  Cloudflare server (the same one as gift codes and accounts) hosts the rooms with Durable Objects
  and relays the packets; the match itself runs on the host's phone exactly like the Wi-Fi mode,
  so every mode (free roam, cruise, race, time trial, drift, taxi) works online too.
- **Quick match** joins a waiting public room (or opens one for you if nobody is waiting).
- **Online rooms** list with live player counts (refreshes every 6 s), **join with a 6-letter
  code**, **create an online room** — public (listed) or private (code only), optional password.
  The lobby shows the room code with **Share** (Telegram / WhatsApp / SMS …) and **Copy** buttons.
- Short internet drops are survived: both sides reconnect automatically for ~12 s; the host's
  room waits 15 s for the host to come back. Kicked players stay out of that room. Different game
  versions are refused with a clear message; a full or busy server shows a "try again later"
  message instead of hanging.
- Low data use: 15 state updates per second online (about 1 MB per 5 minutes).
- Players need no account for online play; the phone registers anonymously with the server on
  first use (same id the gift codes use). Banned accounts cannot play online.
- **Quick chat** (online and Wi-Fi): eight predefined messages ("Hi!", "Let's go!", "Good game",
  "One more?" …) in the lobby and the in-match pause menu. Rate limited to one message per 1.2 s.
- The local Wi-Fi / hotspot mode is unchanged and still needs no internet.

### Menus
- New look for every screen: a new header (round back button, title with an accent bar and a
  gradient line), glass panels, softer buttons.
- Main menu: an animated **Online** card leads the mode strip, a live "N online" counter (shown on
  phones that have already used an online feature), redesigned mode cards with large watermark
  icons and accent strips, and your account name on the profile card.
- Multiplayer home rebuilt in two halves: **Online** (quick match, rooms, join code, create) and
  **Local** (create / find, network status); the hotspot guide moved to its own page.

### City and graphics
- Every city building now has a real roof: a parapet in the facade colour, a gravel deck and
  rooftop clutter — air-conditioning units, stair huts, the white and blue water tanks of Tehran
  roofs and satellite dishes. Towers over ~58 m get a crown with a mast and red aviation lights.
- Shop streets got shop fronts: lit display windows (they glow at night) and coloured awnings.
- Downtown sidewalks are lined with street trees, shop streets with flower planters, and the
  avenue has bus shelters with lit advert boards. (Added on top of the old layout: streets,
  buildings, missions and checkpoints are where they were.)
- Roadside buildings on the race tracks have roofs too.
- Water now moves (animated ripples on the river and the sea), building facades have contact
  shadows at street level, the sky has a horizon haze and warm light around a low sun, and the
  High / Ultra presets add a light bloom around bright lights, windows and the sun.

### Tests
- `tools/mp-test/run.sh` (real UDP loopback): 39 checks incl. quick chat and its flood limit.
- `tools/mp-test/run-online.sh` (game client ↔ local Worker + Durable Objects): 33 checks.
- `amin-racing-gift-codes/test/mp.test.mjs` (server rooms, relay, auth, kicks, reconnects): 39
  checks, run in CI before every deploy.

## Server update (no new APK needed) — reset a forgotten vault password

- Admin panel → 🔐 Vault → "I forgot the second password": type the panel login password again
  plus the word RESET, and a fresh vault is created with a new second password.
- The second password cannot be recovered by anyone, so e-mails locked with the old one are
  archived rather than deleted (migration `0003_vault_reset.sql`, settings `vault_old`). Each
  player's e-mail is sealed again automatically the next time they sign in with their e-mail,
  ask for a verification code or reset their password. Player logins, password resets and saves
  are not affected.
- Rate limited (5 tries / 15 min) and written to the audit log (never the password). A wrong
  password shows an error and does not log you out. Covered by `test/vault-reset.test.mjs`
  (18 checks) in CI, plus a browser test of the panel.

## Build 10 — internal 2.7.0 (`amin-racing-v2.7.0`)

### Car redesign
- **New cabins on every car.** The window area used to be a flat glass box with a roof plate and
  thin sticks for pillars. Now it is one smooth surface from the belt line over the roof: curved
  windshield and rear glass that blend into the roof, side glass that leans in, a crowned roof,
  black belt trim (chrome on the classic, muscle car and Peykan), painted A/C pillars, a black
  B pillar on four-door cars, and wipers parked under the windshield. The supercar and the
  Electric GT have a black "floating" roof.
- **Iranian cars rebuilt so each one is recognisable:**
  - **206:** short rounded hatch with a fast windshield, a roof that falls to a raked hatch and a
    thick C pillar. Cat-eye headlights sweep back up the front wings, with a slim upper grille, a
    wide lower mouth with fog lamps, tall tail lamps that wrap round the corners, a roof lip and a
    rear wiper.
  - **Pride:** boxy notchback with upright glass, rectangular lamps with amber corners, a slatted
    black grille, full-width black bumpers and rain gutters.
  - **Peykan:** long flat 60s saloon with slim pillars and big glass. Chrome grille with twin
    lamps, chrome bumpers with overriders, chrome window line, side spear and boot finisher, and
    vent-window frames.
  - **Samand:** rounded saloon with a long sloping rear glass onto the high boot, swept headlights,
    an oval chrome grille and wrap-round tail lamps joined by a smoked band.
  - **Pars:** crisp wedge with a slim full-width lamp band and grille, a continuous red tail band
    and a boot lip.
  - **Zamyad:** cab with its own small back window, chrome-ringed round lamps, a slatted chrome
    grille, amber indicators, a ribbed bed floor and painted bed rails.
- **Every car** now has door shut lines and handles, two-door or four-door to match the body.
  Lamps have dark bezels and reflector bowls.
- **Hot hatch:** the hatch is raked instead of upright, so it no longer looks like an estate.
- Wheel positions, light glows, exhausts, spoiler mounts and handling are unchanged. Saves and
  bought cars are untouched.

## Server update (no new APK needed) — e-mail codes through Gmail

- Brevo needs a phone number and a company from a supported country, which does not work from Iran.
  The server can now send verification and password-reset codes through an ordinary **Gmail**
  account with a Google app password (free, about 500 a day). It speaks SMTP itself, so there is
  no third-party service in between.
- Two secrets turn it on: `GMAIL_ADDRESS` and `GMAIL_APP_PASSWORD`. The admin panel has a
  "send test e-mail" button (Game settings tab) that shows the exact error if the password is
  wrong.
- The game already has the verify and forgot-password screens; they start working as soon as
  e-mail is on.
- Tested end-to-end against a fake SMTP server: 24 checks (test mail, verification code,
  reset code → new password, one-time codes, unknown address gets no mail, wrong app password
  reported). It also runs in CI on every server change.

## Build 9 — internal 2.6.0 (`amin-racing-v2.6.0`)

### Main menu
- Nothing overlaps any more on phones that are only ~360 dp tall: the six shortcuts (garage, story,
  progress, gift code, multiplayer, account) are compact tiles in two rows of three, the mode cards
  at the bottom are shorter, and the version moved into the header of the mode strip.
- The "3D" logo is a pink→purple chip that stays readable on any background.

### Settings
- New layout: a tab rail (General · Graphics · Sound · Updates & about) with each group in its own
  card with an icon. On narrow screens the tabs sit on top. The last tab you opened is remembered.
- The settings, controls, account and gift-code pages darken the 3D scene behind them much more,
  so the text is easy to read. Same for mode select and the scoreboard.
- "Reset progress" is in its own red card with the warning shown up front.
- The credits line no longer claims the game is "fully offline" (accounts and gift codes use the
  internet).

### Mode select
- No more duplicated "choose mode" title; the garage scene no longer shows through the cards.

### Admin panel — the vault (گاوصندوق)
- Redesigned: a lock that opens and closes, the state in words, a live auto-lock countdown with
  "+15 minutes" and "lock now", and counts of accounts with and without stored contact info.
- Wrong second password: a clear red message right under the field (and a hint that it is the
  *second* password, not the panel login), instead of a toast that disappeared.
- Unlock pops up right on the player page; the e-mail and phone appear in place.
- Stays open for its 15 minutes across a page refresh or a mobile tab reload. The unwrapped key is
  kept as a non-extractable browser key, so even page scripts cannot read it out. Logging out locks
  it at once.
- Changing the second password now asks for the current one.
- Accounts created **before** the vault existed had no stored e-mail, so they always showed
  "not stored". Now the e-mail is sealed into the vault the first time the player proves it:
  logging in with the e-mail and the correct password, a password reset, or a verification request.
  It never overwrites existing data. A username login cannot do this, because the server never
  sees the e-mail then.
- Tested: 75 server checks (10 new for the back-fill) and a 21-step browser test (setup, wrong
  password, refresh, pop-up unlock, change password, logout) on phone and desktop sizes.

## Build 8 — internal 2.5.0 (`amin-racing-v2.5.0`)

### New mode: City Run (مسابقهٔ شهری)
- Checkpoints across the open city of Golrokh, in order, against the clock. The arrow at the top,
  the dots on the road, the light column and the phone map show the way, and the next checkpoint
  is pinned on the map too.
- Every quick-play run gets a new course of 5 checkpoints (about 1.6–2.5 km). The clock is
  105 seconds per km plus 15 seconds. Gold needs 30 % of the time left at the finish, silver 15 %,
  bronze just finishing. Running out of time is a fail.
- Tested with `tools/cityrun-sim`: a simple bot that follows the route, in traffic, finished
  24 of 24 courses (63–96 s per km). An idle run times out as a fail (`tools/world-sim`).
- The taxi shift cannot start during a City Run (both use the route planner), and the pause menu
  offers "restart" instead of "end drive".

### Story in the city
- **Mission 1 "First Step"** is now a City Run: Reza marks four places in Golrokh (parts shop, paint
  shop, tyre shop, café). Leila explains the arrow and the road dots.
- **Mission 9** is a City Run at night in heavy rain: six checkpoints set by Shahin's crew, with a
  tighter clock. The dialogue was rewritten to match.
- Story courses are fixed (the same course on every retry), quick-play courses are random.

### People
- Three body types instead of one cloned person: a young man in an open jacket, a woman in a
  headscarf and manteau, and an older man with a grey beard and a flat cap.
- Rounded shoulders and chest, eyes with irises, eyebrows, mouth, chin. Gang bosses are the older
  type. Pedestrians and taxi passengers mix all three.

### Polish
- **City navigation (taxi and City Run):** routes now start from the junction ahead of the car.
  Before, the arrow often said "turn around" right after a junction. A U-turn is only suggested
  when the target is behind the car and turning back is really shorter (tested on 400 random
  street positions). The route-following bot got faster too: 65 s/km median instead of 70.
- Garage: the headlights show a small lamp core instead of a big white blob.
- Taxi coins: removed a term that counted drift points (drifting is off in the taxi job).
- `tools/model-preview` renders the Iranian and mythic cars and the body types without a GPU.

## Build 7 — internal 2.4.0 (`amin-racing-v2.4.0`)

### Fixes
- **Crash in the race with Jamshid (mythic car 15) fixed.** The exhaust table had no row for the
  mythic and Iranian cars; exhaust points now come from each car's own model.
- Admin panel: the notification no longer covers the player-detail buttons.

### Accounts (progress survives big updates)
- Register with **username, name, email and password** (menu → 👤 حساب). The save is uploaded to the
  server and restored on a new phone or after reinstalling. When the phone and the server both have
  progress, the player chooses which one to keep.
- Change password, change name, sign out, and "forgot password" by email.
- **Email codes** use Brevo's free plan. They work after the owner adds `BREVO_API_KEY` and
  `MAIL_FROM`; until then the server answers that email is disabled. **SMS is not free**, so the phone
  number is stored but not verified.
- Banned players see the ban reason in the game.

### Admin panel (gift server v2)
- **Full player list** with search by name, username, id or exact email address. Per player: coins,
  cars, ban and unban with a reason, password reset, sign out on every device, inbox gifts and
  messages, progress reset and save reload.
- **Private data behind a second password (the vault).** Email and phone are encrypted on the server
  with a key that only the vault password opens, in the browser. Passwords are stored as one-way
  hashes: they can be reset, not read.
- **Fancier gift codes:** mystery boxes, messages, time-limited upgrades, broadcast gifts to everyone.
- Game settings: announcements, maintenance mode, minimum version.

### Cars
- **Six Iranian cars:** 206 Sport, Pride 131, Peykan Javanan, Samand Soren, Pars ELX, Zamyad pickup.
- More realistic names for the older cars, for example Mitra Z-Coupe 2.0, Bison V8 Stallion,
  Atlas X5 Turbo, Veloce SF-90, Sakura S15 Drift and Hamshahri City Taxi. Long names shrink to fit
  in the garage.

### Story with real dialogue
- Every mission has a scene **before and after** it, with a narrator, character portraits with moods,
  and **choices** that change later lines. Choices are remembered.

### Street fights
- On foot in free roam and taxi mode, Night Crown thugs come after you. **Punch** (nitro button, a
  3-hit combo) and **kick** (handbrake button), with a soft aim at the nearest thug. Health bars for
  you and the nearest thug; each knockout pays 120 coins, and a boss can appear after 5 knockouts.
  Thugs appear in view, with a clear walk to you, and step around building corners. Get back in the
  car and they run.

### New modes
- **Speed Trap:** speed cameras along the highway score your speed as you pass under them. Over
  250 km/h scores ×1.5. 100 seconds.
- **Coin Rush:** dense rows of coins, each worth half a second on the clock. The clock speeds up the
  longer you last, and one crash ends the run.
- Medal targets for both were measured with the world simulator (`tools/world-sim`).

### Looks
- Lit city windows at night now vary: some are dark, and the rest have warm, neutral or TV-blue light
  at different brightness.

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
