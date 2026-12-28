# ENGLISH ARENA

A Windows-first, native PySide6 classroom English practice application by Amin KarimPour. This feature set lives alongside the repository's existing Madar Connect projects; its files are isolated under `desktop/`, `worker/english-arena/`, `installer/`, and `tests/english_arena/`.

## Implemented

- Native Qt desktop shell, splash screen, compact navigation, dark navy/purple UI and local SQLite storage under `%APPDATA%/EnglishArena/arena.sqlite3` (or the platform user's data directory).
- Local class/student roster, group labels, search, duplicate prevention, CSV/TXT import, CSV export, editable names/groups, explicit Amin profile override, session history and teacher point history.
- 20 curated game modes with distinct answer formats: Spin & Speak, Read Aloud, Picture Description, Story Time, Speed Speaking, Word Master, Word Match, Synonym Hunter, Antonym Battle, Missing Letters, Word Scramble, Guess the Word, Grammar Battle, Sentence Builder, Error Hunter, Verb Challenge, Tense Master, Listening Challenge, Memory Match, and Dictation.
- Local answer checking, feedback, saved scores, learner-specific profile defaults, leaderboards and CSV summary export. Speaking/story responses receive an explicitly limited, evidence-based writing-practice rubric (development length, distinct-word ratio, sentence capitalization/punctuation, connectors); it does not claim semantic, grammar, or pronunciation assessment.
- Dashboard refinements: gradient hero, responsive learner/session/provider metrics, real saved-session score trend, quick-launch cards, and recent activity. Reading results show per-category bars, missing/substituted/extra words, configurable target WPM, and clear limits on transcript-derived fluency/pronunciation.
- Class-filtered roulette and game student selection (including disambiguated duplicate names across classes); leaderboard filters for Today, Last 7 days, All time, and class, all based on saved session timestamps and scores.
- Amin identity aliases with Unicode/Persian character normalization, exact alias matching, short-name fuzzy threshold, and manual teacher override. Easy Practice selects A1 defaults; assessment scores are not modified.
- AI Studio with editable offline templates and configurable Cloudflare Worker endpoint. Optional Qt microphone recording is user-started; captured audio is sent for transcription only after the teacher presses **Stop & transcribe**. Audio is stored temporarily and removed after a completed transcription. Transcript scoring explicitly disclaims phoneme-level pronunciation measurement.
- First-confirmed-exit visual Easter egg, two-second red screen, one-time persistent flag and controlled relaunch; later confirmations close normally.
- Separate Cloudflare Workers AI service, Windows build workflow, deployment workflow, release workflow, PyInstaller spec and Inno Setup script.

## Limitations (important)

This is a substantial first deliverable, not every item in the original master specification. The 20 games are playable, locally authored learning activities; speaking/story scoring is a limited visible text-indicator rubric, not semantic or language-proficiency evaluation. Read Aloud uses dynamic-programming word alignment, but fluency remains a proxy because the transcript pipeline does not preserve pause timestamps. Dictation/listening prompts are presented as teacher-read scripts, not pre-recorded audio. Picture Description presents a text-described scene; it does not include a curated image library. There is no group-vs-group tournament mode, daily/weekly leaderboard filter, detailed chart suite, durable group entity, or class-switch-aware game selector yet. The local GGUF catalog/downloader/runtime is **not implemented**; the UI labels local inference unverified rather than claiming it works. No sign/verification of the Windows installer has been performed in this Linux environment. Real Cloudflare model availability, audio limits, and inference schemas must be validated against the account's current Workers AI documentation and an authenticated deployment.

## Requirements and local development

- Python 3.11+ (the Windows workflow uses Python 3.12).
- Windows is the deployment target. Qt multimedia device support depends on the OS and available microphone hardware. On desktop Linux, install platform Qt multimedia plugins as needed.

```powershell
cd desktop
python -m venv .venv
.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt
python main.py
```

No account or internet is required for the local roster, game content, scoring, leaderboards, and reports. The database is deliberately outside the installation folder so application updates do not erase class data.

## Cloudflare Worker: online generation and transcription

The isolated Worker is in `worker/english-arena/`; the repository already contains a different Worker at `worker/`, so do not overwrite it. The ENGLISH ARENA Worker provides `/health`, `POST /api/generate`, `POST /api/transcribe`, and `POST /api/evaluate`. It applies JSON/type/level validation, request-size checks, best-effort per-isolate rate limiting, no-store responses, and avoids logging recordings.

```bash
cd worker/english-arena
npm ci
npm run dev
npm run typecheck
npm run deploy
```

Configure GitHub repository **Actions secrets** named exactly `CF_ACCOUNT_ID` and `CF_API_TOKEN`; the deployment workflow maps them to Wrangler's `CLOUDFLARE_ACCOUNT_ID` and `CLOUDFLARE_API_TOKEN` environment variables. Neither credential belongs in this app, a config file, or a release artifact. Worker deployment requires those secrets and has not been verified; no public Worker URL is asserted.

The desktop application setting **Cloud Worker URL** takes the public Worker endpoint (for example `https://<your-worker>.workers.dev`), not account credentials. Set the provider to Automatic, Cloud AI, Local AI, or Offline Content Only. The desktop sends only the user-requested generated-content inputs; for transcription, it sends the selected recording after explicit user action. Review Cloudflare's current model catalogue and account permissions before production use: Worker model identifiers are code configuration, not a guarantee of availability for a particular account/date.

## Amin Easy Practice

Recognized exact aliases include Amin/Amiin/Ameen/Amyn and supplied Persian variants, including Amin KarimPour. NFKC, Persian character variants, diacritics, punctuation and whitespace are normalized. Fuzzy matching is intentionally limited to short given names with a configurable threshold in `services/identity.py`; a name such as “Amir” is not treated as Amin. Teachers can explicitly toggle the practice profile per student. Profile selection affects defaults only; it never raises or fabricates assessment results.

## Tests

```bash
python -m unittest discover -s tests/english_arena -v
```

These tests exercise local identity matching, the 20 independent game validators, score evidence, SQLite persistence, duplicate prevention, CSV operations, and offline provider behavior. They do not test physical microphone hardware, real Cloudflare AI, a Windows installer, or deployed Worker credentials. The Windows Actions workflow runs the same unit suite before packaging.

Existing repository tests remain separate and can be run at the root with `npm test`.

## Windows installer and release

On Windows with Python 3.12 and Inno Setup 6:

```powershell
python -m pip install -r desktop/requirements.txt
python -m unittest discover -s tests/english_arena -v
python -m PyInstaller --clean --noconfirm desktop/EnglishArena.spec
& 'C:\Program Files (x86)\Inno Setup 6\ISCC.exe' installer\setup.iss
```

The installer is generated as `dist/installer/ENGLISH-ARENA-Setup.exe`. `.github/workflows/build-windows.yml` uploads it as the `ENGLISH-ARENA-Setup` Actions artifact for 14 days and performs a Windows packaged-app smoke test across the navigation and game screens. `.github/workflows/release.yml` builds and attaches the installer to a pushed `v*.*.*` tag. Check GitHub Actions/Release for the latest run result; the Windows smoke test verifies startup and UI construction, not every hardware-specific audio/device behavior.

Inno Setup installs the self-contained PyInstaller executable, creates Start Menu and optional desktop shortcuts, and supports normal uninstall. SQLite data stays in the user's data directory. This installer has no code-signing certificate configured; Windows SmartScreen may warn.

## Troubleshooting

- **Cloud AI unavailable:** check Worker deployment, `/health`, Worker URL, binding and account access; switch to Offline Content Only for local play.
- **No microphone:** check Windows privacy settings and the OS-selected input device. Recording is optional; the transcript field can be edited manually.
- **Transcription fails:** confirm the deployed Worker supports the configured Whisper binding/model and that recording size is under 8 MB.
- **Qt startup / multimedia error:** reinstall pinned requirements in a clean venv and verify the platform has a working audio device/plugin.
- **Installer data:** uninstalling the app intentionally does not clear the user's SQLite data folder.
