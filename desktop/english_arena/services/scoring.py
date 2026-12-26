"""Evidence-based word alignment, reading metrics, and transparent text-response practice rubric."""
from __future__ import annotations
import re

def words(text: str) -> list[str]:
    return re.findall(r"[\w']+", (text or "").casefold())

def align_words(expected: list[str], spoken: list[str]) -> list[tuple[str, str | None, str | None]]:
    """Levenshtein alignment. Operations are match, substitution, deletion, insertion."""
    n, m = len(expected), len(spoken)
    cost = [[0] * (m + 1) for _ in range(n + 1)]
    for i in range(n + 1): cost[i][0] = i
    for j in range(m + 1): cost[0][j] = j
    for i in range(1, n + 1):
        for j in range(1, m + 1):
            cost[i][j] = min(cost[i-1][j] + 1, cost[i][j-1] + 1, cost[i-1][j-1] + (expected[i-1] != spoken[j-1]))
    aligned=[]; i=n; j=m
    while i or j:
        # Prefer exact diagonals; on ambiguous mismatches prefer a gap pair over a
        # substitution so missing/extra word reports stay useful to teachers.
        if i and j and expected[i-1] == spoken[j-1] and cost[i][j] == cost[i-1][j-1]:
            aligned.append(('match',expected[i-1],spoken[j-1]));i-=1;j-=1
        elif i and cost[i][j] == cost[i-1][j] + 1:
            aligned.append(('delete',expected[i-1],None));i-=1
        elif j and cost[i][j] == cost[i][j-1] + 1:
            aligned.append(('insert',None,spoken[j-1]));j-=1
        else:
            aligned.append(('substitute',expected[i-1],spoken[j-1]));i-=1;j-=1
    return list(reversed(aligned))

def evaluate_open_response(prompt: str, response: str) -> dict:
    """A narrow, explainable practice rubric, not a claim of semantic/grammar AI evaluation."""
    tokens=words(response); count=len(tokens); unique=len(set(tokens)); trimmed=(response or '').strip()
    developed=min(40, round(40*count/8))
    variety=round(25*unique/max(1,count)) if count else 0
    sentence_form=15 if trimmed and trimmed[0].isupper() and trimmed[-1] in '.!?' else (6 if count else 0)
    connectors={'because','and','but','also','so','then','first','finally'}
    linking=20 if set(tokens)&connectors else 0
    total=developed+variety+sentence_form+linking
    if not count: feedback='Add a response to receive practice feedback.'
    elif count<6: feedback='Try adding one more complete sentence and a supporting detail.'
    elif not set(tokens)&connectors: feedback='Good start. Add a connector such as because, and, or then to develop the idea.'
    else: feedback='Your response has some development and linking words. Review it for clarity.'
    return {'score':total,'word_count':count,'unique_words':unique,'development':developed,'vocabulary_variety':variety,'sentence_form':sentence_form,'connectors':linking,'feedback':feedback,
      'rubric_note':'Practice-only text indicators: response length, distinct-word ratio, sentence capitalization/punctuation, and linking words. This does not judge semantic relevance, grammar accuracy, or pronunciation.'}

def evaluate_reading(expected: str, transcript: str, elapsed_seconds: float, target_wpm: int = 110) -> dict:
    ref, hyp = words(expected), words(transcript)
    alignment = align_words(ref, hyp)
    correct=[]; missing=[]; incorrect=[]; extra=[]
    for operation, wanted, heard in alignment:
        if operation == 'match': correct.append(wanted)
        elif operation == 'delete': missing.append(wanted)
        elif operation == 'insert': extra.append(heard)
        else: incorrect.append({'expected': wanted, 'heard': heard})
    total=max(1,len(ref)); accuracy=round(len(correct)/total*60)
    completeness=round((total-len(missing))/total*10)
    elapsed_minutes=max(1.0, float(elapsed_seconds))/60
    speed=round(len(correct)/elapsed_minutes)
    target=max(1,int(target_wpm));ratio=speed/target
    speed_score=round(15*max(0,1-abs(ratio-1)/.8))
    transcript_rate=len(hyp)/elapsed_minutes
    fluency=round(15*(len(correct)/total)*min(1,transcript_rate/target))
    overall=min(100,accuracy+completeness+fluency+speed_score)
    return {'accuracy':accuracy,'completeness':completeness,'fluency':fluency,'speed_score':speed_score,'overall':overall,
      'correct_words':len(correct),'expected_words':len(ref),'missing':missing,'incorrect':incorrect,'extra':extra,'wpm':speed,'target_wpm':target,
      'feedback':'Good effort. Review the marked words and try again.' if missing or incorrect or extra else 'Excellent word accuracy. Keep practicing a natural rhythm.',
      'pronunciation_note':'Transcript-based estimate only. The speech recognizer does not provide phoneme-level pronunciation scoring.',
      'fluency_note':'Fluency is an estimate from transcript length and elapsed time; pause timing is not available in this assessment.'}
