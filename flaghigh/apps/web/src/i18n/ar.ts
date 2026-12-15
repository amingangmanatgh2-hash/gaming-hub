/** العربية (Arabic, RTL) — core flows translated; needs human review. */
import type { DeepPartial } from './types.ts';
import type { Translation } from './fa.ts';

export const ar: DeepPartial<Translation> = {
  meta: { title: 'فلاغ هاي | FlagHigh — مسابقة عالمية لرفع علم مدينتك', description: 'ارفع علم مدينتك في منافسة عالمية حية. المدن والدول والفرق والمستخدمون يتنافسون على خريطة عالمية حقيقية.' },
  nav: { home: 'خريطة العالم', leaderboard: 'لوحة الصدارة', challenges: 'التحديات', about: 'حول', rules: 'القواعد', privacy: 'الخصوصية', terms: 'الشروط', settings: 'الإعدادات', panel: 'لوحة الإدارة', signIn: 'تسجيل الدخول / حساب جديد', signOut: 'خروج', profile: 'ملفي', search: 'بحث', menu: 'القائمة', close: 'إغلاق', language: 'اللغة' },
  common: { loading: 'جارٍ التحميل…', error: 'حدث خطأ', retry: 'حاول مرة أخرى', empty: 'لا يوجد ما يُعرض بعد', points: 'نقطة', point: 'نقطة', score: 'النقاط', rank: 'الترتيب', city: 'مدينة', country: 'دولة', team: 'فريق', user: 'مستخدم', cities: 'المدن', countries: 'الدول', teams: 'الفرق', users: 'المستخدمون', population: 'السكان', capital: 'العاصمة', save: 'حفظ', cancel: 'إلغاء', confirm: 'تأكيد', delete: 'حذف', edit: 'تعديل', back: 'رجوع', more: 'المزيد', viewAll: 'عرض الكل', copyLink: 'نسخ الرابط', share: 'مشاركة', copied: 'تم النسخ!', zero: 'بلا نقاط', lastEvent: 'آخر مشاركة' },
  home: {
    heroTitle: 'ارفع علم مدينتك', heroSubtitle: 'كل مشاركة صحيحة تضيف نقطة لمدينتك — المدن والدول والفرق والمستخدمون في سباق عالمي حي.',
    ctaExplore: 'استكشف الخريطة', ctaLeaderboard: 'لوحة الصدارة المباشرة', ctaParticipate: 'شارك',
    searchPlaceholder: 'ابحث عن دولة أو مدينة…', searchHint: 'اكتب اسم دولة أو مدينة للبحث',
    mapTitle: 'خريطة العالم', mapHint: 'اضغط على دولة في الخريطة أو استخدم البحث',
    resetView: 'العرض العالمي', zoomIn: 'تكبير', zoomOut: 'تصغير', legendTitle: 'مفتاح النقاط', legendZero: 'بلا نقاط', legendLow: 'منخفض', legendHigh: 'مرتفع',
    statsTitle: 'السباق في لمحة', statsCities: 'مدينة', statsCountries: 'دولة', statsTeams: 'فريق', statsUsers: 'مستخدم', statsEvents: 'مشاركات صحيحة', stats24h: 'مشاركات آخر ٢٤ ساعة',
    topCountriesTitle: 'الدول الرائدة', topCitiesTitle: 'المدن الرائدة', activeChallengeTitle: 'التحدي النشط', noChallenge: 'لا يوجد تحدٍ نشط حالياً',
    howTitle: 'كيف تعمل؟', how1Title: 'اختر مدينتك', how1Body: 'تنقل في الخريطة أو ابحث عن مدينتك.', how2Title: 'شارك', how2Body: 'سجّل مشاركة صحيحة كل ٤ ساعات لرفع علم مدينتك.', how3Title: 'تابع السباق', how3Body: 'شاهد مدينتك ودولتك وفريقك ونفسك في لوحات الصدارة.',
    errorMap: 'تعذر تحميل بيانات الخريطة', retryMap: 'إعادة محاولة تحميل الخريطة',
  },
  map: { selectCountry: 'الدولة المختارة', citiesIn: 'مدن في', noCities: 'لا توجد مدن مسجلة لهذه الدولة بعد', openCountry: 'صفحة الدولة', openCity: 'صفحة المدينة', loadingMap: 'جارٍ تجهيز الخريطة…', mapUnavailable: 'عرض الخريطة غير متاح؛ استخدم القائمة والبحث', listView: 'عرض القائمة', filterAll: 'جميع الدول', zeroScore: 'بلا نقاط' },
  leaderboard: {
    title: 'لوحة الصدارة', subtitle: 'ترتيب مباشر حسب النقاط المعتمدة من الخادم', tabs: { cities: 'المدن', countries: 'الدول', teams: 'الفرق', users: 'المستخدمون' },
    columns: { rank: 'الترتيب', name: 'الاسم', score: 'النقاط', country: 'الدولة', members: 'الأعضاء', city: 'المدينة الأصلية' },
    empty: 'لا توجد نقاط بعد — كن الأول!', searchPlaceholder: 'تصفية بالاسم…', noMatch: 'لا توجد نتيجة مطابقة', cachedNote: 'قد تتأخر النتائج بضع ثوانٍ',
  },
  city: {
    title: 'مدينة', country: 'الدولة', rank: 'الترتيب العالمي للمدن', score: 'نقاط المدينة', participate: 'ارفع علم هذه المدينة',
    cooldownTitle: 'الانتظار حتى المشاركة التالية', nextEligible: 'المشاركة التالية خلال', signInToParticipate: 'سجّل الدخول للمشاركة',
    participating: 'جارٍ التسجيل…', successTitle: 'ارتفع العلم!', successBody: 'تم تسجيل نقطتك وارتفع علم المدينة.', cooldownRejected: 'ما زلت في فترة الانتظار',
    cooldownHint: 'يمكن لكل مستخدم تسجيل مشاركة صحيحة واحدة كل ٤ ساعات.', recentActivity: 'النشاط الأخير', noActivity: 'لا يوجد نشاط بعد',
    population: 'السكان', notFound: 'المدينة غير موجودة', otherCities: 'مدن هذه الدولة', errorParticipate: 'تعذر تسجيل المشاركة',
  },
  country: { title: 'دولة', rank: 'الترتيب العالمي للدول', score: 'نقاط الدولة', cities: 'مدن هذه الدولة', capital: 'العاصمة', region: 'المنطقة', subregion: 'المنطقة الفرعية', area: 'المساحة', noCities: 'لا توجد مدن مسجلة بعد', notFound: 'الدولة غير موجودة', totalCities: 'عدد المدن في النظام' },
  team: {
    title: 'فريق', members: 'الأعضاء', owner: 'المالك', admin: 'مدير', member: 'عضو', role: 'الدور', joinedAt: 'تاريخ الانضمام',
    create: 'إنشاء فريق', createTitle: 'أنشئ فريقاً جديداً', name: 'اسم الفريق', description: 'الوصف', homeCity: 'المدينة الأصلية', homeCityNone: 'بدون مدينة أصلية',
    invite: 'دعوة مستخدم', inviteUsername: 'اسم المستخدم', inviteSent: 'تم إرسال الدعوة', invitations: 'الدعوات المعلقة', accept: 'قبول', reject: 'رفض', leave: 'مغادرة الفريق',
    noTeam: 'لست في أي فريق بعد', myTeam: 'فريقي', history: 'سجل العضوية', score: 'نقاط الفريق', rank: 'الترتيب العالمي للفرق', notFound: 'الفريق غير موجود',
    alreadyInTeam: 'أنت في فريق بالفعل؛ اتركه أولاً.',
  },
  profile: { title: 'ملف المستخدم', joined: 'تاريخ الانضمام', homeCity: 'المدينة الأصلية', badges: 'الشارات', history: 'سجل المشاركات', team: 'الفريق', noTeam: 'بدون فريق', score: 'مجموع النقاط', rank: 'ترتيب المستخدمين', private: 'هذا الملف خاص', notFound: 'المستخدم غير موجود', noBadges: 'لا توجد شارات بعد' },
  challenges: {
    title: 'التحديات', subtitle: 'منافسات مؤقتة بين المدن والدول والفرق والمستخدمين', tabs: { all: 'الكل', active: 'نشط', upcoming: 'قادم', completed: 'منتهي' },
    status: { active: 'نشط', upcoming: 'قادم', completed: 'منتهي', cancelled: 'ملغى' }, kind: { city: 'مدينة ضد مدينة', country: 'دولة ضد دولة', team: 'فريق ضد فريق', user: 'مستخدم ضد مستخدم' },
    startsAt: 'البداية', endsAt: 'النهاية', countdown: 'الوقت المتبقي', join: 'انضم إلى التحدي', joined: 'أنت في هذا التحدي', standings: 'ترتيب التحدي', empty: 'لا توجد تحديات', notFound: 'التحدي غير موجود', progress: 'نقاطك في هذا التحدي',
    notes: 'تُحتسب فقط المشاركات الصحيحة داخل فترة التحدي؛ لا تُضاف النقاط السابقة.',
  },
  settings: {
    title: 'الإعدادات', account: 'الحساب', profile: 'الملف الشخصي', language: 'اللغة', privacy: 'الخصوصية', notifications: 'الإشعارات',
    displayName: 'الاسم المعروض', bio: 'نبذة قصيرة', homeCity: 'المدينة الأصلية', searchCity: 'ابحث عن مدينة…', noCity: 'بدون مدينة أصلية',
    isPublic: 'إظهار ملفي في لوحة صدارة المستخدمين', showActivity: 'إظهار سجل النشاط في ملفي العام', notifyEmail: 'إشعارات البريد (اختياري)', saved: 'تم حفظ الإعدادات',
    signInRequired: 'سجّل الدخول لتغيير الإعدادات', signOut: 'خروج', avatar: 'صورة الملف', avatarUpload: 'رفع صورة', avatarUploaded: 'تم رفع الصورة', avatarHint: 'PNG أو JPEG أو WebP — حتى ٥١٢ كيلوبايت',
  },
  auth: {
    signInTitle: 'تسجيل الدخول أو إنشاء حساب', email: 'البريد الإلكتروني', emailPlaceholder: 'name@example.com', sendCode: 'إرسال رمز التحقق', sending: 'جارٍ الإرسال…',
    code: 'رمز من ٦ أرقام', codePlaceholder: '123456', verify: 'تحقق ودخول', verifying: 'جارٍ التحقق…', username: 'اسم المستخدم', usernamePlaceholder: '٣ أحرف على الأقل: a-z و 0-9 و _',
    displayName: 'الاسم المعروض (اختياري)', sentTitle: 'تم إرسال رمز التحقق', sentBody: 'تحقق من بريدك وأدخل الرمز المكوّن من ٦ أرقام.',
    errorCode: 'الرمز غير صحيح أو منتهي', welcomeBack: 'مرحباً بعودتك!', welcomeNew: 'تم إنشاء الحساب؛ مرحباً!', changeEmail: 'تغيير البريد', resend: 'إعادة إرسال الرمز',
    invalidEmail: 'أدخل بريداً صحيحاً', invalidUsername: 'اسم المستخدم يجب أن يكون ٣ إلى ٢٤ حرفاً', usernameTaken: 'اسم المستخدم مستخدم بالفعل', rateLimited: 'طلبات كثيرة؛ حاول لاحقاً',
  },
  about: { title: 'حول FlagHigh', p1: 'FlagHigh مسابقة عالمية حية: كل مشاركة صحيحة تمنح نقطة للمدينة المختارة وتجعل علمها أكثر بروزاً على الخريطة.', principlesTitle: 'مبادئنا', disclaimer: 'هذا مشروع تقني ولا يقدّم أي شهادة قانونية؛ صفحات الخصوصية والشروط نماذج تحتاج مراجعة قانونية.' },
  rules: {
    title: 'قواعد المنافسة', intro: 'تُطبَّق هذه القواعد على الخادم وكل النقاط مبنية على أحداث صحيحة مقبولة.',
    sections: [
      { h: 'المشاركة الصحيحة', p: 'يمكن لكل مستخدم موثّق تسجيل مشاركة صحيحة واحدة كل ٤ ساعات، ويُطبَّق ذلك في قاعدة البيانات وداخل معاملة الخادم.' },
      { h: 'حساب النقاط', p: 'المدينة: عدد الأحداث الصحيحة. الدولة: مجموع مدنها. المستخدم: عدد أحداثك الصحيحة. الفريق: أحداث الأعضاء الصحيحة لحظة قبول الحدث.' },
      { h: 'الفرق', p: 'لا يمكن للمستخدم أن يكون في أكثر من فريق نشط واحد. تغيير الفريق لا ينقل النقاط السابقة.' },
      { h: 'التحديات', p: 'تُحتسب فقط الأحداث الصحيحة داخل فترة التحدي، وتُحفظ النتائج النهائية كلقطة واحدة.' },
    ],
  },
  privacy: { title: 'الخصوصية', intro: 'هذا نموذج بسيط يجب مراجعته قانونياً قبل التشغيل الفعلي.', sections: [{ h: 'البيانات المحفوظة', p: 'البريد الإلكتروني واسم المستخدم واللغة والإعدادات وأحداث المشاركة. لا يتم تخزين عنوان IP الخام بشكل دائم.' }, { h: 'ما لا نعرضه', p: 'لا يظهر بريدك أبداً في الملفات العامة أو لوحات الصدارة.' }, { h: 'الكوكيز', p: 'نستخدم كوكي جلسة HttpOnly وكوكي CSRF لحماية النماذج.' }] },
  terms: { title: 'شروط الاستخدام', intro: 'هذا نموذج يحتاج مراجعة قانونية.', sections: [{ h: 'الخدمة', p: 'FlagHigh منصة منافسة عامة للمشاركات الصحيحة.' }, { h: 'الحساب', p: 'أنت مسؤول عن أمان بريدك وجهازك.' }, { h: 'السلوك', p: 'المحتوى المسيء أو الأتمتة أو محاولات الاختراق غير مسموحة.' }] },
  footer: { tagline: 'المسابقة العالمية لرفع علم مدينتك', dataCredit: 'البيانات: Natural Earth · GeoNames · world-countries · flag-icons', legalNote: 'النصوص القانونية نماذج تحتاج مراجعة قانونية.', rights: 'جميع الحقوق محفوظة.' },
  errors: { network: 'تعذر الاتصال بالخادم. تحقق من اتصالك.', unauthorized: 'يجب تسجيل الدخول أولاً.', forbidden: 'ليست لديك صلاحية.', notFound: 'العنصر غير موجود.', rateLimited: 'طلبات كثيرة؛ انتظر قليلاً.', cooldown: 'ما زلت في فترة الانتظار ٤ ساعات.', captcha: 'فشل التحقق من الروبوت.', anonymousDisabled: 'المشاركة المجهولة معطّلة؛ سجّل الدخول.', server: 'خطأ في الخادم؛ حاول لاحقاً.', validation: 'مدخلات غير صحيحة.', retry: 'إعادة المحاولة' },
};
