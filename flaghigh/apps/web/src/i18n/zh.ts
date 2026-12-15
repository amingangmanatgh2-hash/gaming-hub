/** 中文 (Chinese, Simplified) — core flows translated; needs human review. */
import type { DeepPartial } from './types.ts';
import type { Translation } from './fa.ts';

export const zh: DeepPartial<Translation> = {
  meta: { title: 'FlagHigh — 全球城市升旗竞赛', description: '在实时全球竞赛中为你的城市升旗。城市、国家、队伍和用户将在真实世界地图上一较高下。' },
  nav: { home: '世界地图', leaderboard: '排行榜', challenges: '挑战赛', about: '关于', rules: '规则', privacy: '隐私', terms: '条款', settings: '设置', panel: '管理面板', signIn: '登录 / 注册', signOut: '退出', profile: '我的资料', search: '搜索', menu: '菜单', close: '关闭', language: '语言' },
  common: { loading: '加载中…', error: '出错了', retry: '重试', empty: '暂时没有内容', points: '分', point: '分', score: '积分', rank: '排名', city: '城市', country: '国家', team: '队伍', user: '用户', cities: '城市', countries: '国家', teams: '队伍', users: '用户', population: '人口', capital: '首都', save: '保存', cancel: '取消', confirm: '确认', delete: '删除', edit: '编辑', back: '返回', more: '更多', viewAll: '查看全部', copyLink: '复制链接', share: '分享', copied: '已复制！', zero: '暂无积分', lastEvent: '上次参与' },
  home: {
    heroTitle: '为你的城市升旗', heroSubtitle: '每一次有效参与都会为你的城市加一分——城市、国家、队伍和用户在实时全球竞赛中角逐。',
    ctaExplore: '探索地图', ctaLeaderboard: '实时排行榜', ctaParticipate: '参与',
    searchPlaceholder: '搜索国家或城市…', searchHint: '输入国家或城市名称进行搜索',
    mapTitle: '世界地图', mapHint: '点击地图上的国家，或使用搜索',
    resetView: '全球视图', zoomIn: '放大', zoomOut: '缩小', legendTitle: '积分图例', legendZero: '暂无积分', legendLow: '低', legendHigh: '高',
    statsTitle: '竞赛一览', statsCities: '城市', statsCountries: '国家', statsTeams: '队伍', statsUsers: '用户', statsEvents: '有效参与', stats24h: '24小时内参与',
    topCountriesTitle: '领先国家', topCitiesTitle: '领先城市', activeChallengeTitle: '进行中的挑战', noChallenge: '当前没有进行中的挑战',
    howTitle: '如何运作', how1Title: '选择你的城市', how1Body: '浏览地图或按名称搜索你的城市。', how2Title: '参与', how2Body: '每 4 小时提交一次有效参与，为你的城市升旗。', how3Title: '关注竞赛', how3Body: '在排行榜上查看你的城市、国家、队伍和你自己。',
    errorMap: '地图数据加载失败', retryMap: '重新加载地图',
  },
  map: { selectCountry: '已选国家', citiesIn: '城市：', noCities: '该国暂无城市记录', openCountry: '国家页面', openCity: '城市页面', loadingMap: '正在准备地图…', mapUnavailable: '地图暂不可用；请使用列表和搜索', listView: '列表视图', filterAll: '所有国家', zeroScore: '暂无积分' },
  leaderboard: {
    title: '排行榜', subtitle: '基于服务器验证积分的实时排名', tabs: { cities: '城市', countries: '国家', teams: '队伍', users: '用户' },
    columns: { rank: '排名', name: '名称', score: '积分', country: '国家', members: '成员', city: '家乡城市' },
    empty: '还没有积分——来当第一人！', searchPlaceholder: '按名称筛选…', noMatch: '没有符合筛选的结果', cachedNote: '结果可能有几秒钟延迟',
  },
  city: {
    title: '城市', country: '国家', rank: '全球城市排名', score: '城市积分', participate: '为这座城市升旗',
    cooldownTitle: '距下次参与的等待时间', nextEligible: '下次参与倒计时', signInToParticipate: '登录后参与',
    participating: '提交中…', successTitle: '升旗成功！', successBody: '你的积分已记录，城市旗帜升得更高了。', cooldownRejected: '你仍在等待期内',
    cooldownHint: '每位用户每 4 小时可提交一次有效参与。', recentActivity: '最近动态', noActivity: '暂无动态', population: '人口', notFound: '未找到城市', otherCities: '该国城市', errorParticipate: '参与提交失败',
  },
  country: { title: '国家', rank: '全球国家排名', score: '国家积分', cities: '该国城市', capital: '首都', region: '地区', subregion: '次地区', area: '面积', noCities: '暂无城市记录', notFound: '未找到国家', totalCities: '系统中的城市' },
  team: {
    title: '队伍', members: '成员', owner: '所有者', admin: '管理员', member: '成员', role: '角色', joinedAt: '加入时间',
    create: '创建队伍', createTitle: '创建新队伍', name: '队伍名称', description: '简介', homeCity: '家乡城市', homeCityNone: '无家乡城市',
    invite: '邀请用户', inviteUsername: '要邀请的用户名', inviteSent: '邀请已发送', invitations: '待处理邀请', accept: '接受', reject: '拒绝', leave: '退出队伍',
    noTeam: '你还没有加入任何队伍', myTeam: '我的队伍', history: '成员记录', score: '队伍积分', rank: '全球队伍排名', notFound: '未找到队伍',
    alreadyInTeam: '你已经在队伍中，请先退出。',
  },
  profile: { title: '用户资料', joined: '加入时间', homeCity: '家乡城市', badges: '徽章', history: '参与记录', team: '队伍', noTeam: '无队伍', score: '总积分', rank: '用户排名', private: '该资料为私密', notFound: '未找到用户', noBadges: '暂无徽章' },
  challenges: {
    title: '挑战赛', subtitle: '城市、国家、队伍和用户之间的限时竞赛', tabs: { all: '全部', active: '进行中', upcoming: '即将开始', completed: '已结束' },
    status: { active: '进行中', upcoming: '即将开始', completed: '已结束', cancelled: '已取消' }, kind: { city: '城市对决', country: '国家对决', team: '队伍对决', user: '用户对决' },
    startsAt: '开始', endsAt: '结束', countdown: '剩余时间', join: '加入挑战', joined: '你已加入', standings: '挑战排名', empty: '暂无挑战', notFound: '未找到挑战', progress: '你在此挑战中的积分',
    notes: '只统计挑战时间窗口内的有效参与；过去累计积分不会计入。',
  },
  settings: {
    title: '设置', account: '账户', profile: '资料', language: '语言', privacy: '隐私', notifications: '通知',
    displayName: '显示名称', bio: '简短介绍', homeCity: '家乡城市', searchCity: '搜索城市…', noCity: '无家乡城市',
    isPublic: '在用户排行榜中显示我的资料', showActivity: '在公开资料中显示动态记录', notifyEmail: '邮件通知（未来）', saved: '设置已保存',
    signInRequired: '登录后才能更改设置', signOut: '退出登录', avatar: '头像', avatarUpload: '上传图片', avatarUploaded: '图片已上传', avatarHint: 'PNG、JPEG 或 WebP — 最大 512 KB、1024×1024 像素',
  },
  auth: {
    signInTitle: '登录或注册', email: '邮箱', emailPlaceholder: 'name@example.com', sendCode: '发送验证码', sending: '发送中…',
    code: '6 位验证码', codePlaceholder: '123456', verify: '验证并登录', verifying: '验证中…', username: '用户名', usernamePlaceholder: '至少3个字符：a-z、0-9、_',
    displayName: '显示名称（可选）', sentTitle: '验证码已发送', sentBody: '请查看邮箱并输入 6 位验证码。',
    errorCode: '验证码错误或已过期', welcomeBack: '欢迎回来！', welcomeNew: '账户已创建，欢迎！', changeEmail: '更换邮箱', resend: '重新发送验证码',
    invalidEmail: '请输入有效的邮箱', invalidUsername: '用户名需为 3-24 个字符', usernameTaken: '该用户名已被使用', rateLimited: '请求过多，请稍后再试',
  },
  about: { title: '关于 FlagHigh', p1: 'FlagHigh 是一场实时全球竞赛：每次有效参与都会为所选城市加分，并让它的旗帜在世界地图上更加醒目。', principlesTitle: '我们的原则', disclaimer: '这是一个工程项目，不构成任何法律认证；隐私与条款页面为模板，需经法律审查。' },
  rules: {
    title: '竞赛规则', intro: '这些规则在服务器端执行，所有积分均基于已接受的有效事件。',
    sections: [
      { h: '有效参与', p: '每位已验证的注册用户每 4 小时（14400 秒）可提交一次有效参与。该限制在数据库和服务器事务中强制执行。' },
      { h: '积分方式', p: '城市：有效事件数量。国家：其城市之和。用户：你的有效事件数量。队伍：事件被接受时成员的有效事件。' },
      { h: '队伍', p: '用户同一时间只能属于一个活跃队伍。更换队伍不会转移既往积分。' },
      { h: '挑战赛', p: '仅统计挑战时间窗口内的有效事件；最终结果以快照形式保存。' },
    ],
  },
  privacy: { title: '隐私', intro: '这是一个简洁模板，正式运营前必须经过法律专业人士审查。', sections: [{ h: '我们保存的数据', p: '邮箱、用户名、语言与设置；参与事件。原始 IP 绝不会被永久保存。' }, { h: '我们不会显示的数据', p: '你的邮箱不会出现在公开资料或排行榜中。' }, { h: 'Cookie', p: '使用 HttpOnly 会话 Cookie 进行身份验证，并使用 CSRF Cookie 保护表单。' }] },
  terms: { title: '使用条款', intro: '这是一个需要法律审查的模板。', sections: [{ h: '服务', p: 'FlagHigh 是一个面向有效参与的公开竞赛平台。' }, { h: '账户', p: '你需对自己的邮箱和设备安全负责。' }, { h: '行为', p: '禁止滥用内容、自动化操作或尝试入侵系统。' }] },
  footer: { tagline: '全球城市升旗竞赛', dataCredit: '数据：Natural Earth · GeoNames · world-countries · flag-icons', legalNote: '法律文本为模板，需经法律审查。', rights: '版权所有。' },
  errors: { network: '无法连接服务器，请检查网络。', unauthorized: '请先登录。', forbidden: '你没有权限。', notFound: '未找到该项目。', rateLimited: '请求过多，请稍候。', cooldown: '你仍在 4 小时等待期内。', captcha: '人机验证失败。', anonymousDisabled: '匿名参与已关闭，请登录。', server: '服务器错误，请稍后再试。', validation: '输入无效。', retry: '重试' },
};
