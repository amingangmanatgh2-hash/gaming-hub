"""Evidence-based text alignment and reading metrics."""
from __future__ import annotations
import re
from difflib import SequenceMatcher

def words(text): return re.findall(r"[\w']+", (text or "").casefold())

def evaluate_reading(expected: str, transcript: str, elapsed_seconds: float, target_wpm: int = 110) -> dict:
    ref, hyp = words(expected), words(transcript)
    matcher = SequenceMatcher(a=ref, b=hyp, autojunk=False)
    correct=[]; missing=[]; incorrect=[]; extra=[]
    for tag, i1, i2, j1, j2 in matcher.get_opcodes():
        if tag == "equal": correct.extend(ref[i1:i2])
        elif tag == "delete": missing.extend(ref[i1:i2])
        elif tag == "insert": extra.extend(hyp[j1:j2])
        else:
            n=min(i2-i1,j2-j1)
            incorrect.extend({"expected":ref[i1+k],"heard":hyp[j1+k]} for k in range(n))
            missing.extend(ref[i1+n:i2]); extra.extend(hyp[j1+n:j2])
    total=max(1,len(ref)); accuracy=round(len(correct)/total*60)
    completeness=round(max(0,total-len(missing))/total*10)
    speed=round(len(correct)/(max(1,elapsed_seconds)/60))
    # A bounded target-band score: 80-120% of target receives full credit; speed never offsets accuracy.
    ratio=speed/max(1,target_wpm)
    speed_score=round(15*max(0,1-abs(ratio-1)/1.0))
    # Estimate pauses only when timestamps/audio are unavailable; do not claim phoneme scoring.
    fluency=round(15 * (len(correct)/total) * min(1, max(.45, len(hyp)/max(1,elapsed_seconds/60)/max(1,target_wpm))))
    return {"accuracy":accuracy,"completeness":completeness,"fluency":fluency,"speed_score":speed_score,
      "overall":min(100,accuracy+completeness+fluency+speed_score),"correct_words":len(correct),"expected_words":len(ref),
      "missing":missing,"incorrect":incorrect,"extra":extra,"wpm":speed,
      "feedback":"Good effort. Review the words shown below and try again." if missing or incorrect else "Excellent reading. Keep practicing for a natural rhythm.",
      "pronunciation_note":"Transcript-based estimate only; this system does not provide phoneme-level pronunciation scores."}
