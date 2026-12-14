package com.amin.racing3d.game

import com.amin.racing3d.game.StoryData.Choice
import com.amin.racing3d.game.StoryData.KAVEH
import com.amin.racing3d.game.StoryData.LEILA
import com.amin.racing3d.game.StoryData.Line
import com.amin.racing3d.game.StoryData.MAHTAB
import com.amin.racing3d.game.StoryData.MOOD_ANGRY
import com.amin.racing3d.game.StoryData.MOOD_HAPPY
import com.amin.racing3d.game.StoryData.MOOD_SAD
import com.amin.racing3d.game.StoryData.MOOD_SMIRK
import com.amin.racing3d.game.StoryData.MOOD_SURPRISED
import com.amin.racing3d.game.StoryData.NARRATOR
import com.amin.racing3d.game.StoryData.NIMA
import com.amin.racing3d.game.StoryData.PLAYER
import com.amin.racing3d.game.StoryData.REZA
import com.amin.racing3d.game.StoryData.SHAHIN

/**
 * The "real story" layer of Night Crown: scenes before each briefing, scenes after each win
 * (played when you continue to the next mission), and answers that change later scenes:
 *   why   — why you came (1 money, 2 racing, 3 to help Reza)
 *   nima  — after beating Nima (1 offered a hand, 2 mocked him)
 *   mahtab— told the police captain the truth (1) or kept quiet (2)
 *   kaveh — kept Kaveh's car (1) or told him to race clean and keep it (2)
 */
object StoryScenes {
    private fun n(fa: String, en: String) = Line(NARRATOR, fa, en)

    /** scene played before the mission briefing */
    fun before(mission: Int): Array<Line> = BEFORE.getOrElse(mission) { emptyArray() }
    /** scene played after a won mission (before the next briefing / the epilogue) */
    fun after(mission: Int): Array<Line> = AFTER.getOrElse(mission) { emptyArray() }

    private val BEFORE: Array<Array<Line>> = arrayOf(
        // 0 — First Step: the prologue
        arrayOf(
            n("— شب. حاشیهٔ شهر گلرخ. یک گاراژ قدیمی با تابلوی نیمه‌روشن «گاراژ روباه پیر» —", "— Night. The edge of Golrokh city. An old garage under a half-lit sign: \"Old Fox Garage\" —"),
            Line(LEILA, "رسیدی! فکر کردم پشیمون شدی. بیا تو، فقط مواظب روغن‌های کف زمین باش.", "You made it! I thought you'd changed your mind. Come in — mind the oil on the floor.", StoryData.MOOD_HAPPY),
            Line(LEILA, "من لیلام. هم ناوبرم، هم مکانیک، هم هر کاری که این‌جا لازم باشه. استاد رضا اون‌جاست، زیر اون ماشین قدیمی.", "I'm Leila. Navigator, mechanic, and whatever else this place needs. Master Reza's over there, under that old car."),
            Line(REZA, "یه راننده‌ی دیگه. هر ماه یکی میاد، هر ماه یکی می‌ره. بگو ببینم… چرا اومدی؟", "Another driver. One comes every month, one leaves every month. Tell me… why are you here?", MOOD_SMIRK,
                choices = arrayOf(
                    Choice("برای پول. شنیدم جایزه‌ها سنگینه.", "For the money. I heard the prizes are big.", "why", 1, arrayOf(
                        Line(REZA, "حداقل راستش رو می‌گی. پول می‌آد… ولی اول باید یاد بگیری چطور زنده بمونی.", "At least you're honest. The money will come… but first you learn how to stay alive.", MOOD_SMIRK))),
                    Choice("چون عاشق رانندگی‌ام. فقط همین.", "Because I love driving. That's all.", "why", 2, arrayOf(
                        Line(REZA, "هه… سی سال پیش منم همین رو گفتم. این جواب یا آدم رو قهرمان می‌کنه یا داغون.", "Heh… thirty years ago I said the same thing. That answer makes you a champion — or wrecks you.", MOOD_HAPPY))),
                    Choice("لیلا گفت گاراژ تو خطره. اومدم کمک.", "Leila said the garage is in danger. I came to help.", "why", 3, arrayOf(
                        Line(REZA, "…کمک. خیلی وقته کسی این کلمه رو این‌جا نگفته بود.", "…Help. It's been a long time since anyone said that word in here.", MOOD_SAD),
                        Line(LEILA, "بهت گفتم آدم خوبیه.", "Told you they were good people.", MOOD_HAPPY)))
                )),
            Line(LEILA, "استاد، بهش بگو. حق داره بدونه سر چی بازی می‌کنه.", "Master, tell them. They deserve to know what's at stake."),
            Line(REZA, "شاهین. رئیس «تاج شب». سه ماه پیش سر این گاراژ با من شرط بست و من… قبول کردم. احمقانه بود.", "Shahin. Leader of the Night Crown. Three months ago he bet me this garage and I… accepted. It was stupid.", MOOD_SAD),
            Line(REZA, "اگه تا آخر فصل کسی از گاراژ من تاجش رو نگیره، این‌جا مال اونه. دست‌های من دیگه مثل قبل نیست.", "If nobody from my garage takes his crown by the end of the season, this place is his. My hands aren't what they were."),
            Line(PLAYER, "پس من دست‌های تو می‌شم.", "Then I'll be your hands."),
            Line(REZA, "حرف زدن آسونه. فردا صبح، ترافیک شهر. ببینیم چی داری.", "Talk is easy. Tomorrow morning, city traffic. Let's see what you've got.", MOOD_SMIRK),
            n("— صبح روز بعد —", "— The next morning —")
        ),
        // 1 — City Pulse
        arrayOf(
            n("— غروب. پشت‌بام گاراژ —", "— Sunset. On the garage roof —"),
            Line(LEILA, "رضا چیزی نمی‌گه، ولی از دیروز سه بار پرسیده «اون بچه کی برمی‌گرده؟»", "Reza won't say it, but since yesterday he's asked three times, \"When is the kid coming back?\"", MOOD_HAPPY),
            Line(PLAYER, "یعنی راضی بود؟", "So he was happy?"),
            Line(LEILA, "رضا هیچ‌وقت راضی نیست. ولی وقتی آچار رو آروم می‌ذاره زمین، یعنی خوشش اومده.", "Reza is never happy. But when he puts the wrench down gently, it means he liked it."),
            Line(LEILA, "امروز یه چالش امتیازیه. نیما — همون که بهش می‌گن «سایه» — امتیازت رو می‌بینه. می‌خوایم کنجکاوش کنیم.", "Today is a score challenge. Nima — the one they call \"Shadow\" — will see your score. We want him curious.", MOOD_SMIRK)
        ),
        // 2 — Forest Trial
        arrayOf(
            n("— گاراژ. صدای پیام‌گیر —", "— The garage. The answering machine beeps —"),
            Line(NIMA, "(پیام صوتی) «شنیدم پیرمرد یه جوجه‌راننده پیدا کرده. امتیازت بد نبود… برای یه تازه‌کار.»", "(voicemail) \"Heard the old man found himself a chick driver. Your score wasn't bad… for a rookie.\"", MOOD_SMIRK),
            Line(LEILA, "گرفت! نیما هیچ‌وقت برای کسی پیام نمی‌ذاره.", "It worked! Nima never leaves anyone a message.", MOOD_SURPRISED),
            Line(REZA, "هنوز زوده. نیما پیچ‌های جنگل رو مثل خط کف دستش می‌شناسه. تو باید سریع‌تر یاد بگیری.", "Too early. Nima knows the forest bends like the lines on his palm. You have to learn faster.")
        ),
        // 3 — Shadow
        arrayOf(
            n("— نیمه‌شب. خیابان اصلی شهر. ده‌ها نفر دور ماشین‌ها جمع شده‌اند —", "— Midnight. The main street. Dozens of people crowd around the cars —"),
            Line(LEILA, "این‌جا همه نیما رو می‌شناسن. هیچ‌کس روی تو شرط نبسته… یعنی ضریبت عالیه!", "Everyone here knows Nima. Nobody bet on you… which means great odds!", MOOD_HAPPY),
            Line(NIMA, "بالاخره خودت اومدی. فکر کردم پیرمرد می‌فرسته‌ت خونه.", "So you finally showed up. I thought the old man would send you home.", MOOD_SMIRK),
            Line(PLAYER, "رضا منو نمی‌فرسته خونه. منو فرستاده دنبال تو.", "Reza doesn't send me home. He sent me after you.")
        ),
        // 4 — Hot Sand
        arrayOf(
            n("— جادهٔ صحرا. گرمای ظهر. سراب روی آسفالت می‌لرزد —", "— The desert road. Midday heat. A mirage shivers over the asphalt —"),
            Line(NIMA, "هی! صبر کن.", "Hey! Wait up.", cond = "nima=1"),
            Line(NIMA, "دیشب… ممنون که جلوی همه کوچیکم نکردی. یه چیزی باید بدونی: شاهین تو صحرا آدم داره. چشمات رو باز کن.", "Last night… thanks for not humiliating me in front of everyone. You should know: Shahin has people in the desert. Keep your eyes open.", MOOD_SAD, cond = "nima=1"),
            Line(LEILA, "نیما تو کل شهر تعریف کرده که شانسی بردی. یعنی بدجور بهش برخورده.", "Nima's been telling the whole city you won by luck. It really got to him.", cond = "nima=2"),
            Line(LEILA, "دریفت‌کارهای صحرا مثل خانواده‌ان. اگه ازت خوششون بیاد، اسم شاهین رو بهت می‌دن.", "The desert drifters are like a family. If they like you, they'll give you Shahin's name.")
        ),
        // 5 — Captain Mahtab
        arrayOf(
            n("— جادهٔ ساحلی. آژیر از دور —", "— The coast road. A siren in the distance —"),
            Line(LEILA, "یه چیزی درست نیست. سه تا ماشین پلیس پشت سرت ردیف شدن…", "Something's wrong. Three police cars just lined up behind you…", MOOD_SURPRISED)
        ),
        // 6 — Mountain Fog
        arrayOf(
            n("— گاراژ. فردای تعقیب —", "— The garage. The day after the chase —"),
            Line(REZA, "مهتاب… من پدرش رو می‌شناختم. پلیس درستی بود. دخترش هم همین‌طوره — یعنی خطرناک.", "Mahtab… I knew her father. An honest cop. So is she — which means dangerous."),
            Line(LEILA, "باید بهش بگیم که ما با تاج شب نیستیم؟", "Should we tell her we're not with the Night Crown?",
                choices = arrayOf(
                    Choice("آره. حقیقت رو بهش می‌گیم.", "Yes. We tell her the truth.", "mahtab", 1, arrayOf(
                        Line(REZA, "شجاعانه‌ست. ولی شاید درست باشه. یه پلیس طرف ما، از ده تا راننده بیشتر می‌ارزه.", "Brave. But maybe right. One cop on our side is worth more than ten drivers."),
                        Line(LEILA, "پس من براش یه پیام می‌فرستم. با دقت.", "Then I'll send her a message. Carefully."))),
                    Choice("نه. هنوز نمی‌تونیم به کسی اعتماد کنیم.", "No. We can't trust anyone yet.", "mahtab", 2, arrayOf(
                        Line(REZA, "احتیاط. خوبه. تو این شهر دیوارها هم گوش دارن.", "Caution. Good. In this city even the walls have ears."),
                        Line(LEILA, "باشه… ولی اون ول‌کن نیست. خودت دیدی.", "Fine… but she won't let go. You saw her.", MOOD_SAD)))
                )),
            Line(REZA, "حالا کوهستان. کاوه اون‌جاست، و مه از همه‌چیز بدتره.", "Now the mountains. Kaveh is up there, and the fog is worse than anything.")
        ),
        // 7 — Iron
        arrayOf(
            n("— شب. صحرا. نور چراغ‌ها روی شن‌ها —", "— Night. The desert. Headlights across the sand —"),
            Line(LEILA, "کاوه قبلاً تو گاراژ رضا کار می‌کرد. می‌دونستی؟ یه روز رفت و دیگه برنگشت.", "Kaveh used to work in Reza's garage. Did you know? One day he left and never came back."),
            Line(PLAYER, "چرا؟", "Why?"),
            Line(LEILA, "شاهین بهش پول بیشتری داد. رضا هیچ‌وقت اسمش رو نمی‌آره.", "Shahin paid him more. Reza never says his name.", MOOD_SAD)
        ),
        // 8 — Night Rain
        arrayOf(
            n("— شب بارانی در گلرخ. نور نئون‌ها در چاله‌های آب —", "— A rainy night in Golrokh. Neon light in the puddles —"),
            Line(KAVEH, "هی، رفیق. ماشینی که بهت دادم… ترمزهاش رو عوض کن. شاهین تو بارون عمداً جلوی آدم ترمز می‌کنه.", "Hey, friend. That car I gave you… change its brakes. Shahin brakes in front of people in the rain on purpose.", cond = "kaveh=2"),
            Line(LEILA, "…کاوه داره کمکمون می‌کنه؟ دنیا داره عوض می‌شه.", "…Kaveh is helping us? The world is changing.", MOOD_SURPRISED, cond = "kaveh=2"),
            Line(LEILA, "این اولین باره که شاهین شخصاً پیدا می‌شه. آروم بمون. هر کاری کرد، تو جواب نده.", "This is the first time Shahin shows up in person. Stay calm. Whatever he does, don't answer.")
        ),
        // 9 — The Big Chase
        arrayOf(
            n("— پیام بی‌سیم. صدای مهتاب —", "— A radio message. Mahtab's voice —"),
            Line(MAHTAB, "پیامت رسید. اگه راست بگی، کمکت می‌کنم. ولی امشب باید جلوی همکارهام فرار کنی — شاهین آدم‌هایی تو اداره داره.", "Got your message. If you're telling the truth, I'll help you. But tonight you have to escape my colleagues — Shahin has people inside.", cond = "mahtab=1"),
            Line(LEILA, "مهتاب نقشه‌ی تعقیب رو برامون فرستاده. یعنی… باور کرده!", "Mahtab sent us the chase plan. That means… she believes us!", MOOD_HAPPY, cond = "mahtab=1"),
            Line(LEILA, "پلیس کل منطقه رو بسته. یکی به مهتاب گفته ما امشب این‌جاییم… حدس بزن کی؟", "Police have sealed the whole zone. Someone told Mahtab we'd be here tonight… guess who?", MOOD_ANGRY, cond = "mahtab=2")
        ),
        // 10 — Industrial Drift
        arrayOf(
            n("— گاراژ. ساعت سه صبح —", "— The garage. Three in the morning —"),
            Line(REZA, "نمی‌خوابی؟", "Not sleeping?"),
            Line(PLAYER, "نمی‌تونم. اگه ببازم، گاراژت…", "Can't. If I lose, your garage…"),
            Line(REZA, "گوش کن. سی سال این‌جا ماشین درست کردم. ولی چیزی که این‌جا رو گاراژ می‌کنه، آدم‌هاشه. نه دیوارهاش.", "Listen. I've fixed cars here for thirty years. But what makes this place a garage is its people. Not its walls.", MOOD_SAD),
            Line(REZA, "حالا برو دریفت کن. اون‌قدر که ماشین آواز بخونه.", "Now go drift. Until the car sings.", MOOD_HAPPY)
        ),
        // 11 — Night Crown
        arrayOf(
            n("— نیمه‌شب. پای کوه. طوفان شروع شده —", "— Midnight. The foot of the mountain. The storm has started —"),
            Line(NIMA, "نمی‌تونستم از دستش بدم. شاهین تو پیچ سوم همیشه از داخل می‌پیچه. جاش رو ببند.", "Couldn't miss this. Shahin always takes the third bend on the inside. Close that line.", cond = "nima=1"),
            Line(KAVEH, "آهن اومده تماشا. ببر، تازه‌کار.", "Iron came to watch. Win it, rookie.", MOOD_SMIRK, cond = "kaveh=2"),
            Line(MAHTAB, "جاده‌ی پایین رو بستم که کسی وارد مسیر نشه. امشب فقط شما دو نفرید.", "I closed the lower road so nobody gets on the track. Tonight it's just the two of you.", cond = "mahtab=1"),
            Line(LEILA, "همه اومدن… برای تو.", "Everyone came… for you.", MOOD_HAPPY)
        )
    )

    private val AFTER: Array<Array<Line>> = arrayOf(
        // after 0
        arrayOf(
            n("— گاراژ. رضا آچار را آرام روی میز می‌گذارد —", "— The garage. Reza sets his wrench down gently on the bench —"),
            Line(LEILA, "دیدی؟ آچار رو آروم گذاشت!", "See? He put the wrench down gently!", MOOD_HAPPY),
            Line(REZA, "ساکت لیلا.", "Quiet, Leila.", MOOD_SMIRK),
            Line(REZA, "پول اولت رو گرفتی. خرجش نکن — ماشین بهتر بخر، نه لباس.", "You got your first money. Don't waste it — buy a better car, not clothes.", cond = "why=1"),
            Line(REZA, "رانندگی‌ت عشق داره. حالا باید بهش نظم بدیم.", "Your driving has love in it. Now we give it discipline.", cond = "why=2"),
            Line(REZA, "گفتی اومدی کمک. امروز نشون دادی جدی بودی.", "You said you came to help. Today you showed you meant it.", cond = "why=3")
        ),
        // after 1
        arrayOf(
            Line(LEILA, "امتیازت الان روی تابلوی گروه‌های خیابونیه. سه نفر پرسیدن تو کی هستی.", "Your score is on the street crews' board now. Three people asked who you are.", MOOD_HAPPY),
            Line(REZA, "شهرت مثل نیترو می‌مونه. زود تموم می‌شه و اگه بی‌موقع بزنی، می‌زنی به دیوار.", "Fame is like nitro. It runs out fast, and if you hit it at the wrong time you hit the wall.")
        ),
        // after 2
        arrayOf(
            Line(NIMA, "(پیام) «فردا شب، خیابون اصلی. فقط من و تو.»", "(message) \"Tomorrow night, main street. Just you and me.\"", MOOD_SMIRK),
            Line(REZA, "شروع شد.", "Here we go.")
        ),
        // after 3: what do you do with Nima?
        arrayOf(
            n("— نیما کنار ماشینش ایستاده. جمعیت ساکت شده —", "— Nima stands by his car. The crowd has gone quiet —"),
            Line(NIMA, "خب؟ بگو دیگه. همه منتظرن مسخره‌م کنی.", "Well? Say it. Everyone's waiting for you to laugh at me.", MOOD_SAD,
                choices = arrayOf(
                    Choice("دستم رو دراز می‌کنم: «مسابقهٔ خوبی بود، سایه.»", "I offer my hand: \"Good race, Shadow.\"", "nima", 1, arrayOf(
                        Line(NIMA, "…تو عجیبی. باشه. یادم می‌مونه.", "…You're strange. Fine. I'll remember this.", MOOD_SURPRISED))),
                    Choice("«سایه؟ بیشتر شبیه خاموشی بودی.»", "\"Shadow? More like a blackout.\"", "nima", 2, arrayOf(
                        Line(NIMA, "خوش بگذره. این شهر کوچیکه… دوباره همدیگه رو می‌بینیم.", "Enjoy it. This city is small… we'll meet again.", MOOD_ANGRY)))
                )),
            Line(REZA, "حالا شهر مال توئه. ولی تاج شب بیرون شهر زندگی می‌کنه.", "Now the city's yours. But the Night Crown lives outside it.")
        ),
        // after 4
        arrayOf(
            Line(LEILA, "دریفت‌کارها یه اسم دادن: «سروان مهتاب». گفتن مواظب باش، پلیس دنبال هر کسیه که اسم شاهین رو بیاره.", "The drifters gave us a name: \"Captain Mahtab\". They said be careful — the police follow anyone who mentions Shahin."),
            Line(PLAYER, "پلیس؟ ما که کاری نکردیم.", "Police? We didn't do anything."),
            Line(LEILA, "از نظر اون، هر کی شب مسابقه بده، یکی از اوناست.", "To her, anyone who races at night is one of them.")
        ),
        // after 5
        arrayOf(
            Line(LEILA, "گمشون کردی! قلبم داشت وایمیستاد.", "You lost them! My heart almost stopped.", MOOD_HAPPY),
            Line(REZA, "مهتاب پلاکت رو دیده. از این به بعد هر کاری بکنی، اون می‌دونه.", "Mahtab saw your plate. From now on, whatever you do, she'll know.")
        ),
        // after 6
        arrayOf(
            Line(KAVEH, "(روی بی‌سیم) «تو مه بد نبودی. ولی تو صحرا، ماشین من حرف آخر رو می‌زنه.»", "(over the radio) \"Not bad in the fog. But in the desert, my car has the last word.\"", MOOD_SMIRK),
            Line(REZA, "کاوه… هنوز همون‌قدر پرحرفه.", "Kaveh… still talks too much.", MOOD_SAD)
        ),
        // after 7: Kaveh's car
        arrayOf(
            n("— کاوه کلید ماشینش را روی کاپوت می‌گذارد —", "— Kaveh puts his car key on the hood —"),
            Line(KAVEH, "شرط شرطه. کلید مال تو.", "A bet is a bet. The key is yours.", MOOD_SAD,
                choices = arrayOf(
                    Choice("کلید رو برمی‌دارم. «قانون خیابونه.»", "I take the key. \"Street rules.\"", "kaveh", 1, arrayOf(
                        Line(KAVEH, "…حق داری. خودم همین قانون رو گذاشتم.", "…Fair. I made that rule myself.", MOOD_SAD))),
                    Choice("«ماشینت رو نگه دار. فقط تمیز مسابقه بده، و برگرد پیش رضا.»", "\"Keep your car. Just race clean — and go see Reza.\"", "kaveh", 2, arrayOf(
                        Line(KAVEH, "…تو واقعاً شاگرد رضایی. همون دیوونگی. (کلید یدک رو بهت می‌ده) این یکی مال توئه، به‌عنوان رفیق.", "…You really are Reza's student. Same madness. (hands you the spare key) This one's yours — as a friend.", MOOD_HAPPY)))
                ))
        ),
        // after 8
        arrayOf(
            Line(SHAHIN, "(از پشت شیشهٔ دودی) «رضا خوب انتخاب کرده. حیف که فصل داره تموم می‌شه.»", "(behind tinted glass) \"Reza chose well. Shame the season is ending.\"", MOOD_SMIRK),
            Line(LEILA, "حرف‌هاش رو باور نکن. ترسیده.", "Don't believe him. He's scared.")
        ),
        // after 9
        arrayOf(
            Line(MAHTAB, "تو برای شاهین کار نمی‌کنی. حالا مطمئنم. مسابقهٔ آخر رو ببر — بقیه‌ش با من.", "You don't work for Shahin. Now I'm sure. Win the last race — leave the rest to me.", cond = "mahtab=1"),
            Line(MAHTAB, "…باشه. شاید اشتباه کرده باشم. ولی هنوز زیر نظرتم.", "…Fine. Maybe I was wrong. But I'm still watching you.", cond = "mahtab=2"),
            Line(LEILA, "یه قدم مونده.", "One step left.")
        ),
        // after 10
        arrayOf(
            Line(REZA, "ماشین آواز خوند. شنیدم.", "The car sang. I heard it.", MOOD_HAPPY),
            Line(LEILA, "پیام از شاهین: «فردا شب. کوهستان. برنده همه‌چیز رو می‌بره.»", "Message from Shahin: \"Tomorrow night. The mountain. Winner takes everything.\"")
        ),
        // after 11 (before the epilogue)
        arrayOf(
            n("— طوفان آرام شده. شاهین از ماشینش پیاده می‌شود —", "— The storm has calmed. Shahin steps out of his car —"),
            Line(SHAHIN, "سی سال کسی تو تاریکی از من جلو نزده بود. رضا… راننده‌ی خوبی پیدا کردی.", "For thirty years nobody passed me in the dark. Reza… you found a good driver.", MOOD_SAD),
            Line(REZA, "من پیداش نکردم. خودش اومد.", "I didn't find them. They came on their own.", MOOD_HAPPY),
            Line(NIMA, "دیدین؟ گفتم سایه‌ها دنبال نورن!", "See? I said shadows follow the light!", MOOD_HAPPY, cond = "nima=1"),
            Line(KAVEH, "آهن هم خم شد. فقط یه بار، فقط برای تو.", "Iron bent after all. Just once, just for you.", MOOD_SMIRK, cond = "kaveh=2")
        )
    )
}
