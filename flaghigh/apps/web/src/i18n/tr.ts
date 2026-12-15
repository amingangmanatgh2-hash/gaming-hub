/** Türkçe (Turkish) — core flows translated; needs human review. */
import type { DeepPartial } from './types.ts';
import type { Translation } from './fa.ts';

export const tr: DeepPartial<Translation> = {
  meta: { title: 'FlagHigh — Şehrinin bayrağını yükseltme küresel yarışması', description: 'Şehrinin bayrağını canlı küresel bir yarışmada yükselt. Şehirler, ülkeler, takımlar ve kullanıcılar gerçek bir dünya haritasında yarışır.' },
  nav: { home: 'Dünya haritası', leaderboard: 'Sıralama', challenges: 'Yarışmalar', about: 'Hakkında', rules: 'Kurallar', privacy: 'Gizlilik', terms: 'Şartlar', settings: 'Ayarlar', panel: 'Yönetim paneli', signIn: 'Giriş / Kayıt', signOut: 'Çıkış', profile: 'Profilim', search: 'Ara', menu: 'Menü', close: 'Kapat', language: 'Dil' },
  common: { loading: 'Yükleniyor…', error: 'Bir şeyler ters gitti', retry: 'Tekrar dene', empty: 'Henüz gösterilecek bir şey yok', points: 'puan', point: 'puan', score: 'Puan', rank: 'Sıra', city: 'Şehir', country: 'Ülke', team: 'Takım', user: 'Kullanıcı', cities: 'Şehirler', countries: 'Ülkeler', teams: 'Takımlar', users: 'Kullanıcılar', population: 'Nüfus', capital: 'Başkent', save: 'Kaydet', cancel: 'İptal', confirm: 'Onayla', delete: 'Sil', edit: 'Düzenle', back: 'Geri', more: 'Daha fazla', viewAll: 'Tümünü gör', copyLink: 'Bağlantıyı kopyala', share: 'Paylaş', copied: 'Kopyalandı!', zero: 'Puan yok', lastEvent: 'Son katılım' },
  home: {
    heroTitle: 'Şehrinin bayrağını yükselt', heroSubtitle: 'Her geçerli katılım şehrine bir puan kazandırır — şehirler, ülkeler, takımlar ve kullanıcılar canlı bir küresel yarışta.',
    ctaExplore: 'Haritayı keşfet', ctaLeaderboard: 'Canlı sıralama', ctaParticipate: 'Katıl',
    searchPlaceholder: 'Ülke veya şehir ara…', searchHint: 'Aramak için ülke veya şehir adı yazın',
    mapTitle: 'Dünya haritası', mapHint: 'Haritadan bir ülkeye tıklayın veya aramayı kullanın',
    resetView: 'Dünya görünümü', zoomIn: 'Yakınlaştır', zoomOut: 'Uzaklaştır', legendTitle: 'Puan göstergesi', legendZero: 'Puan yok', legendLow: 'Düşük', legendHigh: 'Yüksek',
    statsTitle: 'Yarış bir bakışta', statsCities: 'Şehir', statsCountries: 'Ülke', statsTeams: 'Takım', statsUsers: 'Kullanıcı', statsEvents: 'Geçerli katılım', stats24h: 'Son 24 saatte katılım',
    topCountriesTitle: 'Önde gelen ülkeler', topCitiesTitle: 'Önde gelen şehirler', activeChallengeTitle: 'Aktif yarışma', noChallenge: 'Şu anda aktif bir yarışma yok',
    howTitle: 'Nasıl çalışır', how1Title: 'Şehrini seç', how1Body: 'Haritayı keşfet veya şehrini adıyla ara.', how2Title: 'Katıl', how2Body: 'Şehrinin bayrağını yükseltmek için her 4 saatte bir geçerli katılım kaydet.', how3Title: 'Yarışı takip et', how3Body: 'Şehrini, ülkeni, takımını ve kendini sıralamalarda gör.',
    errorMap: 'Harita verileri yüklenemedi', retryMap: 'Haritayı yeniden yüklemeyi dene',
  },
  map: { selectCountry: 'Seçilen ülke', citiesIn: 'Şehirleri:', noCities: 'Bu ülke için henüz şehir kaydedilmedi', openCountry: 'Ülke sayfası', openCity: 'Şehir sayfası', loadingMap: 'Harita hazırlanıyor…', mapUnavailable: 'Harita görünümü kullanılamıyor; listeyi ve aramayı kullanın', listView: 'Liste görünümü', filterAll: 'Tüm ülkeler', zeroScore: 'Puan yok' },
  leaderboard: {
    title: 'Sıralama', subtitle: 'Sunucu tarafından doğrulanmış puanlara göre canlı sıralama', tabs: { cities: 'Şehirler', countries: 'Ülkeler', teams: 'Takımlar', users: 'Kullanıcılar' },
    columns: { rank: 'Sıra', name: 'Ad', score: 'Puan', country: 'Ülke', members: 'Üyeler', city: 'Memleket şehri' },
    empty: 'Henüz puan kaydedilmedi — ilk sen ol!', searchPlaceholder: 'Ada göre filtrele…', noMatch: 'Filtreyle eşleşen sonuç yok', cachedNote: 'Sonuçlar birkaç saniye gecikmeli olabilir',
  },
  city: {
    title: 'Şehir', country: 'Ülke', rank: 'Küresel şehir sırası', score: 'Şehir puanı', participate: 'Bu şehrin bayrağını yükselt',
    cooldownTitle: 'Sonraki katılıma kadar bekleme', nextEligible: 'Sonraki katılım:', signInToParticipate: 'Katılmak için giriş yapın',
    participating: 'Kaydediliyor…', successTitle: 'Bayrak yükseldi!', successBody: 'Puanın kaydedildi ve şehrin bayrağı yükseldi.', cooldownRejected: 'Hâlâ bekleme süresindesin',
    cooldownHint: 'Her kullanıcı her 4 saatte bir geçerli katılım kaydedebilir.', recentActivity: 'Son etkinlik', noActivity: 'Henüz etkinlik yok', population: 'Nüfus', notFound: 'Şehir bulunamadı', otherCities: 'Bu ülkedeki şehirler', errorParticipate: 'Katılım kaydedilemedi',
  },
  country: { title: 'Ülke', rank: 'Küresel ülke sırası', score: 'Ülke puanı', cities: 'Bu ülkedeki şehirler', capital: 'Başkent', region: 'Bölge', subregion: 'Alt bölge', area: 'Yüzölçümü', noCities: 'Henüz şehir kaydedilmedi', notFound: 'Ülke bulunamadı', totalCities: 'Sistemdeki şehirler' },
  team: {
    title: 'Takım', members: 'Üyeler', owner: 'Sahip', admin: 'Yönetici', member: 'Üye', role: 'Rol', joinedAt: 'Katılma',
    create: 'Takım oluştur', createTitle: 'Yeni takım oluştur', name: 'Takım adı', description: 'Açıklama', homeCity: 'Memleket şehri', homeCityNone: 'Memleket şehri yok',
    invite: 'Kullanıcı davet et', inviteUsername: 'Davet edilecek kullanıcı adı', inviteSent: 'Davet gönderildi', invitations: 'Bekleyen davetler', accept: 'Kabul et', reject: 'Reddet', leave: 'Takımdan ayrıl',
    noTeam: 'Henüz bir takımda değilsin', myTeam: 'Takımım', history: 'Üyelik geçmişi', score: 'Takım puanı', rank: 'Küresel takım sırası', notFound: 'Takım bulunamadı',
    alreadyInTeam: 'Zaten bir takımdasın; önce ayrıl.',
  },
  profile: { title: 'Kullanıcı profili', joined: 'Katılma', homeCity: 'Memleket şehri', badges: 'Rozetler', history: 'Katılım geçmişi', team: 'Takım', noTeam: 'Takım yok', score: 'Toplam puan', rank: 'Kullanıcı sırası', private: 'Bu profil gizli', notFound: 'Kullanıcı bulunamadı', noBadges: 'Henüz rozet yok' },
  challenges: {
    title: 'Yarışmalar', subtitle: 'Şehirler, ülkeler, takımlar ve kullanıcılar arasında süreli yarışmalar', tabs: { all: 'Tümü', active: 'Aktif', upcoming: 'Yaklaşan', completed: 'Tamamlanan' },
    status: { active: 'Aktif', upcoming: 'Yaklaşan', completed: 'Tamamlandı', cancelled: 'İptal edildi' }, kind: { city: 'Şehir - şehir', country: 'Ülke - ülke', team: 'Takım - takım', user: 'Kullanıcı - kullanıcı' },
    startsAt: 'Başlangıç', endsAt: 'Bitiş', countdown: 'Kalan süre', join: 'Yarışmaya katıl', joined: 'Bu yarışmadasın', standings: 'Yarışma sıralaması', empty: 'Yarışma yok', notFound: 'Yarışma bulunamadı', progress: 'Bu yarışmadaki puanın',
    notes: 'Yalnızca yarışma penceresi içindeki geçerli katılımlar sayılır; önceki puanlar asla eklenmez.',
  },
  settings: {
    title: 'Ayarlar', account: 'Hesap', profile: 'Profil', language: 'Dil', privacy: 'Gizlilik', notifications: 'Bildirimler',
    displayName: 'Görünen ad', bio: 'Kısa biyografi', homeCity: 'Memleket şehri', searchCity: 'Şehir ara…', noCity: 'Memleket şehri yok',
    isPublic: 'Profilimi kullanıcı sıralamasında göster', showActivity: 'Etkinlik geçmişini herkese açık profilde göster', notifyEmail: 'E-posta bildirimleri (ileride)', saved: 'Ayarlar kaydedildi',
    signInRequired: 'Ayarları değiştirmek için giriş yapın', signOut: 'Çıkış', avatar: 'Profil resmi', avatarUpload: 'Resim yükle', avatarUploaded: 'Resim yüklendi', avatarHint: 'PNG, JPEG veya WebP — en fazla 512 KB ve 1024×1024 px',
  },
  auth: {
    signInTitle: 'Giriş yap veya kayıt ol', email: 'E-posta', emailPlaceholder: 'name@example.com', sendCode: 'Doğrulama kodu gönder', sending: 'Gönderiliyor…',
    code: '6 haneli kod', codePlaceholder: '123456', verify: 'Doğrula ve giriş yap', verifying: 'Kontrol ediliyor…', username: 'Kullanıcı adı', usernamePlaceholder: '3+ karakter: a-z, 0-9, _',
    displayName: 'Görünen ad (isteğe bağlı)', sentTitle: 'Doğrulama kodu gönderildi', sentBody: 'E-postanı kontrol et ve 6 haneli kodu gir.',
    errorCode: 'Kod yanlış veya süresi dolmuş', welcomeBack: 'Tekrar hoş geldin!', welcomeNew: 'Hesap oluşturuldu; hoş geldin!', changeEmail: 'E-postayı değiştir', resend: 'Kodu tekrar gönder',
    invalidEmail: 'Geçerli bir e-posta gir', invalidUsername: 'Kullanıcı adı 3-24 karakter olmalı', usernameTaken: 'Bu kullanıcı adı alınmış', rateLimited: 'Çok fazla istek; biraz bekle',
  },
  about: { title: 'FlagHigh hakkında', p1: 'FlagHigh canlı bir küresel yarışmadır: her geçerli katılım seçilen şehre bir puan verir ve bayrağını dünya haritasında daha belirgin yapar.', principlesTitle: 'İlkelerimiz', disclaimer: 'Bu teknik bir projedir ve hiçbir hukuki sertifika iddia etmez; gizlilik ve şartlar sayfaları hukuki inceleme gerektiren şablonlardır.' },
  rules: {
    title: 'Yarışma kuralları', intro: 'Bu kurallar sunucuda uygulanır ve her puan kabul edilen geçerli olaylara dayanır.',
    sections: [
      { h: 'Geçerli katılım', p: 'Doğrulanmış her kayıtlı kullanıcı her 4 saatte (14.400 saniye) bir geçerli katılım kaydedebilir. Sınır veritabanında ve sunucu işleminde uygulanır.' },
      { h: 'Puanlama', p: 'Şehir: geçerli olay sayısı. Ülke: şehirlerinin toplamı. Kullanıcı: senin geçerli olayların. Takım: kabul anında üyelerin geçerli olayları.' },
      { h: 'Takımlar', p: 'Bir kullanıcı yalnızca bir aktif takımda olabilir. Takım değiştirmek eski puanları taşımaz.' },
      { h: 'Yarışmalar', p: 'Yalnızca yarışma penceresindeki geçerli olaylar sayılır; nihai sonuçlar anlık görüntü olarak saklanır.' },
    ],
  },
  privacy: { title: 'Gizlilik', intro: 'Bu, gerçek kullanımdan önce hukuk uzmanınca incelenmesi gereken bir şablondur.', sections: [{ h: 'Sakladığımız veriler', p: 'E-posta, kullanıcı adı, dil ve ayarlar; katılım olayları. Ham IP adresi kalıcı olarak asla saklanmaz.' }, { h: 'Göstermediklerimiz', p: 'E-postan herkese açık profillerde veya sıralamalarda asla görünmez.' }, { h: 'Çerezler', p: 'Oturum için HttpOnly çerez ve formlar için CSRF çerezi kullanılır.' }] },
  terms: { title: 'Kullanım şartları', intro: 'Bu, hukuki inceleme gerektiren bir şablondur.', sections: [{ h: 'Hizmet', p: 'FlagHigh geçerli katılımlar için halka açık bir yarışma platformudur.' }, { h: 'Hesap', p: 'E-postanın ve cihazının güvenliğinden sen sorumlusun.' }, { h: 'Davranış', p: 'İstismar içeren içerik, otomasyon ve sisteme saldırı girişimleri yasaktır.' }] },
  footer: { tagline: 'Şehrinin bayrağını yükseltme küresel yarışması', dataCredit: 'Veri: Natural Earth · GeoNames · world-countries · flag-icons', legalNote: 'Hukuki metinler şablondur ve inceleme gerektirir.', rights: 'Tüm hakları saklıdır.' },
  errors: { network: 'Sunucuya ulaşılamadı. Bağlantını kontrol et.', unauthorized: 'Önce giriş yapmalısın.', forbidden: 'Bu işlem için iznin yok.', notFound: 'Öğe bulunamadı.', rateLimited: 'Çok fazla istek; biraz bekle.', cooldown: 'Hâlâ 4 saatlik bekleme süresindesin.', captcha: 'Bot doğrulaması başarısız.', anonymousDisabled: 'Anonim katılım kapalı; giriş yap.', server: 'Sunucu hatası; sonra tekrar dene.', validation: 'Geçersiz giriş.', retry: 'Tekrar dene' },
};
