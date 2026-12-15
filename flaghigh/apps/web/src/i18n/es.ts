/** Español (Spanish) — core flows translated; needs human review. */
import type { DeepPartial } from './types.ts';
import type { Translation } from './fa.ts';

export const es: DeepPartial<Translation> = {
  meta: { title: 'FlagHigh — La competición global de izar la bandera de tu ciudad', description: 'Iza la bandera de tu ciudad en una competición global en vivo. Ciudades, países, equipos y usuarios compiten en un mapa mundial real.' },
  nav: { home: 'Mapa mundial', leaderboard: 'Clasificación', challenges: 'Retos', about: 'Acerca de', rules: 'Reglas', privacy: 'Privacidad', terms: 'Términos', settings: 'Ajustes', panel: 'Panel de administración', signIn: 'Iniciar sesión / Registrarse', signOut: 'Cerrar sesión', profile: 'Mi perfil', search: 'Buscar', menu: 'Menú', close: 'Cerrar', language: 'Idioma' },
  common: { loading: 'Cargando…', error: 'Algo salió mal', retry: 'Reintentar', empty: 'Aún no hay nada que mostrar', points: 'puntos', point: 'punto', score: 'Puntuación', rank: 'Puesto', city: 'Ciudad', country: 'País', team: 'Equipo', user: 'Usuario', cities: 'Ciudades', countries: 'Países', teams: 'Equipos', users: 'Usuarios', population: 'Población', capital: 'Capital', save: 'Guardar', cancel: 'Cancelar', confirm: 'Confirmar', delete: 'Eliminar', edit: 'Editar', back: 'Volver', more: 'Más', viewAll: 'Ver todo', copyLink: 'Copiar enlace', share: 'Compartir', copied: '¡Copiado!', zero: 'Sin puntuación', lastEvent: 'Última participación' },
  home: {
    heroTitle: 'Iza la bandera de tu ciudad', heroSubtitle: 'Cada participación válida suma un punto a tu ciudad — ciudades, países, equipos y usuarios compiten en una carrera global en vivo.',
    ctaExplore: 'Explorar el mapa', ctaLeaderboard: 'Clasificación en vivo', ctaParticipate: 'Participar',
    searchPlaceholder: 'Busca un país o ciudad…', searchHint: 'Escribe el nombre de un país o ciudad',
    mapTitle: 'Mapa mundial', mapHint: 'Haz clic en un país del mapa o usa la búsqueda',
    resetView: 'Vista mundial', zoomIn: 'Acercar', zoomOut: 'Alejar', legendTitle: 'Leyenda de puntuación', legendZero: 'Sin puntuación', legendLow: 'Baja', legendHigh: 'Alta',
    statsTitle: 'La carrera de un vistazo', statsCities: 'Ciudades', statsCountries: 'Países', statsTeams: 'Equipos', statsUsers: 'Usuarios', statsEvents: 'Participaciones válidas', stats24h: 'Participaciones en 24 h',
    topCountriesTitle: 'Países líderes', topCitiesTitle: 'Ciudades líderes', activeChallengeTitle: 'Reto activo', noChallenge: 'No hay ningún reto activo ahora',
    howTitle: 'Cómo funciona', how1Title: 'Elige tu ciudad', how1Body: 'Explora el mapa o busca tu ciudad por nombre.', how2Title: 'Participa', how2Body: 'Registra una participación válida cada 4 horas para subir la bandera de tu ciudad.', how3Title: 'Sigue la carrera', how3Body: 'Mira tu ciudad, país, equipo y a ti mismo en las clasificaciones.',
    errorMap: 'No se pudieron cargar los datos del mapa', retryMap: 'Reintentar cargar el mapa',
  },
  map: { selectCountry: 'País seleccionado', citiesIn: 'Ciudades de', noCities: 'Aún no hay ciudades registradas para este país', openCountry: 'Página del país', openCity: 'Página de la ciudad', loadingMap: 'Preparando el mapa…', mapUnavailable: 'La vista de mapa no está disponible; usa la lista y la búsqueda', listView: 'Vista de lista', filterAll: 'Todos los países', zeroScore: 'Sin puntuación' },
  leaderboard: {
    title: 'Clasificación', subtitle: 'Ranking en vivo con puntuaciones validadas por el servidor', tabs: { cities: 'Ciudades', countries: 'Países', teams: 'Equipos', users: 'Usuarios' },
    columns: { rank: 'Puesto', name: 'Nombre', score: 'Puntuación', country: 'País', members: 'Miembros', city: 'Ciudad de origen' },
    empty: '¡Aún no hay puntos registrados — sé el primero!', searchPlaceholder: 'Filtrar por nombre…', noMatch: 'Ningún resultado coincide con el filtro', cachedNote: 'Los resultados pueden retrasarse unos segundos',
  },
  city: {
    title: 'Ciudad', country: 'País', rank: 'Puesto mundial de ciudades', score: 'Puntuación de la ciudad', participate: 'Iza la bandera de esta ciudad',
    cooldownTitle: 'Espera hasta la próxima participación', nextEligible: 'Próxima participación en', signInToParticipate: 'Inicia sesión para participar',
    participating: 'Registrando…', successTitle: '¡Bandera izada!', successBody: 'Tu punto se registró y la bandera de la ciudad subió.', cooldownRejected: 'Todavía estás en el periodo de espera',
    cooldownHint: 'Cada usuario puede registrar una participación válida cada 4 horas.', recentActivity: 'Actividad reciente', noActivity: 'Aún no hay actividad',
    population: 'Población', notFound: 'Ciudad no encontrada', otherCities: 'Ciudades de este país', errorParticipate: 'No se pudo registrar la participación',
  },
  country: { title: 'País', rank: 'Puesto mundial de países', score: 'Puntuación del país', cities: 'Ciudades de este país', capital: 'Capital', region: 'Región', subregion: 'Subregión', area: 'Área', noCities: 'Aún no hay ciudades registradas', notFound: 'País no encontrado', totalCities: 'Ciudades en el sistema' },
  team: {
    title: 'Equipo', members: 'Miembros', owner: 'Propietario', admin: 'Administrador', member: 'Miembro', role: 'Rol', joinedAt: 'Se unió',
    create: 'Crear equipo', createTitle: 'Crea un equipo nuevo', name: 'Nombre del equipo', description: 'Descripción', homeCity: 'Ciudad de origen', homeCityNone: 'Sin ciudad de origen',
    invite: 'Invitar usuario', inviteUsername: 'Usuario a invitar', inviteSent: 'Invitación enviada', invitations: 'Invitaciones pendientes', accept: 'Aceptar', reject: 'Rechazar', leave: 'Salir del equipo',
    noTeam: 'Aún no estás en ningún equipo', myTeam: 'Mi equipo', history: 'Historial de membresía', score: 'Puntuación del equipo', rank: 'Puesto mundial de equipos', notFound: 'Equipo no encontrado',
    alreadyInTeam: 'Ya estás en un equipo; sal primero.',
  },
  profile: { title: 'Perfil de usuario', joined: 'Se unió', homeCity: 'Ciudad de origen', badges: 'Insignias', history: 'Historial de participaciones', team: 'Equipo', noTeam: 'Sin equipo', score: 'Puntuación total', rank: 'Puesto de usuarios', private: 'Este perfil es privado', notFound: 'Usuario no encontrado', noBadges: 'Aún no hay insignias' },
  challenges: {
    title: 'Retos', subtitle: 'Competiciones cronometradas entre ciudades, países, equipos y usuarios', tabs: { all: 'Todos', active: 'Activos', upcoming: 'Próximos', completed: 'Finalizados' },
    status: { active: 'Activo', upcoming: 'Próximo', completed: 'Finalizado', cancelled: 'Cancelado' }, kind: { city: 'Ciudad vs ciudad', country: 'País vs país', team: 'Equipo vs equipo', user: 'Usuario vs usuario' },
    startsAt: 'Inicio', endsAt: 'Fin', countdown: 'Tiempo restante', join: 'Unirse al reto', joined: 'Estás en este reto', standings: 'Clasificación del reto', empty: 'No hay retos', notFound: 'Reto no encontrado', progress: 'Tu puntuación en este reto',
    notes: 'Solo cuentan las participaciones válidas dentro de la ventana del reto; los puntos anteriores nunca se suman.',
  },
  settings: {
    title: 'Ajustes', account: 'Cuenta', profile: 'Perfil', language: 'Idioma', privacy: 'Privacidad', notifications: 'Notificaciones',
    displayName: 'Nombre visible', bio: 'Biografía breve', homeCity: 'Ciudad de origen', searchCity: 'Buscar una ciudad…', noCity: 'Sin ciudad de origen',
    isPublic: 'Mostrar mi perfil en la clasificación de usuarios', showActivity: 'Mostrar historial de actividad en mi perfil público', notifyEmail: 'Notificaciones por correo (futuro)', saved: 'Ajustes guardados',
    signInRequired: 'Inicia sesión para cambiar los ajustes', signOut: 'Cerrar sesión', avatar: 'Imagen de perfil', avatarUpload: 'Subir imagen', avatarUploaded: 'Imagen subida', avatarHint: 'PNG, JPEG o WebP — hasta 512 KB y 1024×1024 px',
  },
  auth: {
    signInTitle: 'Iniciar sesión o registrarse', email: 'Correo electrónico', emailPlaceholder: 'name@example.com', sendCode: 'Enviar código de verificación', sending: 'Enviando…',
    code: 'Código de 6 dígitos', codePlaceholder: '123456', verify: 'Verificar y entrar', verifying: 'Comprobando…', username: 'Nombre de usuario', usernamePlaceholder: '3+ caracteres: a-z, 0-9, _',
    displayName: 'Nombre visible (opcional)', sentTitle: 'Código enviado', sentBody: 'Revisa tu correo e introduce el código de 6 dígitos.',
    errorCode: 'El código es incorrecto o ha caducado', welcomeBack: '¡Bienvenido de nuevo!', welcomeNew: '¡Cuenta creada; bienvenido!', changeEmail: 'Cambiar correo', resend: 'Reenviar código',
    invalidEmail: 'Introduce un correo válido', invalidUsername: 'El usuario debe tener de 3 a 24 caracteres', usernameTaken: 'Ese nombre de usuario ya está en uso', rateLimited: 'Demasiadas solicitudes; espera un poco',
  },
  about: { title: 'Acerca de FlagHigh', p1: 'FlagHigh es una competición global en vivo: cada participación válida da un punto a la ciudad elegida y hace que su bandera destaque más en el mapa mundial.', principlesTitle: 'Nuestros principios', disclaimer: 'Este es un proyecto de ingeniería y no afirma ninguna certificación legal; las páginas de privacidad y términos son plantillas que necesitan revisión legal.' },
  rules: {
    title: 'Reglas de la competición', intro: 'Estas reglas se aplican en el servidor y cada puntuación se basa en eventos válidos aceptados.',
    sections: [
      { h: 'Participación válida', p: 'Cada usuario registrado y verificado puede registrar una participación válida cada 4 horas (14 400 segundos). El límite se aplica en la base de datos y dentro de la transacción del servidor.' },
      { h: 'Cómo se puntúa', p: 'Ciudad: número de eventos válidos. País: suma de sus ciudades. Usuario: número de eventos válidos tuyos. Equipo: eventos válidos de los miembros en el momento de aceptación.' },
      { h: 'Equipos', p: 'Un usuario solo puede estar en un equipo activo a la vez. Cambiar de equipo nunca mueve los puntos anteriores.' },
      { h: 'Retos', p: 'Solo cuentan los eventos válidos dentro de la ventana del reto; los resultados finales se guardan como instantánea.' },
    ],
  },
  privacy: { title: 'Privacidad', intro: 'Esta es una plantilla que debe ser revisada por un profesional legal antes de operar de verdad.', sections: [{ h: 'Datos que guardamos', p: 'Correo, nombre de usuario, idioma y ajustes; eventos de participación. Nunca se almacena permanentemente la IP en bruto.' }, { h: 'Lo que no mostramos', p: 'Tu correo nunca aparece en perfiles públicos ni en clasificaciones.' }, { h: 'Cookies', p: 'Usamos una cookie de sesión HttpOnly y una cookie CSRF para proteger formularios.' }] },
  terms: { title: 'Términos de uso', intro: 'Esta es una plantilla que necesita revisión legal.', sections: [{ h: 'Servicio', p: 'FlagHigh es una plataforma pública de competición para participaciones válidas.' }, { h: 'Cuenta', p: 'Eres responsable de la seguridad de tu correo y tu dispositivo.' }, { h: 'Conducta', p: 'No se permite contenido abusivo, automatización ni intentos de intrusion.' }] },
  footer: { tagline: 'La competición global de izar la bandera de tu ciudad', dataCredit: 'Datos: Natural Earth · GeoNames · world-countries · flag-icons', legalNote: 'Los textos legales son plantillas y necesitan revisión legal.', rights: 'Todos los derechos reservados.' },
  errors: { network: 'No se pudo conectar con el servidor. Revisa tu conexión.', unauthorized: 'Debes iniciar sesión primero.', forbidden: 'No tienes permiso.', notFound: 'No se encontró el elemento.', rateLimited: 'Demasiadas solicitudes; espera un poco.', cooldown: 'Todavía estás en la espera de 4 horas.', captcha: 'La verificación anti-robots falló.', anonymousDisabled: 'La participación anónima está desactivada; inicia sesión.', server: 'Error del servidor; inténtalo más tarde.', validation: 'Entrada no válida.', retry: 'Reintentar' },
};
