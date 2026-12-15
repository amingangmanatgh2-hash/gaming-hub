"""Twenty independent offline game modes with distinct question mechanics and answer validation."""
from __future__ import annotations
import random

GAMES = [
 dict(id='spin_speak',name='Spin & Speak',category='Speaking',kind='speak',icon='◉',desc='Roulette picks a learner and a topic for a short spoken response.',data=[('Describe your favorite food.','I like...'),('Talk about your morning routine.','I usually...'),('What do you like doing after school?','I like...'),('Describe a place you want to visit.','I want to visit...')]),
 dict(id='read_aloud',name='Read Aloud',category='Speaking & Reading',kind='reading',icon='▤',desc='Read a short passage, then review transcript-based accuracy.',data=[('Mia has a small blue bike. She rides it to the park on sunny days.','Mia has a small blue bike. She rides it to the park on sunny days.')]),
 dict(id='picture_description',name='Picture Description',category='Speaking',kind='speak',icon='▧',desc='Build a clear description with useful prompts.',data=[('Imagine a busy park: children play, a dog runs, and two people sit under a tree.','I can see... There is... They are...')]),
 dict(id='story_time',name='Story Time',category='Speaking & Writing',kind='creative',icon='✦',desc='Continue an unfinished story with a relevant next sentence.',data=[('When Leo opened the old wooden box, he found a tiny silver key. ...','Open response: continue the story with at least one relevant sentence.')]),
 dict(id='speed_speaking',name='Speed Speaking',category='Speaking',kind='speak',icon='◷',desc='Speak on a topic before the configurable timer ends.',data=[('Speak about your favorite season. Include one reason.','I like... because...')]),
 dict(id='word_master',name='Word Master',category='Vocabulary',kind='choice',icon='A',desc='Choose the meaning of a target word.',data=[('What does “brave” mean?',['Afraid to try','Ready to face difficulty','Very sleepy'],'Ready to face difficulty'),('What does “tiny” mean?',['Very small','Very loud','Very old'],'Very small'),('What does “borrow” mean?',['Give something forever','Use something and return it','Buy something new'],'Use something and return it')]),
 dict(id='word_match',name='Word Match',category='Vocabulary',kind='match',icon='⇄',desc='Match each word to its meaning.',data=[('Match “enormous”','very large','very large'),('Match “rapid”','fast','fast'),('Match “silent”','making no sound','making no sound')]),
 dict(id='synonym_hunter',name='Synonym Hunter',category='Vocabulary',kind='choice',icon='≈',desc='Find a word with a similar meaning.',data=[('Choose a synonym for “happy”.',['sad','glad','angry'],'glad'),('Choose a synonym for “begin”.',['start','finish','forget'],'start'),('Choose a synonym for “quick”.',['rapid','quiet','weak'],'rapid')]),
 dict(id='antonym_battle',name='Antonym Battle',category='Vocabulary',kind='choice',icon='↔',desc='Find the opposite meaning.',data=[('What is the opposite of “ancient”?',['old','modern','historic'],'modern'),('What is the opposite of “empty”?',['full','open','large'],'full'),('What is the opposite of “generous”?',['kind','selfish','helpful'],'selfish')]),
 dict(id='missing_letters',name='Missing Letters',category='Vocabulary',kind='text',icon='▦',desc='Restore missing letters in common words.',data=[('Complete: _pple','apple'),('Complete: sch_ _l','school'),('Complete: fr_end','friend')]),
 dict(id='word_scramble',name='Word Scramble',category='Vocabulary',kind='text',icon='⤨',desc='Unscramble letters to make the target word.',data=[('Unscramble: R A E H T C E','teacher'),('Unscramble: R A G D E N','garden'),('Unscramble: O C K B','book')]),
 dict(id='guess_word',name='Guess the Word',category='Vocabulary',kind='text',icon='?',desc='Use a definition clue to identify the word.',data=[('A place where you borrow books.','library'),('A person who teaches a class.','teacher'),('Frozen water that falls as flakes.','snow')]),
 dict(id='grammar_battle',name='Grammar Battle',category='Grammar',kind='choice',icon='⚔',desc='Select the grammatically correct form.',data=[('She ___ to school every day.',['go','goes','going'],'goes'),('They ___ playing outside now.',['is','are','am'],'are'),('I ___ a new book yesterday.',['buy','bought','buys'],'bought')]),
 dict(id='sentence_builder',name='Sentence Builder',category='Grammar',kind='reorder',icon='☷',desc='Arrange the words to make a correct sentence.',data=[('Put in order: every / reads / Sam / night','Sam reads every night.'),('Put in order: is / the / sleeping / cat','The cat is sleeping.'),('Put in order: yesterday / we / a / saw / bird','We saw a bird yesterday.')]),
 dict(id='error_hunter',name='Error Hunter',category='Grammar',kind='correct',icon='⌕',desc='Find and fix the grammar error.',data=[('Fix this sentence: He have two sisters.','He has two sisters.'),('Fix this sentence: They was at home.','They were at home.'),('Fix this sentence: I goed to the shop.','I went to the shop.')]),
 dict(id='verb_challenge',name='Verb Challenge',category='Grammar',kind='text',icon='V',desc='Write the past form of the verb.',data=[('Past tense of “bring”','brought'),('Past tense of “write”','wrote'),('Past tense of “teach”','taught')]),
 dict(id='tense_master',name='Tense Master',category='Grammar',kind='choice',icon='◴',desc='Complete a sentence using the tense clue.',data=[('Right now, Ali ___ dinner.',['cooks','is cooking','cooked'],'is cooking'),('Last week, we ___ the museum.',['visit','visited','are visiting'],'visited'),('Every morning, Sara ___ tea.',['drinks','drank','is drinking'],'drinks')]),
 dict(id='listening_challenge',name='Listening Challenge',category='Listening',kind='listen',icon='♫',desc='Listen to a short script, then answer a question.',data=[('Script: Tom takes the number 4 bus to school. Where does Tom go by bus?','to school'),('Script: Nina bought three red apples at the market. How many apples did she buy?','three'),('Script: The train leaves at half past six. What time does it leave?','6:30')]),
 dict(id='memory_match',name='Memory Match',category='Memory',kind='memory',icon='▣',desc='Recall a word-meaning pair, then match it.',data=[('Match “drowsy”','sleepy','sleepy'),('Match “cozy”','warm and comfortable','warm and comfortable'),('Match “discover”','find something new','find something new')]),
 dict(id='dictation',name='Dictation',category='Listening & Writing',kind='dictation',icon='✎',desc='Teacher reads a sentence aloud; learner types what they hear.',data=[('Teacher reads: “The little bird is in the tree.”','The little bird is in the tree.'),('Teacher reads: “We have English on Monday.”','We have English on Monday.'),('Teacher reads: “My brother likes green apples.”','My brother likes green apples.')]),
]

def game_by_id(game_id): return next((g for g in GAMES if g['id']==game_id),None)
def questions(game_id, difficulty='A2', count=5):
    game=game_by_id(game_id)
    if not game: raise ValueError('Unknown game')
    items=list(game['data']); random.shuffle(items)
    return [dict(item=item,kind=game['kind'],index=i) for i,item in enumerate((items*((count+len(items)-1)//len(items)))[:count])]
def check_answer(game_id, item, answer):
    g=game_by_id(game_id); kind=g['kind']; a=str(answer or '').strip()
    if kind=='choice': return a.casefold()==item[2].casefold()
    if kind in ('text','match','memory','listen','dictation'): expected=item[-1] if kind!='text' else item[1]
    elif kind in ('reorder','correct','reading'): expected=item[1]
    elif kind in ('speak','creative'): return len(a.split())>=4
    else: expected=item[-1]
    norm=lambda x:' '.join(str(x).casefold().split()).rstrip('.')
    if kind in ('reorder','correct','dictation','reading'): return norm(a)==norm(expected)
    return norm(a)==norm(expected)
