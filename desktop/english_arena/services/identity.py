"""Conservative, configurable Amin profile recognition."""
from __future__ import annotations
import json, re, unicodedata
from difflib import SequenceMatcher

DEFAULT_ALIASES = ["amin", "amiin", "ameen", "amyn", "امین", "آمین", "امین کریم پور", "amin karimpour", "amin karimpour"]
_TRANSLATE = str.maketrans({"ي":"ی", "ى":"ی", "ك":"ک", "ۀ":"ه", "ة":"ه", "أ":"ا", "إ":"ا", "آ":"ا"})

def normalize_name(value: str) -> str:
    value = unicodedata.normalize("NFKC", value or "").translate(_TRANSLATE).casefold()
    # Remove Arabic/Persian diacritics and tatweel, then punctuation/spacing.
    value = "".join(c for c in value if unicodedata.category(c) not in {"Mn", "Me"} and c != "ـ")
    return "".join(c for c in value if c.isalnum())

def is_amin(name: str, aliases=None, manual: bool = False, threshold: float = .88) -> bool:
    if manual: return True
    candidate = normalize_name(name)
    if not candidate: return False
    alias_set = [normalize_name(x) for x in (aliases or DEFAULT_ALIASES)]
    if candidate in alias_set: return True
    # Match full-name aliases only exactly; fuzzy matching applies only to short given names.
    if len(candidate) <= 6 and any(len(a) <= 6 and SequenceMatcher(None, candidate, a).ratio() >= threshold for a in alias_set):
        return True
    return False

def profile_for(name: str, manual=False, aliases=None) -> dict:
    active = is_amin(name, aliases, manual)
    return {"active": active, "label": "Amin Easy Practice" if active else "Standard", "difficulty": "A1" if active else "A2", "manual": bool(manual)}
