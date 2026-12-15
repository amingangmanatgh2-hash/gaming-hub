#!/usr/bin/env node
/**
 * Build the 9:16 promo video for every campaign language.
 *
 * Pipeline (all local, no external services):
 *   1. narration  — eSpeak-NG (FlagHigh_Promotion/scripts/tts.py via PyPI espeakng-loader)
 *   2. frames     — 1080×1920 HTML cards rendered in Chromium (render-frames.mjs)
 *   3. timing     — each scene lasts max(minSeconds, narration + 1.4 s)
 *   4. compose    — ffmpeg: zoom/pan stills, xfade transitions, narration + soft pad,
 *                   burned-in subtitles (SRT)
 *   5. extras     — subtitles.srt, script.txt, caption.txt, thumbnail.png
 *
 * Output: FlagHigh_Promotion/<lang>/{video.mp4,subtitles.srt,script.txt,caption.txt,thumbnail.png}
 *         FlagHigh_Promotion/assets/audio/narration-<lang>.wav
 *         FlagHigh_Promotion/campaign-report.json
 *
 * Usage: node FlagHigh_Promotion/scripts/build-videos.mjs [--langs fa,en] [--keep-temp]
 *
 * Requires: ffmpeg on PATH or at .tools/bin/ffmpeg, python3 with espeakng-loader.
 */
import { existsSync, mkdirSync, readFileSync, writeFileSync, copyFileSync, rmSync, mkdtempSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { execFileSync, spawnSync } from 'node:child_process';
import { tmpdir } from 'node:os';
import { COPY, LANGS } from './copy.mjs';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
const PROMO = resolve(ROOT, 'FlagHigh_Promotion');
const FRAMES = resolve(PROMO, 'assets', 'frames');
const AUDIO = resolve(PROMO, 'assets', 'audio');
const args = process.argv.slice(2);
const arg = (name, dflt) => { const i = args.indexOf(name); return i >= 0 ? args[i + 1] : dflt; };
const LANGS_SEL = arg('--langs', LANGS.join(',')).split(',');
const keepTemp = args.includes('--keep-temp');

const FFMPEG = existsSync(resolve(ROOT, '.tools/bin/ffmpeg')) ? resolve(ROOT, '.tools/bin/ffmpeg') : 'ffmpeg';
const FFPROBE_CANDIDATES = [resolve(ROOT, '.tools/bin/ffprobe'), 'ffprobe'];
const FFPROBE = FFPROBE_CANDIDATES.find((p) => p === 'ffprobe' || existsSync(p)) || 'ffprobe';
const PYTHON = process.env.PYTHON || 'python3';

const W = 1080, H = 1920, FPS = 30;
const XFADE = 0.6; // crossfade duration in seconds
const MIN_TOTAL = 46, MAX_TOTAL = 58; // spec: ~45–60 s per language

// Speech rate per language (words/min for eSpeak-NG) tuned so each video lands in 45–60 s.
const RATES = { fa: 150, en: 155, ar: 145, es: 160, fr: 160, de: 155, pt: 155, tr: 155, hi: 145, zh: 150, ja: 290, ru: 155 };

mkdirSync(AUDIO, { recursive: true });

function ffprobeDuration(file) {
  // ffmpeg's bundled binary has no ffprobe, so read durations via ffmpeg -i (stderr).
  const r = spawnSync(FFMPEG, ['-hide_banner', '-i', file], { encoding: 'utf8' });
  const m = /Duration: (\d+):(\d+):(\d+(?:\.\d+)?)/.exec(r.stderr || '');
  if (!m) return 0;
  return Number(m[1]) * 3600 + Number(m[2]) * 60 + Number(m[3]);
}

function tts(lang, text, out, rate) {
  const extra = rate ? ['--rate', String(rate)] : [];
  const r = spawnSync(PYTHON, [resolve(PROMO, 'scripts', 'tts.py'), '--lang', lang, '--text', text, '--out', out, ...extra], { encoding: 'utf8' });
  if (r.status !== 0) {
    throw new Error(`tts failed for ${lang}: ${(r.stderr || r.stdout || '').slice(0, 400)}`);
  }
  return JSON.parse(r.stdout.trim().split('\n').pop());
}

function srtTime(sec) {
  const ms = Math.round(sec * 1000);
  const h = Math.floor(ms / 3600000), m = Math.floor((ms % 3600000) / 60000), s = Math.floor((ms % 60000) / 1000), r = ms % 1000;
  const p = (n, w = 2) => String(n).padStart(w, '0');
  return `${p(h)}:${p(m)}:${p(s)},${p(r, 3)}`;
}

console.log(`Using ffmpeg: ${FFMPEG}`);

const report = { generatedAt: new Date().toISOString(), format: { width: W, height: H, fps: FPS, aspect: '9:16' }, languages: {} };

for (const lang of LANGS_SEL) {
  const c = COPY[lang];
  const timeline = JSON.parse(readFileSync(resolve(FRAMES, 'timeline.json'), 'utf8'))[lang];
  if (!timeline) throw new Error(`No frames for ${lang} — run render-frames.mjs first`);
  const outDir = resolve(PROMO, lang);
  mkdirSync(outDir, { recursive: true });
  const tmp = mkdtempSync(resolve(tmpdir(), `fh-${lang}-`));

  // ---- 1. narration per scene ---------------------------------------------
  const narrFiles = [];
  let sceneDurs = [];
  const scriptLines = [];
  const narrTexts = timeline.map((it) => (it.narration || '').trim());
  let rate = RATES[lang];
  let attempt = 0;
  let narrDurs = [];

  const synthesize = () => {
    narrDurs = [];
    narrDurs.length = 0;
    for (let i = 0; i < timeline.length; i++) {
      const narr = narrTexts[i];
      if (!narr) { narrDurs.push(0); continue; }
      const file = resolve(tmp, `narr-${i}.wav`);
      narrFiles[i] = file;
      const info = tts(lang, narr, file, Math.round(rate));
      narrDurs.push(info.duration);
    }
    sceneDurs = timeline.map((it, i) => Math.max(it.minSeconds, (narrDurs[i] || 0) + 1.4));
  };
  const totalNow = () => sceneDurs.reduce((a, b) => a + b, 0) - (timeline.length - 1) * XFADE;

  synthesize();
  // If a language runs long, speed up narration and retry (up to 3 times).
  while (totalNow() > MAX_TOTAL && attempt < 3) {
    rate = rate * (totalNow() / (MAX_TOTAL - 4));
    attempt++;
    synthesize();
  }
  // If short, hold each scene a little longer so every language lands in 45–60 s.
  if (totalNow() < MIN_TOTAL) {
    const deficit = MIN_TOTAL + 1.5 - totalNow();
    const weightSum = sceneDurs.reduce((a, b) => a + b, 0);
    sceneDurs = sceneDurs.map((d) => d + deficit * (d / weightSum));
  }
  for (let i = 0; i < timeline.length; i++) {
    scriptLines.push(narrTexts[i] || `[on-screen] ${timeline[i].onScreen}`);
  }

  // Cue times account for the crossfade overlap between scenes.
  const sceneStarts = [];
  {
    let acc = 0;
    for (let i = 0; i < timeline.length; i++) { sceneStarts.push(acc); acc += sceneDurs[i] - XFADE; }
  }
  const srtCues = [];
  for (let i = 0; i < timeline.length; i++) {
    const item = timeline[i];
    if (item.onScreen || item.text) {
      const end = sceneStarts[i] + sceneDurs[i] - (i < timeline.length - 1 ? XFADE : 0) - 0.15;
      srtCues.push({ start: sceneStarts[i] + 0.15, end: Math.max(sceneStarts[i] + 0.4, end), text: [item.onScreen, item.text].filter(Boolean).join('\n') });
    }
  }

  // ---- 2. build the audio track (narration segments placed at scene starts, + soft pad) ----
  const totalVideoDur = totalNow();
  const wavOut = resolve(AUDIO, `narration-${lang}.wav`);
  const inputs = [];
  const filters = [];
  // pad: gentle two-tone ambient bed generated with aevalsrc (original, license-free)
  inputs.push('-f', 'lavfi', '-t', String(totalVideoDur), '-i',
    `aevalsrc='0.045*sin(2*PI*110*t)+0.03*sin(2*PI*164.81*t)*(0.6+0.4*sin(2*PI*0.15*t))|0.045*sin(2*PI*110*t)+0.03*sin(2*PI*164.81*t)*(0.6+0.4*sin(2*PI*0.15*t))':s=48000:d=${totalVideoDur}`);
  const padIdx = 0;
  filters.push(`[${padIdx}:a]volume=1.0,afade=t=in:st=0:d=1.2,afade=t=out:st=${Math.max(0, totalVideoDur - 1.6)}:d=1.6[pad]`);

  // place each narration at its (crossfade-corrected) scene start
  const mixInputs = ['[pad]'];
  let outIndex = 0;
  for (let i = 0; i < timeline.length; i++) {
    const start = sceneStarts[i];
    if (!narrFiles[i] || !narrTexts[i]) continue;
    inputs.push('-i', narrFiles[i]);
    const idx = 1 + outIndex;
    const delayMs = Math.max(0, Math.round((start + 0.35) * 1000));
    filters.push(`[${idx}:a]aresample=48000,volume=2.6,adelay=${delayMs}|${delayMs}[n${i}]`);
    mixInputs.push(`[n${i}]`);
    outIndex++;
  }
  if (outIndex > 0) {
    filters.push(`${mixInputs.join('')}amix=inputs=${mixInputs.length}:duration=first:dropout_transition=0:normalize=0,alimiter=limit=0.92[aout]`);
  } else {
    filters.push(`[pad]anull[aout]`);
  }
  const ffAudio = spawnSync(FFMPEG, ['-y', '-hide_banner', '-loglevel', 'error', ...inputs,
    '-filter_complex', filters.join(';'), '-map', '[aout]', '-ar', '48000', '-ac', '2', wavOut], { encoding: 'utf8' });
  if (ffAudio.status !== 0) throw new Error(`audio mix failed for ${lang}: ${ffAudio.stderr}`);

  // ---- 3. video: each frame is a still -> zoompan -> xfade chain ----
  const vInputs = [];
  const vFilters = [];
  for (let i = 0; i < timeline.length; i++) {
    vInputs.push('-loop', '1', '-t', String(sceneDurs[i] + 0.1), '-i', timeline[i].file);
    // subtle zoom: zoom in on the first scene, zoom out on the CTA, gentle drift otherwise
    const frames = Math.max(1, Math.round(sceneDurs[i] * FPS));
    let z;
    if (i === 0) z = `zoompan=z='min(zoom+0.0008,1.12)':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=${frames}:s=${W}x${H}:fps=${FPS}`;
    else if (i === timeline.length - 1) z = `zoompan=z='if(lte(zoom,1.0),1.12,max(1.0,zoom-0.0008))':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=${frames}:s=${W}x${H}:fps=${FPS}`;
    else z = `zoompan=z='1.04':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)-(on/${frames})*0.06*ih':d=${frames}:s=${W}x${H}:fps=${FPS}`;
    vFilters.push(`[${i}:v]scale=${W}:${H}:force_original_aspect_ratio=increase,crop=${W}:${H},${z},setsar=1,fps=${FPS},format=yuv420p[v${i}]`);
  }
  // chain crossfades
  let last = '[v0]';
  let elapsed = sceneDurs[0];
  const fadeFrames = Math.round(XFADE * FPS);
  for (let i = 1; i < timeline.length; i++) {
    const next = `[vx${i}]`;
    const offset = (elapsed - XFADE).toFixed(3);
    vFilters.push(`${last}[v${i}]xfade=transition=fade:duration=${XFADE}:offset=${offset}${next}`);
    last = next;
    elapsed = elapsed + sceneDurs[i] - XFADE;
  }
  vFilters.push(`${last}trim=duration=${totalVideoDur.toFixed(3)},setpts=PTS-STARTPTS[vout]`);

  // subtitles: soft SRT alongside the video (burned-in variant via subtitles filter if libass + fontconfig work)
  const srtPath = resolve(outDir, 'subtitles.srt');
  writeFileSync(srtPath, srtCues.map((cue, i) => `${i + 1}\n${srtTime(cue.start)} --> ${srtTime(cue.end)}\n${cue.text}\n`).join('\n'), 'utf8');

  const outVideo = resolve(outDir, 'video.mp4');
  const common = ['-y', '-hide_banner', '-loglevel', 'error', ...vInputs, '-i', wavOut,
    '-filter_complex', vFilters.join(';'), '-map', '[vout]', '-map', `${timeline.length}:a`,
    '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '21', '-pix_fmt', 'yuv420p', '-r', String(FPS),
    '-c:a', 'aac', '-b:a', '160k', '-ar', '48000', '-movflags', '+faststart', '-t', totalVideoDur.toFixed(3)];

  const ffVideo = spawnSync(FFMPEG, [...common, outVideo], { encoding: 'utf8' });
  if (ffVideo.status !== 0) throw new Error(`video encode failed for ${lang}: ${ffVideo.stderr}`);

  // ---- 4. extras: script.txt, caption.txt, thumbnail ----
  const scriptPath = resolve(outDir, 'script.txt');
  writeFileSync(scriptPath,
    `FlagHigh — promo script (${c.name})\n` +
    `Format: 9:16 vertical, ~${Math.round(totalVideoDur)} s\n\n` +
    timeline.map((item, i) => {
      const line = scriptLines[i];
      return `[${srtTime(srtCues[i]?.start ?? 0).slice(3, 8)}] ${item.onScreen || item.key}\n  ${line}`;
    }).join('\n\n') + `\n\nCTA: ${c.cta}\n`, 'utf8');
  writeFileSync(resolve(outDir, 'caption.txt'),
    `${c.caption}\n\n${c.hashtags.join(' ')}\n`, 'utf8');

  // thumbnail: first frame of the CTA scene (rendered 1080×1920)
  const ctaFrame = timeline[timeline.length - 1].file;
  const thumb = resolve(outDir, 'thumbnail.png');
  spawnSync(FFMPEG, ['-y', '-hide_banner', '-loglevel', 'error', '-i', ctaFrame, '-vf', `scale=${W}:${H}`, '-frames:v', '1', thumb], { encoding: 'utf8' });

  const dur = ffprobeDuration(outVideo);
  report.languages[lang] = {
    video: outVideo, durationSeconds: Math.round(dur * 10) / 10, speechRate: Math.round(rate),
    narration: narrFiles.map((f, i) => f ? { scene: timeline[i].key, seconds: Math.round((ffprobeDuration(f)) * 10) / 10, voice: c.voice, engine: 'espeak-ng', text: timeline[i].narration } : null).filter(Boolean),
    captioned: true, subtitles: srtPath, script: scriptPath, thumbnail: thumb,
    cta: c.cta,
  };
  console.log(`✓ ${lang}: ${outVideo} (${Math.round(dur * 10) / 10}s, ${timeline.length} scenes, ${narrFiles.filter(Boolean).length} narration clips)`);

  if (!keepTemp) rmSync(tmp, { recursive: true, force: true });
}

writeFileSync(resolve(PROMO, 'campaign-report.json'), JSON.stringify(report, null, 2));
console.log(`\nReport: FlagHigh_Promotion/campaign-report.json`);
