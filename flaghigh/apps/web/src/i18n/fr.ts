/** Français (French) — core flows translated; needs human review. */
import type { DeepPartial } from './types.ts';
import type { Translation } from './fa.ts';

export const fr: DeepPartial<Translation> = {
  meta: { title: 'FlagHigh — La compétition mondiale pour hisser le drapeau de votre ville', description: 'Hissez le drapeau de votre ville dans une compétition mondiale en direct. Villes, pays, équipes et utilisateurs s’affrontent sur une vraie carte du monde.' },
  nav: { home: 'Carte mondiale', leaderboard: 'Classement', challenges: 'Défis', about: 'À propos', rules: 'Règles', privacy: 'Confidentialité', terms: 'Conditions', settings: 'Paramètres', panel: 'Panneau d’administration', signIn: 'Connexion / Inscription', signOut: 'Déconnexion', profile: 'Mon profil', search: 'Rechercher', menu: 'Menu', close: 'Fermer', language: 'Langue' },
  common: { loading: 'Chargement…', error: 'Une erreur est survenue', retry: 'Réessayer', empty: 'Rien à afficher pour l’instant', points: 'points', point: 'point', score: 'Score', rank: 'Rang', city: 'Ville', country: 'Pays', team: 'Équipe', user: 'Utilisateur', cities: 'Villes', countries: 'Pays', teams: 'Équipes', users: 'Utilisateurs', population: 'Population', capital: 'Capitale', save: 'Enregistrer', cancel: 'Annuler', confirm: 'Confirmer', delete: 'Supprimer', edit: 'Modifier', back: 'Retour', more: 'Plus', viewAll: 'Tout voir', copyLink: 'Copier le lien', share: 'Partager', copied: 'Copié !', zero: 'Aucun score', lastEvent: 'Dernière participation' },
  home: {
    heroTitle: 'Hissez le drapeau de votre ville', heroSubtitle: 'Chaque participation valide ajoute un point à votre ville — villes, pays, équipes et utilisateurs s’affrontent dans une course mondiale en direct.',
    ctaExplore: 'Explorer la carte', ctaLeaderboard: 'Classement en direct', ctaParticipate: 'Participer',
    searchPlaceholder: 'Rechercher un pays ou une ville…', searchHint: 'Tapez le nom d’un pays ou d’une ville',
    mapTitle: 'Carte mondiale', mapHint: 'Cliquez sur un pays de la carte ou utilisez la recherche',
    resetView: 'Vue mondiale', zoomIn: 'Zoom avant', zoomOut: 'Zoom arrière', legendTitle: 'Légende des scores', legendZero: 'Aucun score', legendLow: 'Faible', legendHigh: 'Élevé',
    statsTitle: 'La course en un coup d’œil', statsCities: 'Villes', statsCountries: 'Pays', statsTeams: 'Équipes', statsUsers: 'Utilisateurs', statsEvents: 'Participations valides', stats24h: 'Participations en 24 h',
    topCountriesTitle: 'Pays en tête', topCitiesTitle: 'Villes en tête', activeChallengeTitle: 'Défi actif', noChallenge: 'Aucun défi actif pour le moment',
    howTitle: 'Comment ça marche', how1Title: 'Choisissez votre ville', how1Body: 'Explorez la carte ou recherchez votre ville.', how2Title: 'Participez', how2Body: 'Enregistrez une participation valide toutes les 4 heures pour hisser le drapeau de votre ville.', how3Title: 'Suivez la course', how3Body: 'Consultez votre ville, votre pays, votre équipe et vous-même dans les classements.',
    errorMap: 'Impossible de charger les données de la carte', retryMap: 'Réessayer le chargement de la carte',
  },
  map: { selectCountry: 'Pays sélectionné', citiesIn: 'Villes en', noCities: 'Aucune ville enregistrée pour ce pays', openCountry: 'Page du pays', openCity: 'Page de la ville', loadingMap: 'Préparation de la carte…', mapUnavailable: 'La carte n’est pas disponible ; utilisez la liste et la recherche', listView: 'Vue liste', filterAll: 'Tous les pays', zeroScore: 'Aucun score' },
  leaderboard: {
    title: 'Classement', subtitle: 'Classement en direct basé sur les scores validés par le serveur', tabs: { cities: 'Villes', countries: 'Pays', teams: 'Équipes', users: 'Utilisateurs' },
    columns: { rank: 'Rang', name: 'Nom', score: 'Score', country: 'Pays', members: 'Membres', city: 'Ville d’origine' },
    empty: 'Aucun point enregistré — soyez le premier !', searchPlaceholder: 'Filtrer par nom…', noMatch: 'Aucun résultat ne correspond au filtre', cachedNote: 'Les résultats peuvent être retardés de quelques secondes',
  },
  city: {
    title: 'Ville', country: 'Pays', rank: 'Rang mondial des villes', score: 'Score de la ville', participate: 'Hisser le drapeau de cette ville',
    cooldownTitle: 'Attente avant la prochaine participation', nextEligible: 'Prochaine participation dans', signInToParticipate: 'Connectez-vous pour participer',
    participating: 'Enregistrement…', successTitle: 'Drapeau hissé !', successBody: 'Votre point a été enregistré et le drapeau de la ville est monté.', cooldownRejected: 'Vous êtes encore dans la période d’attente',
    cooldownHint: 'Chaque utilisateur peut enregistrer une participation valide toutes les 4 heures.', recentActivity: 'Activité récente', noActivity: 'Aucune activité enregistrée', population: 'Population', notFound: 'Ville introuvable', otherCities: 'Villes de ce pays', errorParticipate: 'La participation n’a pas pu être enregistrée',
  },
  country: { title: 'Pays', rank: 'Rang mondial des pays', score: 'Score du pays', cities: 'Villes de ce pays', capital: 'Capitale', region: 'Région', subregion: 'Sous-région', area: 'Superficie', noCities: 'Aucune ville enregistrée', notFound: 'Pays introuvable', totalCities: 'Villes dans le système' },
  team: {
    title: 'Équipe', members: 'Membres', owner: 'Propriétaire', admin: 'Administrateur', member: 'Membre', role: 'Rôle', joinedAt: 'A rejoint',
    create: 'Créer une équipe', createTitle: 'Créer une nouvelle équipe', name: 'Nom de l’équipe', description: 'Description', homeCity: 'Ville d’origine', homeCityNone: 'Aucune ville d’origine',
    invite: 'Inviter un utilisateur', inviteUsername: 'Nom d’utilisateur à inviter', inviteSent: 'Invitation envoyée', invitations: 'Invitations en attente', accept: 'Accepter', reject: 'Refuser', leave: 'Quitter l’équipe',
    noTeam: 'Vous n’êtes dans aucune équipe', myTeam: 'Mon équipe', history: 'Historique des adhésions', score: 'Score de l’équipe', rank: 'Rang mondial des équipes', notFound: 'Équipe introuvable',
    alreadyInTeam: 'Vous êtes déjà dans une équipe ; quittez-la d’abord.',
  },
  profile: { title: 'Profil utilisateur', joined: 'Inscrit le', homeCity: 'Ville d’origine', badges: 'Badges', history: 'Historique des participations', team: 'Équipe', noTeam: 'Aucune équipe', score: 'Score total', rank: 'Rang des utilisateurs', private: 'Ce profil est privé', notFound: 'Utilisateur introuvable', noBadges: 'Aucun badge pour l’instant' },
  challenges: {
    title: 'Défis', subtitle: 'Compétitions chronométrées entre villes, pays, équipes et utilisateurs', tabs: { all: 'Tous', active: 'Actifs', upcoming: 'À venir', completed: 'Terminés' },
    status: { active: 'Actif', upcoming: 'À venir', completed: 'Terminé', cancelled: 'Annulé' }, kind: { city: 'Ville contre ville', country: 'Pays contre pays', team: 'Équipe contre équipe', user: 'Utilisateur contre utilisateur' },
    startsAt: 'Début', endsAt: 'Fin', countdown: 'Temps restant', join: 'Rejoindre le défi', joined: 'Vous participez à ce défi', standings: 'Classement du défi', empty: 'Aucun défi', notFound: 'Défi introuvable', progress: 'Votre score dans ce défi',
    notes: 'Seules les participations valides dans la fenêtre du défi comptent ; les points antérieurs ne sont jamais ajoutés.',
  },
  settings: {
    title: 'Paramètres', account: 'Compte', profile: 'Profil', language: 'Langue', privacy: 'Confidentialité', notifications: 'Notifications',
    displayName: 'Nom affiché', bio: 'Petite biographie', homeCity: 'Ville d’origine', searchCity: 'Rechercher une ville…', noCity: 'Aucune ville d’origine',
    isPublic: 'Afficher mon profil dans le classement des utilisateurs', showActivity: 'Afficher l’historique d’activité sur mon profil public', notifyEmail: 'Notifications par e-mail (à venir)', saved: 'Paramètres enregistrés',
    signInRequired: 'Connectez-vous pour modifier les paramètres', signOut: 'Déconnexion', avatar: 'Image de profil', avatarUpload: 'Téléverser une image', avatarUploaded: 'Image téléversée', avatarHint: 'PNG, JPEG ou WebP — jusqu’à 512 Ko et 1024×1024 px',
  },
  auth: {
    signInTitle: 'Connexion ou inscription', email: 'E-mail', emailPlaceholder: 'name@example.com', sendCode: 'Envoyer le code de vérification', sending: 'Envoi…',
    code: 'Code à 6 chiffres', codePlaceholder: '123456', verify: 'Vérifier et se connecter', verifying: 'Vérification…', username: 'Nom d’utilisateur', usernamePlaceholder: '3+ caractères : a-z, 0-9, _',
    displayName: 'Nom affiché (facultatif)', sentTitle: 'Code de vérification envoyé', sentBody: 'Vérifiez votre e-mail et saisissez le code à 6 chiffres.',
    errorCode: 'Le code est incorrect ou expiré', welcomeBack: 'Bon retour !', welcomeNew: 'Compte créé ; bienvenue !', changeEmail: 'Changer d’e-mail', resend: 'Renvoyer le code',
    invalidEmail: 'Saisissez un e-mail valide', invalidUsername: 'Le nom d’utilisateur doit faire 3 à 24 caractères', usernameTaken: 'Ce nom d’utilisateur est déjà pris', rateLimited: 'Trop de demandes ; patientez un peu',
  },
  about: { title: 'À propos de FlagHigh', p1: 'FlagHigh est une compétition mondiale en direct : chaque participation valide donne un point à la ville choisie et rend son drapeau plus visible sur la carte du monde.', principlesTitle: 'Nos principes', disclaimer: 'Ceci est un projet technique sans prétention de certification juridique ; les pages confidentialité et conditions sont des modèles à faire relire par un juriste.' },
  rules: {
    title: 'Règles de la compétition', intro: 'Ces règles sont appliquées côté serveur et chaque score repose sur des événements valides acceptés.',
    sections: [
      { h: 'Participation valide', p: 'Chaque utilisateur inscrit et vérifié peut enregistrer une participation valide toutes les 4 heures (14 400 secondes). La limite est appliquée dans la base de données et dans la transaction serveur.' },
      { h: 'Calcul des scores', p: 'Ville : nombre d’événements valides. Pays : somme de ses villes. Utilisateur : nombre de vos événements valides. Équipe : événements valides des membres au moment de l’acceptation.' },
      { h: 'Équipes', p: 'Un utilisateur ne peut être que dans une seule équipe active. Changer d’équipe ne déplace jamais les points précédents.' },
      { h: 'Défis', p: 'Seuls les événements valides dans la fenêtre du défi comptent ; les résultats finaux sont conservés sous forme d’instantané.' },
    ],
  },
  privacy: { title: 'Confidentialité', intro: 'Ceci est un modèle qui doit être revu par un professionnel du droit avant une exploitation réelle.', sections: [{ h: 'Données conservées', p: 'E-mail, nom d’utilisateur, langue et paramètres ; événements de participation. L’adresse IP brute n’est jamais stockée durablement.' }, { h: 'Ce que nous n’affichons pas', p: 'Votre e-mail n’apparaît jamais sur les profils publics ni dans les classements.' }, { h: 'Cookies', p: 'Un cookie de session HttpOnly et un cookie CSRF protègent l’authentification et les formulaires.' }] },
  terms: { title: 'Conditions d’utilisation', intro: 'Ceci est un modèle nécessitant une relecture juridique.', sections: [{ h: 'Service', p: 'FlagHigh est une plateforme de compétition publique pour les participations valides.' }, { h: 'Compte', p: 'Vous êtes responsable de la sécurité de votre e-mail et de votre appareil.' }, { h: 'Conduite', p: 'Contenus abusifs, automatisation et tentatives d’intrusion sont interdits.' }] },
  footer: { tagline: 'La compétition mondiale pour hisser le drapeau de votre ville', dataCredit: 'Données : Natural Earth · GeoNames · world-countries · flag-icons', legalNote: 'Les textes juridiques sont des modèles à faire relire.', rights: 'Tous droits réservés.' },
  errors: { network: 'Impossible de joindre le serveur. Vérifiez votre connexion.', unauthorized: 'Vous devez d’abord vous connecter.', forbidden: 'Vous n’avez pas la permission.', notFound: 'Élément introuvable.', rateLimited: 'Trop de demandes ; patientez.', cooldown: 'Vous êtes encore dans l’attente de 4 heures.', captcha: 'La vérification anti-robots a échoué.', anonymousDisabled: 'La participation anonyme est désactivée ; connectez-vous.', server: 'Erreur serveur ; réessayez plus tard.', validation: 'Saisie invalide.', retry: 'Réessayer' },
};
