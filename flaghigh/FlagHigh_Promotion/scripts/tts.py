#!/usr/bin/env python3
"""
FlagHigh promo narration via eSpeak-NG (local, open-source, no API key).

Uses `espeakng-loader` (PyPI) which bundles libespeak-ng + its voice data, so no
system install or network service is needed. The eSpeak-NG voice identifiers for
each of the 12 campaign languages are listed in VOICES.

The text is split on sentence boundaries and each sentence is synthesised with
its own callback; this keeps the Hindi voice stable (it can crash on long
sentences) and gives a natural pause between sentences.

Usage:
  python3 FlagHigh_Promotion/scripts/tts.py --lang fa --text "..." --out out.wav [--rate 160]
  python3 FlagHigh_Promotion/scripts/tts.py --check
"""
import argparse
import ctypes
import json
import os
import re
import sys
import wave

VOICES = {
    'fa': ('ira/fa', 150),
    'en': ('gmw/en-US', 155),
    'ar': ('sem/ar', 145),
    'es': ('roa/es', 160),
    'fr': ('roa/fr', 160),
    'de': ('gmw/de', 155),
    'pt': ('roa/pt', 155),
    'tr': ('trk/tr', 155),
    'hi': ('inc/hi', 145),
    'zh': ('sit/cmn', 150),
    'ja': ('jpx/ja', 150),
    'ru': ('zle/ru', 155),
}
SAMPLE_RATE = 22050

_CALLBACK = ctypes.CFUNCTYPE(ctypes.c_int, ctypes.POINTER(ctypes.c_short), ctypes.c_int, ctypes.c_void_p)


def _load():
    import espeakng_loader
    lib = ctypes.CDLL(espeakng_loader.get_library_path())
    data_path = espeakng_loader.get_data_path()
    lib.espeak_Initialize.argtypes = [ctypes.c_int, ctypes.c_int, ctypes.c_char_p, ctypes.c_int]
    lib.espeak_Initialize.restype = ctypes.c_int
    lib.espeak_SetVoiceByName.argtypes = [ctypes.c_char_p]
    lib.espeak_SetVoiceByName.restype = ctypes.c_int
    lib.espeak_SetParameter.argtypes = [ctypes.c_int, ctypes.c_int, ctypes.c_int]
    lib.espeak_Synth.argtypes = [
        ctypes.c_char_p, ctypes.c_size_t, ctypes.c_uint, ctypes.c_int,
        ctypes.c_uint, ctypes.c_uint, ctypes.c_void_p, ctypes.c_void_p,
    ]
    lib.espeak_Synth.restype = ctypes.c_int
    lib.espeak_Synchronize.argtypes = []
    lib.espeak_Synchronize.restype = ctypes.c_int
    lib.espeak_SetSynthCallback.argtypes = [ctypes.c_void_p]
    lib.espeak_SetSynthCallback.restype = None
    return lib, data_path


def _sanitize(lang: str, text: str) -> str:
    """Normalise punctuation that crashes eSpeak-NG's Hindi voice on long sentences."""
    t = ' '.join(text.split())
    if lang == 'hi':
        t = t.replace('।', '.').replace('॥', '.')
    return t


def _pcm(lib, text: str) -> list:
    chunk = []

    def cb(wav, numsamples, events):
        if numsamples > 0:
            chunk.extend(wav[:numsamples])
        return 0

    cb_ref = _CALLBACK(cb)  # keep alive for the duration of the call
    lib.espeak_SetSynthCallback(ctypes.cast(cb_ref, ctypes.c_void_p))
    payload = text.encode('utf-8')
    lib.espeak_Synth(payload, len(payload), 0, 0, 0, 1, None, None)
    lib.espeak_Synchronize()
    return chunk


def _sentences(text: str) -> list:
    parts = [p.strip() for p in re.split(r'(?<=[.!?])\s+', text) if p.strip()]
    return parts or [text]


def synth(lang: str, text: str, out_path: str, rate: int | None = None) -> dict:
    if lang not in VOICES:
        raise SystemExit(f'unsupported language: {lang}')
    voice, default_rate = VOICES[lang]
    if rate is None:
        rate = default_rate
    text = _sanitize(lang, text)
    lib, data_path = _load()

    rc_init = lib.espeak_Initialize(2, 0, data_path.encode(), 0)  # AUDIO_OUTPUT_RETRIEVAL
    if rc_init <= 0:
        raise RuntimeError('espeak_Initialize failed')
    rc_voice = lib.espeak_SetVoiceByName(voice.encode())
    if rc_voice != 0:
        raise RuntimeError(f'voice {voice} not found (rc={rc_voice})')
    lib.espeak_SetParameter(1, int(rate), 0)   # espeakRATE
    lib.espeak_SetParameter(2, 105, 0)         # espeakVOLUME

    silence = [0] * int(SAMPLE_RATE * 0.22)    # 220 ms pause between sentences
    samples: list = []
    for i, piece in enumerate(_sentences(text)):
        if i > 0:
            samples.extend(silence)
        samples.extend(_pcm(lib, piece))

    os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
    with wave.open(out_path, 'wb') as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SAMPLE_RATE)
        w.writeframes(b''.join(int(s).to_bytes(2, 'little', signed=True) for s in samples))

    duration = len(samples) / SAMPLE_RATE
    return {
        'lang': lang, 'voice': voice, 'rate': rate, 'sentences': len(_sentences(text)),
        'samples': len(samples), 'duration': round(duration, 3), 'out': out_path,
    }


def check() -> int:
    lib, data_path = _load()
    rc = lib.espeak_Initialize(2, 0, data_path.encode(), 0)
    print(json.dumps({
        'espeak_initialized': rc > 0, 'sample_rate': rc, 'data_path': data_path,
        'languages': sorted(VOICES.keys()),
    }))
    return 0 if rc > 0 else 1


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--lang')
    ap.add_argument('--text')
    ap.add_argument('--out')
    ap.add_argument('--rate', type=int)
    ap.add_argument('--check', action='store_true')
    a = ap.parse_args()
    if a.check:
        sys.exit(check())
    if not (a.lang and a.text and a.out):
        ap.error('--lang, --text and --out are required (or use --check)')
    print(json.dumps(synth(a.lang, a.text, a.out, a.rate), ensure_ascii=False))


if __name__ == '__main__':
    main()
