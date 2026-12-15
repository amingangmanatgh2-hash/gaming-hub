/** Português (Portuguese) — core flows translated; needs human review. */
import type { DeepPartial } from './types.ts';
import type { Translation } from './fa.ts';

export const pt: DeepPartial<Translation> = {
  meta: { title: 'FlagHigh — A competição global de erguer a bandeira da sua cidade', description: 'Erga a bandeira da sua cidade numa competição global ao vivo. Cidades, países, equipas e utilizadores competem num mapa-múndi real.' },
  nav: { home: 'Mapa-múndi', leaderboard: 'Classificação', challenges: 'Desafios', about: 'Sobre', rules: 'Regras', privacy: 'Privacidade', terms: 'Termos', settings: 'Definições', panel: 'Painel de administração', signIn: 'Entrar / Registar', signOut: 'Sair', profile: 'O meu perfil', search: 'Pesquisar', menu: 'Menu', close: 'Fechar', language: 'Idioma' },
  common: { loading: 'A carregar…', error: 'Algo correu mal', retry: 'Tentar novamente', empty: 'Ainda nada para mostrar', points: 'pontos', point: 'ponto', score: 'Pontuação', rank: 'Posição', city: 'Cidade', country: 'País', team: 'Equipa', user: 'Utilizador', cities: 'Cidades', countries: 'Países', teams: 'Equipas', users: 'Utilizadores', population: 'População', capital: 'Capital', save: 'Guardar', cancel: 'Cancelar', confirm: 'Confirmar', delete: 'Eliminar', edit: 'Editar', back: 'Voltar', more: 'Mais', viewAll: 'Ver tudo', copyLink: 'Copiar ligação', share: 'Partilhar', copied: 'Copiado!', zero: 'Sem pontos', lastEvent: 'Última participação' },
  home: {
    heroTitle: 'Erga a bandeira da sua cidade', heroSubtitle: 'Cada participação válida soma um ponto à sua cidade — cidades, países, equipas e utilizadores competem numa corrida global ao vivo.',
    ctaExplore: 'Explorar o mapa', ctaLeaderboard: 'Classificação ao vivo', ctaParticipate: 'Participar',
    searchPlaceholder: 'Pesquisar país ou cidade…', searchHint: 'Escreva o nome de um país ou cidade',
    mapTitle: 'Mapa-múndi', mapHint: 'Clique num país no mapa ou use a pesquisa',
    resetView: 'Vista mundial', zoomIn: 'Aproximar', zoomOut: 'Afastar', legendTitle: 'Legenda de pontuação', legendZero: 'Sem pontos', legendLow: 'Baixa', legendHigh: 'Alta',
    statsTitle: 'A corrida num relance', statsCities: 'Cidades', statsCountries: 'Países', statsTeams: 'Equipas', statsUsers: 'Utilizadores', statsEvents: 'Participações válidas', stats24h: 'Participações em 24 h',
    topCountriesTitle: 'Países líderes', topCitiesTitle: 'Cidades líderes', activeChallengeTitle: 'Desafio ativo', noChallenge: 'Não há nenhum desafio ativo agora',
    howTitle: 'Como funciona', how1Title: 'Escolha a sua cidade', how1Body: 'Explore o mapa ou pesquise a sua cidade pelo nome.', how2Title: 'Participe', how2Body: 'Registe uma participação válida a cada 4 horas para erguer a bandeira da sua cidade.', how3Title: 'Acompanhe a corrida', how3Body: 'Veja a sua cidade, país, equipa e você mesmo nas classificações.',
    errorMap: 'Não foi possível carregar os dados do mapa', retryMap: 'Tentar carregar o mapa novamente',
  },
  map: { selectCountry: 'País selecionado', citiesIn: 'Cidades em', noCities: 'Ainda não há cidades registadas para este país', openCountry: 'Página do país', openCity: 'Página da cidade', loadingMap: 'A preparar o mapa…', mapUnavailable: 'A visualização do mapa não está disponível; use a lista e a pesquisa', listView: 'Vista de lista', filterAll: 'Todos os países', zeroScore: 'Sem pontos' },
  leaderboard: {
    title: 'Classificação', subtitle: 'Classificação ao vivo com pontuações validadas pelo servidor', tabs: { cities: 'Cidades', countries: 'Países', teams: 'Equipas', users: 'Utilizadores' },
    columns: { rank: 'Posição', name: 'Nome', score: 'Pontuação', country: 'País', members: 'Membros', city: 'Cidade natal' },
    empty: 'Ainda não há pontos registados — seja o primeiro!', searchPlaceholder: 'Filtrar por nome…', noMatch: 'Nenhum resultado corresponde ao filtro', cachedNote: 'Os resultados podem ter alguns segundos de atraso',
  },
  city: {
    title: 'Cidade', country: 'País', rank: 'Posição mundial das cidades', score: 'Pontuação da cidade', participate: 'Erguer a bandeira desta cidade',
    cooldownTitle: 'Espera até à próxima participação', nextEligible: 'Próxima participação em', signInToParticipate: 'Entre para participar',
    participating: 'A registar…', successTitle: 'Bandeira erguida!', successBody: 'O seu ponto foi registado e a bandeira da cidade subiu.', cooldownRejected: 'Ainda está no período de espera',
    cooldownHint: 'Cada utilizador pode registar uma participação válida a cada 4 horas.', recentActivity: 'Atividade recente', noActivity: 'Ainda não há atividade', population: 'População', notFound: 'Cidade não encontrada', otherCities: 'Cidades deste país', errorParticipate: 'Não foi possível registar a participação',
  },
  country: { title: 'País', rank: 'Posição mundial dos países', score: 'Pontuação do país', cities: 'Cidades deste país', capital: 'Capital', region: 'Região', subregion: 'Sub-região', area: 'Área', noCities: 'Ainda não há cidades registadas', notFound: 'País não encontrado', totalCities: 'Cidades no sistema' },
  team: {
    title: 'Equipa', members: 'Membros', owner: 'Proprietário', admin: 'Administrador', member: 'Membro', role: 'Função', joinedAt: 'Entrou em',
    create: 'Criar equipa', createTitle: 'Criar uma nova equipa', name: 'Nome da equipa', description: 'Descrição', homeCity: 'Cidade natal', homeCityNone: 'Sem cidade natal',
    invite: 'Convidar utilizador', inviteUsername: 'Nome de utilizador a convidar', inviteSent: 'Convite enviado', invitations: 'Convites pendentes', accept: 'Aceitar', reject: 'Recusar', leave: 'Sair da equipa',
    noTeam: 'Ainda não está em nenhuma equipa', myTeam: 'A minha equipa', history: 'Histórico de membros', score: 'Pontuação da equipa', rank: 'Posição mundial das equipas', notFound: 'Equipa não encontrada',
    alreadyInTeam: 'Já está numa equipa; saia primeiro.',
  },
  profile: { title: 'Perfil de utilizador', joined: 'Registado em', homeCity: 'Cidade natal', badges: 'Distintivos', history: 'Histórico de participações', team: 'Equipa', noTeam: 'Sem equipa', score: 'Pontuação total', rank: 'Posição dos utilizadores', private: 'Este perfil é privado', notFound: 'Utilizador não encontrado', noBadges: 'Ainda sem distintivos' },
  challenges: {
    title: 'Desafios', subtitle: 'Competições cronometradas entre cidades, países, equipas e utilizadores', tabs: { all: 'Todos', active: 'Ativos', upcoming: 'Próximos', completed: 'Concluídos' },
    status: { active: 'Ativo', upcoming: 'Próximo', completed: 'Concluído', cancelled: 'Cancelado' }, kind: { city: 'Cidade vs cidade', country: 'País vs país', team: 'Equipa vs equipa', user: 'Utilizador vs utilizador' },
    startsAt: 'Início', endsAt: 'Fim', countdown: 'Tempo restante', join: 'Entrar no desafio', joined: 'Está neste desafio', standings: 'Classificação do desafio', empty: 'Sem desafios', notFound: 'Desafio não encontrado', progress: 'A sua pontuação neste desafio',
    notes: 'Só contam participações válidas dentro da janela do desafio; pontos anteriores nunca são somados.',
  },
  settings: {
    title: 'Definições', account: 'Conta', profile: 'Perfil', language: 'Idioma', privacy: 'Privacidade', notifications: 'Notificações',
    displayName: 'Nome de apresentação', bio: 'Biografia curta', homeCity: 'Cidade natal', searchCity: 'Pesquisar cidade…', noCity: 'Sem cidade natal',
    isPublic: 'Mostrar o meu perfil na classificação de utilizadores', showActivity: 'Mostrar histórico de atividade no perfil público', notifyEmail: 'Notificações por email (futuro)', saved: 'Definições guardadas',
    signInRequired: 'Entre para alterar as definições', signOut: 'Sair', avatar: 'Imagem de perfil', avatarUpload: 'Carregar imagem', avatarUploaded: 'Imagem carregada', avatarHint: 'PNG, JPEG ou WebP — até 512 KB e 1024×1024 px',
  },
  auth: {
    signInTitle: 'Entrar ou registar', email: 'Email', emailPlaceholder: 'name@example.com', sendCode: 'Enviar código de verificação', sending: 'A enviar…',
    code: 'Código de 6 dígitos', codePlaceholder: '123456', verify: 'Verificar e entrar', verifying: 'A verificar…', username: 'Nome de utilizador', usernamePlaceholder: '3+ caracteres: a-z, 0-9, _',
    displayName: 'Nome de apresentação (opcional)', sentTitle: 'Código enviado', sentBody: 'Verifique o seu email e introduza o código de 6 dígitos.',
    errorCode: 'O código está errado ou expirou', welcomeBack: 'Bem-vindo de volta!', welcomeNew: 'Conta criada; bem-vindo!', changeEmail: 'Alterar email', resend: 'Reenviar código',
    invalidEmail: 'Introduza um email válido', invalidUsername: 'O nome deve ter 3 a 24 caracteres', usernameTaken: 'Este nome já está em uso', rateLimited: 'Demasiados pedidos; aguarde um pouco',
  },
  about: { title: 'Sobre o FlagHigh', p1: 'FlagHigh é uma competição global ao vivo: cada participação válida dá um ponto à cidade escolhida e torna a sua bandeira mais visível no mapa-múndi.', principlesTitle: 'Os nossos princípios', disclaimer: 'Este é um projeto técnico sem qualquer certificação legal; as páginas de privacidade e termos são modelos que precisam de revisão jurídica.' },
  rules: {
    title: 'Regras da competição', intro: 'Estas regras são aplicadas no servidor e cada pontuação baseia-se em eventos válidos aceites.',
    sections: [
      { h: 'Participação válida', p: 'Cada utilizador registado e verificado pode registar uma participação válida a cada 4 horas (14 400 segundos). O limite é aplicado na base de dados e dentro da transação do servidor.' },
      { h: 'Como se pontua', p: 'Cidade: número de eventos válidos. País: soma das suas cidades. Utilizador: número dos seus eventos válidos. Equipa: eventos válidos dos membros no momento da aceitação.' },
      { h: 'Equipas', p: 'Um utilizador só pode estar numa equipa ativa. Mudar de equipa nunca move pontos anteriores.' },
      { h: 'Desafios', p: 'Só contam eventos válidos dentro da janela do desafio; resultados finais são guardados como fotografia.' },
    ],
  },
  privacy: { title: 'Privacidade', intro: 'Este é um modelo que deve ser revisto por um profissional jurídico antes de operação real.', sections: [{ h: 'Dados guardados', p: 'Email, nome de utilizador, idioma e definições; eventos de participação. O IP em bruto nunca é guardado permanentemente.' }, { h: 'O que não mostramos', p: 'O seu email nunca aparece em perfis públicos ou classificações.' }, { h: 'Cookies', p: 'Um cookie de sessão HttpOnly e um cookie CSRF protegem a autenticação e os formulários.' }] },
  terms: { title: 'Termos de utilização', intro: 'Este é um modelo que precisa de revisão jurídica.', sections: [{ h: 'Serviço', p: 'O FlagHigh é uma plataforma pública de competição para participações válidas.' }, { h: 'Conta', p: 'É responsável pela segurança do seu email e dispositivo.' }, { h: 'Conduta', p: 'Conteúdo abusivo, automatização e tentativas de intrusão não são permitidos.' }] },
  footer: { tagline: 'A competição global de erguer a bandeira da sua cidade', dataCredit: 'Dados: Natural Earth · GeoNames · world-countries · flag-icons', legalNote: 'Os textos legais são modelos e precisam de revisão jurídica.', rights: 'Todos os direitos reservados.' },
  errors: { network: 'Não foi possível contactar o servidor. Verifique a ligação.', unauthorized: 'Tem de iniciar sessão primeiro.', forbidden: 'Não tem permissão.', notFound: 'Item não encontrado.', rateLimited: 'Demasiados pedidos; aguarde.', cooldown: 'Ainda está na espera de 4 horas.', captcha: 'A verificação anti-robô falhou.', anonymousDisabled: 'A participação anónima está desativada; entre.', server: 'Erro do servidor; tente mais tarde.', validation: 'Entrada inválida.', retry: 'Tentar novamente' },
};
