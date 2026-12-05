# Local multiplayer — «چندنفره»

Up to **4 phones** play together in the open city Golrokh over the **same Wi-Fi network or the host's
phone hotspot**. No internet is used and no server is involved. The code is in
`app/src/main/java/com/amin/racing3d/net/` (protocol, session, match) and
`ui/MultiplayerScreens.kt` (screens).

> **Test status:** the protocol has been tested with real UDP sockets (36 automated checks, see
> [Tests](#tests)). The app-side flow (room → lobby → match → results) runs in the CI emulator with a
> scripted second player connected over 127.0.0.1. **It has not been tested yet on two or more physical
> phones.** Use the device checklist in [TEST-CHECKLIST.md](TEST-CHECKLIST.md) before you announce
> the feature.

## How players connect

| Setup | What to do |
|---|---|
| Same Wi-Fi | Connect all phones to one router. The router does not need internet. |
| Hotspot | The host turns on the phone hotspot in Android Settings, and the other phones join it. Mobile data is not needed and the game uses none. The multiplayer screen has a button that opens the hotspot settings. |

The host taps **ساخت اتاق** (Create room) and the others tap **پیدا کردن اتاق‌ها** (Find rooms). If a
room does not appear, for example because the router blocks broadcasts or uses AP/client isolation,
players can tap **IP** and type the address shown in the host's lobby.

## Technology choice

| Option | Verdict |
|---|---|
| **UDP on the existing network (chosen)** | Works on every Android version from 8.0 up with any router or hotspot. Needs only normal permissions (INTERNET, ACCESS_WIFI_STATE, CHANGE_WIFI_MULTICAST_STATE), no location permission and no runtime prompt. Discovery uses subnet broadcast plus an active probe, and players can join by IP when broadcasts are filtered. |
| Wi-Fi Direct (P2P) | Needs the location permission (API < 33) or NEARBY_WIFI_DEVICES, a system pairing dialog on each connection, and group-owner negotiation. Behaviour differs a lot between vendors and while the phone is on another Wi-Fi network. Not chosen. |
| NSD / mDNS | Useful only for discovery, which broadcast plus the IP probe already cover. Vendor mDNS bugs make it less reliable than plain broadcast on hotspots. Not needed. |
| Google Nearby Connections | Requires Google Play Services, which many Myket users in Iran do not have, and a closed-source dependency. Not chosen. |
| LocalOnlyHotspot | Needs the location permission and location turned on (API 26–32). Its SSID and password are random, so they must be shown and typed on every phone, and on several devices it cuts the host's own Wi-Fi. A normal hotspot that the user turns on is simpler. Not chosen. |

## Architecture

- **Host-authoritative.** The host phone owns the room settings, the player list, the match clock,
  checkpoint and finish validation, score plausibility checks and the final ranking. Each client
  simulates only its own car and reports it.
- **Transport.** Every device uses a single UDP socket. The host uses port 47820 and falls back to
  47821–47823 if that port is busy. Room beacons go to port 47821.
  - Messages that must arrive are repeated until they are acknowledged or replaced by a newer one:
    join, lobby, start, results, kick, close.
  - Car states are sent 20 times a second in both directions. A lost packet is simply replaced by the
    next one, so packet loss causes no stalls.
- **Packets.** Each packet has the header `"AR"`, a version byte, a type byte and the room id. A packet
  is at most 1200 bytes, so it never fragments. The reader rejects packets that are too short or too
  long, have a wrong magic or version, belong to another room, or contain NaN or out-of-range values.
  A malformed packet is dropped and never ends a session (the test fuzzes 300 random packets).
- **Identity.** Each session gets a random 64-bit token. Every client packet carries the player id and
  a key derived from that token. If a client's address or port changes, its token reattaches it to the
  same slot, which lets it reconnect.
- **Password.** The client sends a SHA-256 hash of the room id and the password, never the password
  itself. The host compares the hashes in constant time.
- **Validation on the host.**
  - Positions must lie inside the world bounds and speeds must stay under 160 m/s.
  - Movement between two states must be physically possible; teleports are rejected.
  - Checkpoints count one at a time, and only when the car is really at the gate.
  - Score growth per second is capped for each mode.
  - Sequence numbers drop old or duplicated states.
- **Threads.** Each session runs a receive thread and a send/tick thread. UI events are posted to the
  main thread. The GL thread reads interpolated remote cars under a short lock, so nothing blocks
  rendering.
- **Interpolation.** Remote cars are drawn about 110 ms in the past. Between two snapshots their
  position, angle, speed and steering are interpolated. When packets are late, the car is
  extrapolated for at most 300 ms.
- **Disconnects.**
  - In the lobby, a client that is silent for more than 6 s is removed. During a match it is marked
    *lost* after 4 s and can come back.
  - A client shows *reconnecting* after 2.5 s without hearing from the host. After 12 s it returns to
    the menu with a message.
  - If the host leaves, every client gets a message and returns to the multiplayer menu.
  - **There is no host migration.**
- **Saves.** Nothing is ever written to another player's save. Each phone pays its own coins only if
  the match lasted at least 45 s with at least 2 players: 400, 250, 150 or 100 by rank, plus 100 for
  first place with 3 or more players. High scores and medals are not touched.

## Modes (all in the open city)

| Mode | Rules | Ranking |
|---|---|---|
| Free roam | Drive anywhere. Score is the distance driven. The host ends the session from the pause menu, or a time limit ends it. | Distance |
| Street race | Same start grid, checkpoints in order (4–10), car contact on (configurable). | Finish time, then progress |
| Time trial | Same course, cars pass through each other (ghosts). | Finish time |
| Drift | Drift points within the time limit (default 3 min). | Points |
| Taxi | Taxi fares within the time limit. | Fares earned |
| Cruise | Convoy: only distance driven within 40 m of another player counts. | Convoy distance |

- Races always have a time limit (10 min by default). They end when everyone has finished, or 45 s
  after the winner.
- The course and start grid are generated from the match seed, so every phone builds the same
  checkpoints without sending them.
- Host settings: room name, optional password, 2–4 players, mode, time limit, number of checkpoints,
  start location (4), car contact, city traffic (off, light, normal) and time of day.
- **Traffic is simulated separately on each phone and is not synced.** Traffic brakes for the other
  players' cars, but for serious races choose *Off*.

## Screens (Persian RTL, landscape)

- Multiplayer home: name, create a room, find rooms, connection guide, hotspot settings.
- Create room / room settings.
- Room browser: name, host, players/max, mode, status, lock and version warning, refresh, join by IP.
- Password prompt and connecting screen (errors and retry).
- Lobby: players with colour, car, ready state, ping, host crown and kick; own car picker; ready or start;
  room settings; the host's IP address; leave.
- In-match HUD:
  - countdown, mode and timer;
  - standings with rank, name, value and ping bars;
  - checkpoint arrow and distance;
  - name tags above the other cars;
  - the other players and the next checkpoints on the minimap;
  - *finished, waiting* and *connection lost* banners.
- In-match menu: the game keeps running. It offers standings, resume, end match (host), settings and
  leave or close room.
- Results: ranking, times or scores, and coins earned on this phone.
- Session ended: the reason (host left, connection lost, kicked, network error).

## Limitations

- Traffic and pedestrians are local to each phone (see above).
- When a player walks, the others see only the parked car; the walking driver is not synced.
- The phone menu (map, taxi shift) is disabled during a match because it would pause the simulation.
- A player who restarts the app gets a new identity and cannot rejoin a match that is already running;
  they can join the next one from the lobby.
- Clients report their own drift points and fares. The host caps how fast scores may grow, but a
  modified app could still report fake scores within that cap. This is acceptable for play among
  friends on a local network.

## Tests

```bash
bash tools/local-kc/setup.sh       # once: local Kotlin toolchain
bash tools/mp-test/run.sh          # host + 3 clients over real UDP on 127.0.0.1
```

The test covers 36 checks:

- discovery by IP probe and the beacon contents;
- wrong password, different version and full room;
- duplicate names;
- 300 malformed packets;
- ready and start;
- an identical course and unique slots on every device;
- countdown sync;
- driving with interpolation accuracy;
- teleport and fake-checkpoint rejection;
- results and back to the lobby;
- kick and the rejoin block;
- host leaving;
- host crashing (client timeout).

The CI emulator run (`tools/emulator-screenshots.sh`) opens a room in the real app and lets the
debug-only scripted player (`net/MpDebugBot.kt`) join over UDP. It then plays free roam and a street
race and captures screenshots 61–71.
