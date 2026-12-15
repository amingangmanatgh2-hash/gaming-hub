# FlagHigh video campaign

The campaign is a set of 12 localized vertical promos, one per supported locale: Persian (`fa`), English (`en`), Arabic (`ar`), Spanish (`es`), French (`fr`), German (`de`), Portuguese (`pt`), Turkish (`tr`), Hindi (`hi`), Chinese (`zh`), Japanese (`ja`), and Russian (`ru`). Each is 1080×1920 (9:16), H.264/AAC MP4, with a matching subtitle file, narration script, caption/hashtags, and thumbnail.

## Build

From `flaghigh/`, with the development app running at `http://127.0.0.1:5173`:

```sh
node FlagHigh_Promotion/scripts/capture.mjs [--langs fa,en]
node FlagHigh_Promotion/scripts/render-frames.mjs [--langs fa,en]
node FlagHigh_Promotion/scripts/build-videos.mjs [--langs fa,en] [--keep-temp]
```

The optional `--langs` accepts a comma-separated subset of the 12 locales. Capture screenshots after changing the app or its demo data. `render-frames.mjs` builds seven 9:16 frames per locale from real app screenshots and localized campaign copy. `build-videos.mjs` synthesizes narration, mixes it with an original low-level two-tone pad, applies fades/limiting, adds crossfades between stills, and writes the final files. The scripts use `.tools/bin/ffmpeg` when present and the headless Chromium bundle in `.tools/` for screenshot/frame rendering.

## Output layout

- `FlagHigh_Promotion/<locale>/video.mp4` — final vertical video.
- `FlagHigh_Promotion/<locale>/subtitles.srt` — timed captions.
- `FlagHigh_Promotion/<locale>/script.txt` — localized spoken copy.
- `FlagHigh_Promotion/<locale>/caption.txt` — social caption and hashtags.
- `FlagHigh_Promotion/<locale>/thumbnail.png` — opening frame thumbnail.
- `FlagHigh_Promotion/assets/frames/<locale>/` — seven intermediate PNG frames.
- `FlagHigh_Promotion/assets/screenshots/` — app screenshot source material.
- `FlagHigh_Promotion/assets/audio/narration-<locale>.wav` — intermediate narration mix.
- `FlagHigh_Promotion/campaign-report.json` — per-locale timing, voice, scene and output metadata.

Generated MP4/WAV files and intermediate frame/screenshot images are ignored by Git to avoid checking in large build outputs. The scripts, localized copy, report metadata, and license/build documentation are the reproducible source of truth.

## Voice, music, and licensing

Narration is generated locally with eSpeak-NG through `FlagHigh_Promotion/scripts/tts.py`; there is no external speech service. Speech text is original campaign copy, but the voices sound synthetic/robotic and are not presented as human voice actors. The eSpeak-NG engine is GPL-3.0-or-later; it is used as a local build dependency and is not redistributed with the videos. Its license and notices are available from the upstream eSpeak-NG project.

The quiet two-tone backing pad is synthesized by FFmpeg's `aevalsrc` filter (110 Hz and 164.81 Hz sine waves), not sampled from a commercial recording. It is an original generated tone bed. No third-party music track is bundled. App screenshots and campaign text are project material. The bundled Mapbox RTL text shaping WebAssembly used for Persian and Arabic map labels is separately distributed under its package's BSD-2-Clause license (`@mapbox/mapbox-gl-rtl-text`); retain its license notice when redistributing the app bundle.

## Release notes and limitations

- These are generated production drafts, not a substitute for human voice direction, localization QA, or platform-specific content checks. Review pronunciation, timing, subtitles, and right-to-left typography with native speakers before paid distribution.
- The CTA currently displays `flaghigh.example.com`, deliberately a placeholder. No production domain has been configured.
- Cloudflare deployment credentials and any cloud TTS/video-provider credentials are not configured in this workspace. Videos are rendered locally; no cloud generation/deployment is implied.
- The MP4s were built at 30 fps, yuv420p, with stereo AAC audio. Local probe results put the files at approximately 46.5–54.7 seconds; the campaign report is the authoritative per-locale duration record.
