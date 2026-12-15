/** Deutsch (German) — core flows translated; needs human review. */
import type { DeepPartial } from './types.ts';
import type { Translation } from './fa.ts';

export const de: DeepPartial<Translation> = {
  meta: { title: 'FlagHigh — Der weltweite Wettbewerb um die Flagge deiner Stadt', description: 'Hebe die Flagge deiner Stadt in einem weltweiten Live-Wettbewerb. Städte, Länder, Teams und Nutzer treten auf einer echten Weltkarte an.' },
  nav: { home: 'Weltkarte', leaderboard: 'Rangliste', challenges: 'Wettbewerbe', about: 'Über', rules: 'Regeln', privacy: 'Datenschutz', terms: 'Bedingungen', settings: 'Einstellungen', panel: 'Admin-Bereich', signIn: 'Anmelden / Registrieren', signOut: 'Abmelden', profile: 'Mein Profil', search: 'Suchen', menu: 'Menü', close: 'Schließen', language: 'Sprache' },
  common: { loading: 'Wird geladen…', error: 'Etwas ist schiefgelaufen', retry: 'Erneut versuchen', empty: 'Noch nichts anzuzeigen', points: 'Punkte', point: 'Punkt', score: 'Punkte', rank: 'Platz', city: 'Stadt', country: 'Land', team: 'Team', user: 'Nutzer', cities: 'Städte', countries: 'Länder', teams: 'Teams', users: 'Nutzer', population: 'Bevölkerung', capital: 'Hauptstadt', save: 'Speichern', cancel: 'Abbrechen', confirm: 'Bestätigen', delete: 'Löschen', edit: 'Bearbeiten', back: 'Zurück', more: 'Mehr', viewAll: 'Alle anzeigen', copyLink: 'Link kopieren', share: 'Teilen', copied: 'Kopiert!', zero: 'Keine Punkte', lastEvent: 'Letzte Teilnahme' },
  home: {
    heroTitle: 'Hebe die Flagge deiner Stadt', heroSubtitle: 'Jede gültige Teilnahme bringt deiner Stadt einen Punkt — Städte, Länder, Teams und Nutzer treten in einem weltweiten Live-Rennen an.',
    ctaExplore: 'Karte erkunden', ctaLeaderboard: 'Live-Rangliste', ctaParticipate: 'Teilnehmen',
    searchPlaceholder: 'Land oder Stadt suchen…', searchHint: 'Gib den Namen eines Landes oder einer Stadt ein',
    mapTitle: 'Weltkarte', mapHint: 'Klicke auf ein Land auf der Karte oder nutze die Suche',
    resetView: 'Weltansicht', zoomIn: 'Vergrößern', zoomOut: 'Verkleinern', legendTitle: 'Punkte-Legende', legendZero: 'Keine Punkte', legendLow: 'Niedrig', legendHigh: 'Hoch',
    statsTitle: 'Das Rennen auf einen Blick', statsCities: 'Städte', statsCountries: 'Länder', statsTeams: 'Teams', statsUsers: 'Nutzer', statsEvents: 'Gültige Teilnahmen', stats24h: 'Teilnahmen in 24 Std.',
    topCountriesTitle: 'Führende Länder', topCitiesTitle: 'Führende Städte', activeChallengeTitle: 'Aktiver Wettbewerb', noChallenge: 'Derzeit gibt es keinen aktiven Wettbewerb',
    howTitle: 'So funktioniert es', how1Title: 'Wähle deine Stadt', how1Body: 'Erkunde die Karte oder suche deine Stadt nach Namen.', how2Title: 'Teilnehmen', how2Body: 'Trage alle 4 Stunden eine gültige Teilnahme ein, um die Flagge deiner Stadt zu heben.', how3Title: 'Verfolge das Rennen', how3Body: 'Sieh dir deine Stadt, dein Land, dein Team und dich selbst in den Ranglisten an.',
    errorMap: 'Kartendaten konnten nicht geladen werden', retryMap: 'Karte erneut laden',
  },
  map: { selectCountry: 'Ausgewähltes Land', citiesIn: 'Städte in', noCities: 'Für dieses Land sind noch keine Städte erfasst', openCountry: 'Länderseite', openCity: 'Stadtseite', loadingMap: 'Karte wird vorbereitet…', mapUnavailable: 'Kartenansicht nicht verfügbar; nutze Liste und Suche', listView: 'Listenansicht', filterAll: 'Alle Länder', zeroScore: 'Keine Punkte' },
  leaderboard: {
    title: 'Rangliste', subtitle: 'Live-Rangliste auf Basis serverseitig validierter Punkte', tabs: { cities: 'Städte', countries: 'Länder', teams: 'Teams', users: 'Nutzer' },
    columns: { rank: 'Platz', name: 'Name', score: 'Punkte', country: 'Land', members: 'Mitglieder', city: 'Heimatstadt' },
    empty: 'Noch keine Punkte — sei der Erste!', searchPlaceholder: 'Nach Namen filtern…', noMatch: 'Kein Ergebnis passt zum Filter', cachedNote: 'Ergebnisse können einige Sekunden verzögert sein',
  },
  city: {
    title: 'Stadt', country: 'Land', rank: 'Weltrangliste der Städte', score: 'Punkte der Stadt', participate: 'Flagge dieser Stadt heben',
    cooldownTitle: 'Wartezeit bis zur nächsten Teilnahme', nextEligible: 'Nächste Teilnahme in', signInToParticipate: 'Zum Teilnehmen anmelden',
    participating: 'Wird gespeichert…', successTitle: 'Flagge gehisst!', successBody: 'Dein Punkt wurde gespeichert und die Flagge der Stadt ist gestiegen.', cooldownRejected: 'Du bist noch in der Wartezeit',
    cooldownHint: 'Jeder Nutzer kann alle 4 Stunden eine gültige Teilnahme eintragen.', recentActivity: 'Letzte Aktivität', noActivity: 'Noch keine Aktivität', population: 'Bevölkerung', notFound: 'Stadt nicht gefunden', otherCities: 'Städte dieses Landes', errorParticipate: 'Teilnahme konnte nicht gespeichert werden',
  },
  country: { title: 'Land', rank: 'Weltrangliste der Länder', score: 'Punkte des Landes', cities: 'Städte dieses Landes', capital: 'Hauptstadt', region: 'Region', subregion: 'Subregion', area: 'Fläche', noCities: 'Noch keine Städte erfasst', notFound: 'Land nicht gefunden', totalCities: 'Städte im System' },
  team: {
    title: 'Team', members: 'Mitglieder', owner: 'Inhaber', admin: 'Admin', member: 'Mitglied', role: 'Rolle', joinedAt: 'Beigetreten',
    create: 'Team erstellen', createTitle: 'Neues Team erstellen', name: 'Teamname', description: 'Beschreibung', homeCity: 'Heimatstadt', homeCityNone: 'Keine Heimatstadt',
    invite: 'Nutzer einladen', inviteUsername: 'Einzuladender Nutzername', inviteSent: 'Einladung gesendet', invitations: 'Offene Einladungen', accept: 'Annehmen', reject: 'Ablehnen', leave: 'Team verlassen',
    noTeam: 'Du bist noch in keinem Team', myTeam: 'Mein Team', history: 'Mitgliedschaftsverlauf', score: 'Team-Punkte', rank: 'Weltrangliste der Teams', notFound: 'Team nicht gefunden',
    alreadyInTeam: 'Du bist bereits in einem Team; verlasse es zuerst.',
  },
  profile: { title: 'Nutzerprofil', joined: 'Beigetreten', homeCity: 'Heimatstadt', badges: 'Abzeichen', history: 'Teilnahmeverlauf', team: 'Team', noTeam: 'Kein Team', score: 'Gesamtpunkte', rank: 'Nutzer-Rang', private: 'Dieses Profil ist privat', notFound: 'Nutzer nicht gefunden', noBadges: 'Noch keine Abzeichen' },
  challenges: {
    title: 'Wettbewerbe', subtitle: 'Zeitlich begrenzte Wettkämpfe zwischen Städten, Ländern, Teams und Nutzern', tabs: { all: 'Alle', active: 'Aktiv', upcoming: 'Kommend', completed: 'Beendet' },
    status: { active: 'Aktiv', upcoming: 'Kommend', completed: 'Beendet', cancelled: 'Abgebrochen' }, kind: { city: 'Stadt gegen Stadt', country: 'Land gegen Land', team: 'Team gegen Team', user: 'Nutzer gegen Nutzer' },
    startsAt: 'Beginn', endsAt: 'Ende', countdown: 'Restzeit', join: 'Wettbewerb beitreten', joined: 'Du nimmst teil', standings: 'Wettbewerbsrangliste', empty: 'Keine Wettbewerbe', notFound: 'Wettbewerb nicht gefunden', progress: 'Deine Punkte in diesem Wettbewerb',
    notes: 'Nur gültige Teilnahmen im Zeitfenster des Wettbewerbs zählen; frühere Punkte werden nie addiert.',
  },
  settings: {
    title: 'Einstellungen', account: 'Konto', profile: 'Profil', language: 'Sprache', privacy: 'Datenschutz', notifications: 'Benachrichtigungen',
    displayName: 'Anzeigename', bio: 'Kurze Biografie', homeCity: 'Heimatstadt', searchCity: 'Stadt suchen…', noCity: 'Keine Heimatstadt',
    isPublic: 'Mein Profil in der Nutzer-Rangliste anzeigen', showActivity: 'Aktivitätsverlauf im öffentlichen Profil zeigen', notifyEmail: 'E-Mail-Benachrichtigungen (zukünftig)', saved: 'Einstellungen gespeichert',
    signInRequired: 'Zum Ändern der Einstellungen anmelden', signOut: 'Abmelden', avatar: 'Profilbild', avatarUpload: 'Bild hochladen', avatarUploaded: 'Bild hochgeladen', avatarHint: 'PNG, JPEG oder WebP — bis 512 KB und 1024×1024 px',
  },
  auth: {
    signInTitle: 'Anmelden oder registrieren', email: 'E-Mail', emailPlaceholder: 'name@example.com', sendCode: 'Bestätigungscode senden', sending: 'Wird gesendet…',
    code: '6-stelliger Code', codePlaceholder: '123456', verify: 'Bestätigen und anmelden', verifying: 'Wird geprüft…', username: 'Benutzername', usernamePlaceholder: '3+ Zeichen: a-z, 0-9, _',
    displayName: 'Anzeigename (optional)', sentTitle: 'Bestätigungscode gesendet', sentBody: 'Prüfe deine E-Mail und gib den 6-stelligen Code ein.',
    errorCode: 'Der Code ist falsch oder abgelaufen', welcomeBack: 'Willkommen zurück!', welcomeNew: 'Konto erstellt; willkommen!', changeEmail: 'E-Mail ändern', resend: 'Code erneut senden',
    invalidEmail: 'Gib eine gültige E-Mail ein', invalidUsername: 'Benutzername muss 3 bis 24 Zeichen haben', usernameTaken: 'Dieser Benutzername ist bereits vergeben', rateLimited: 'Zu viele Anfragen; bitte kurz warten',
  },
  about: { title: 'Über FlagHigh', p1: 'FlagHigh ist ein weltweiter Live-Wettbewerb: Jede gültige Teilnahme bringt der gewählten Stadt einen Punkt und macht ihre Flagge auf der Weltkarte sichtbarer.', principlesTitle: 'Unsere Prinzipien', disclaimer: 'Dies ist ein technisches Projekt ohne rechtliche Zertifizierung; Datenschutz- und Bedingungsseiten sind Vorlagen und müssen rechtlich geprüft werden.' },
  rules: {
    title: 'Wettbewerbsregeln', intro: 'Diese Regeln werden serverseitig durchgesetzt und jeder Punkt basiert auf akzeptierten gültigen Ereignissen.',
    sections: [
      { h: 'Gültige Teilnahme', p: 'Jeder verifizierte registrierte Nutzer kann alle 4 Stunden (14.400 Sekunden) eine gültige Teilnahme eintragen. Die Grenze wird in der Datenbank und innerhalb der Server-Transaktion durchgesetzt.' },
      { h: 'Punktevergabe', p: 'Stadt: Anzahl gültiger Ereignisse. Land: Summe seiner Städte. Nutzer: Anzahl deiner gültigen Ereignisse. Team: gültige Ereignisse der Mitglieder zum Zeitpunkt der Annahme.' },
      { h: 'Teams', p: 'Ein Nutzer kann nur in einem aktiven Team sein. Ein Teamwechsel verschiebt frühere Punkte nie.' },
      { h: 'Wettbewerbe', p: 'Nur gültige Ereignisse innerhalb des Wettbewerbsfensters zählen; finale Ergebnisse werden als Momentaufnahme gespeichert.' },
    ],
  },
  privacy: { title: 'Datenschutz', intro: 'Dies ist eine Vorlage, die vor dem echten Betrieb rechtlich geprüft werden muss.', sections: [{ h: 'Gespeicherte Daten', p: 'E-Mail, Benutzername, Sprache und Einstellungen; Teilnahmeereignisse. Rohe IP-Adressen werden nie dauerhaft gespeichert.' }, { h: 'Was wir nie anzeigen', p: 'Deine E-Mail erscheint nie auf öffentlichen Profilen oder Ranglisten.' }, { h: 'Cookies', p: 'Ein HttpOnly-Session-Cookie und ein CSRF-Cookie schützen Anmeldung und Formulare.' }] },
  terms: { title: 'Nutzungsbedingungen', intro: 'Dies ist eine Vorlage, die rechtlich geprüft werden muss.', sections: [{ h: 'Dienst', p: 'FlagHigh ist eine öffentliche Wettbewerbsplattform für gültige Teilnahmen.' }, { h: 'Konto', p: 'Du bist für die Sicherheit deiner E-Mail und deines Geräts verantwortlich.' }, { h: 'Verhalten', p: 'Missbräuchliche Inhalte, Automatisierung und Angriffsversuche sind untersagt.' }] },
  footer: { tagline: 'Der weltweite Wettbewerb um die Flagge deiner Stadt', dataCredit: 'Daten: Natural Earth · GeoNames · world-countries · flag-icons', legalNote: 'Rechtstexte sind Vorlagen und müssen geprüft werden.', rights: 'Alle Rechte vorbehalten.' },
  errors: { network: 'Server nicht erreichbar. Prüfe deine Verbindung.', unauthorized: 'Du musst dich zuerst anmelden.', forbidden: 'Du hast keine Berechtigung.', notFound: 'Element nicht gefunden.', rateLimited: 'Zu viele Anfragen; bitte warten.', cooldown: 'Du bist noch in der 4-Stunden-Wartezeit.', captcha: 'Bot-Prüfung fehlgeschlagen.', anonymousDisabled: 'Anonyme Teilnahme ist deaktiviert; melde dich an.', server: 'Serverfehler; bitte später erneut versuchen.', validation: 'Ungültige Eingabe.', retry: 'Erneut versuchen' },
};
