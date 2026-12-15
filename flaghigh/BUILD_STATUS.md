# FlagHigh build status

Updated: 2026-12-14

## Implemented

- Functional FlagHigh web app and API with 12 locales, country/city map, participation scoring and cooldowns, leaderboards, teams, challenges, profiles, authentication, admin flows, schema/migrations, seed data, and project documentation.
- Locale-aware leaderboard labels and self-hosted font coverage for Latin, Persian/Arabic, Devanagari, Japanese, and Simplified Chinese. The app favicon and web manifest are in place.
- Persian and Arabic map labels now use the bundled `@mapbox/mapbox-gl-rtl-text` WASM shaping/BiDi routines. The map points include Arabic city names in addition to the existing Persian/English names; labels choose the available locale-specific name and fall back to English. `fa` and `ar` globe screenshots were recaptured and visually checked.
- A 12-language social video campaign with seven scenes per video, subtitles, scripts, captions, thumbnails, and a campaign report. The footer and scene dots were raised after reviewing the final frame layout. See [`docs/VIDEO_CAMPAIGN.md`](docs/VIDEO_CAMPAIGN.md).

## Verification

Latest checks after the RTL and geo-point changes:

- `npm run build` — passed.
- `npm run typecheck` — passed.
- `npm run lint` — passed (70 files, 0 errors, 0 warnings).
- `python3 FlagHigh_Promotion/scripts/tts.py --check` — passed (eSpeak-NG initialized at 22,050 Hz; all 12 requested voices available).
- `node FlagHigh_Promotion/scripts/render-frames.mjs` — passed for all 12 locales (7 frames each).
- `node FlagHigh_Promotion/scripts/build-videos.mjs` — passed for all 12 locales; durations 46.5–54.7 seconds, 1080×1920, seven scenes and seven narration clips per locale.
- Headless browser captures of `fa` and `ar` world maps visually verified the RTL place labels and localized city-name fields.

Previously completed gates: `npm test` (52/52), `node tests/e2e/run.mjs --no-screenshots` (36/36), and `tsc --noEmit` (0 errors). Re-run them after further code changes; the full `npm run check` has not been run in this continuation.

## Not ready / external dependencies

- **Production deployment is blocked** until Cloudflare account credentials and production configuration are supplied through the deployment environment. No secrets are stored in source files.
- No cloud TTS/video provider is configured. Current narration is local eSpeak-NG and intentionally documented as synthetic/robotic.
- Campaign CTA uses the placeholder `flaghigh.example.com`; replace it with the deployed production URL and regenerate frames/videos before release.
- Have native speakers review every localized voice track, pronunciation, subtitle, and on-screen copy before publishing.
