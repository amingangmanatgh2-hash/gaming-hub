/** 日本語 (Japanese) — core flows translated; needs human review. */
import type { DeepPartial } from './types.ts';
import type { Translation } from './fa.ts';

export const ja: DeepPartial<Translation> = {
  meta: { title: 'FlagHigh — あなたの街の旗を掲げる世界規模の競争', description: 'ライブの世界競争であなたの街の旗を掲げましょう。街、国、チーム、ユーザーが本物の世界地図で競います。' },
  nav: { home: '世界地図', leaderboard: 'ランキング', challenges: 'チャレンジ', about: '概要', rules: 'ルール', privacy: 'プライバシー', terms: '利用規約', settings: '設定', panel: '管理パネル', signIn: 'ログイン / 登録', signOut: 'ログアウト', profile: 'マイプロフィール', search: '検索', menu: 'メニュー', close: '閉じる', language: '言語' },
  common: { loading: '読み込み中…', error: '問題が発生しました', retry: '再試行', empty: 'まだ表示するものがありません', points: 'ポイント', point: 'ポイント', score: 'スコア', rank: '順位', city: '都市', country: '国', team: 'チーム', user: 'ユーザー', cities: '都市', countries: '国', teams: 'チーム', users: 'ユーザー', population: '人口', capital: '首都', save: '保存', cancel: 'キャンセル', confirm: '確認', delete: '削除', edit: '編集', back: '戻る', more: 'もっと', viewAll: 'すべて表示', copyLink: 'リンクをコピー', share: '共有', copied: 'コピーしました！', zero: 'スコアなし', lastEvent: '最後の参加' },
  home: {
    heroTitle: 'あなたの街の旗を掲げよう', heroSubtitle: '有効な参加ごとに街に1ポイント — 街、国、チーム、ユーザーがライブの世界競争でしのぎを削ります。',
    ctaExplore: '地図を見る', ctaLeaderboard: 'ライブランキング', ctaParticipate: '参加する',
    searchPlaceholder: '国や都市を検索…', searchHint: '国名または都市名を入力',
    mapTitle: '世界地図', mapHint: '地図上の国をクリックするか検索を使ってください',
    resetView: '世界表示', zoomIn: '拡大', zoomOut: '縮小', legendTitle: 'スコア凡例', legendZero: 'スコアなし', legendLow: '低', legendHigh: '高',
    statsTitle: '競争をひと目で', statsCities: '都市', statsCountries: '国', statsTeams: 'チーム', statsUsers: 'ユーザー', statsEvents: '有効な参加', stats24h: '24時間の参加',
    topCountriesTitle: '上位の国', topCitiesTitle: '上位の都市', activeChallengeTitle: '開催中のチャレンジ', noChallenge: '現在開催中のチャレンジはありません',
    howTitle: '仕組み', how1Title: '街を選ぶ', how1Body: '地図を探索するか、街の名前で検索します。', how2Title: '参加する', how2Body: '4時間ごとに有効な参加を1回登録して旗を掲げましょう。', how3Title: '競争を見守る', how3Body: 'ランキングで街・国・チーム・自分を確認できます。',
    errorMap: '地図データを読み込めませんでした', retryMap: '地図を再読み込み',
  },
  map: { selectCountry: '選択した国', citiesIn: 'の都市', noCities: 'この国の都市はまだ登録されていません', openCountry: '国のページ', openCity: '都市のページ', loadingMap: '地図を準備中…', mapUnavailable: '地図を表示できません。リストと検索をご利用ください', listView: 'リスト表示', filterAll: 'すべての国', zeroScore: 'スコアなし' },
  leaderboard: {
    title: 'ランキング', subtitle: 'サーバー検証済みスコアによるライブランキング', tabs: { cities: '都市', countries: '国', teams: 'チーム', users: 'ユーザー' },
    columns: { rank: '順位', name: '名前', score: 'スコア', country: '国', members: 'メンバー', city: 'ホーム都市' },
    empty: 'まだポイントがありません — 最初の一人に！', searchPlaceholder: '名前で絞り込み…', noMatch: '条件に一致する結果がありません', cachedNote: '結果は数秒遅れる場合があります',
  },
  city: {
    title: '都市', country: '国', rank: '世界都市ランキング', score: '都市スコア', participate: 'この街の旗を掲げる',
    cooldownTitle: '次の参加までの待機時間', nextEligible: '次の参加まで', signInToParticipate: 'ログインして参加',
    participating: '登録中…', successTitle: '旗が掲げられました！', successBody: 'ポイントが記録され、街の旗が高くなりました。', cooldownRejected: 'まだ待機時間中です',
    cooldownHint: '各ユーザーは4時間ごとに有効な参加を1回登録できます。', recentActivity: '最近のアクティビティ', noActivity: 'まだアクティビティはありません', population: '人口', notFound: '都市が見つかりません', otherCities: 'この国の都市', errorParticipate: '参加を記録できませんでした',
  },
  country: { title: '国', rank: '世界国ランキング', score: '国のスコア', cities: 'この国の都市', capital: '首都', region: '地域', subregion: 'サブ地域', area: '面積', noCities: 'まだ都市が登録されていません', notFound: '国が見つかりません', totalCities: 'システム内の都市数' },
  team: {
    title: 'チーム', members: 'メンバー', owner: 'オーナー', admin: '管理者', member: 'メンバー', role: '役割', joinedAt: '参加日',
    create: 'チームを作成', createTitle: '新しいチームを作成', name: 'チーム名', description: '説明', homeCity: 'ホーム都市', homeCityNone: 'ホーム都市なし',
    invite: 'ユーザーを招待', inviteUsername: '招待するユーザー名', inviteSent: '招待を送信しました', invitations: '保留中の招待', accept: '承認', reject: '拒否', leave: 'チームを退出',
    noTeam: 'まだどのチームにも所属していません', myTeam: 'マイチーム', history: 'メンバー履歴', score: 'チームスコア', rank: '世界チームランキング', notFound: 'チームが見つかりません',
    alreadyInTeam: 'すでにチームに所属しています。先に退出してください。',
  },
  profile: { title: 'ユーザープロフィール', joined: '参加日', homeCity: 'ホーム都市', badges: 'バッジ', history: '参加履歴', team: 'チーム', noTeam: 'チームなし', score: '合計スコア', rank: 'ユーザー順位', private: 'このプロフィールは非公開です', notFound: 'ユーザーが見つかりません', noBadges: 'まだバッジはありません' },
  challenges: {
    title: 'チャレンジ', subtitle: '都市・国・チーム・ユーザー間の期間限定競争', tabs: { all: 'すべて', active: '開催中', upcoming: '予定', completed: '終了' },
    status: { active: '開催中', upcoming: '予定', completed: '終了', cancelled: '中止' }, kind: { city: '都市対都市', country: '国対国', team: 'チーム対チーム', user: 'ユーザー対ユーザー' },
    startsAt: '開始', endsAt: '終了', countdown: '残り時間', join: 'チャレンジに参加', joined: 'このチャレンジに参加中', standings: 'チャレンジ順位', empty: 'チャレンジはありません', notFound: 'チャレンジが見つかりません', progress: 'このチャレンジでのあなたのスコア',
    notes: 'チャレンジ期間内の有効な参加のみが集計されます。過去の累計ポイントは加算されません。',
  },
  settings: {
    title: '設定', account: 'アカウント', profile: 'プロフィール', language: '言語', privacy: 'プライバシー', notifications: '通知',
    displayName: '表示名', bio: '短い自己紹介', homeCity: 'ホーム都市', searchCity: '都市を検索…', noCity: 'ホーム都市なし',
    isPublic: 'ユーザーランキングにプロフィールを表示', showActivity: '公開プロフィールにアクティビティ履歴を表示', notifyEmail: 'メール通知（今後）', saved: '設定を保存しました',
    signInRequired: '設定を変更するにはログインしてください', signOut: 'ログアウト', avatar: 'プロフィール画像', avatarUpload: '画像をアップロード', avatarUploaded: '画像をアップロードしました', avatarHint: 'PNG・JPEG・WebP — 最大512KB、1024×1024px',
  },
  auth: {
    signInTitle: 'ログインまたは登録', email: 'メールアドレス', emailPlaceholder: 'name@example.com', sendCode: '確認コードを送信', sending: '送信中…',
    code: '6桁のコード', codePlaceholder: '123456', verify: '確認してログイン', verifying: '確認中…', username: 'ユーザー名', usernamePlaceholder: '3文字以上: a-z, 0-9, _',
    displayName: '表示名（任意）', sentTitle: '確認コードを送信しました', sentBody: 'メールを確認して6桁のコードを入力してください。',
    errorCode: 'コードが間違っているか期限切れです', welcomeBack: 'おかえりなさい！', welcomeNew: 'アカウントを作成しました。ようこそ！', changeEmail: 'メールアドレスを変更', resend: 'コードを再送',
    invalidEmail: '有効なメールアドレスを入力してください', invalidUsername: 'ユーザー名は3〜24文字', usernameTaken: 'このユーザー名は既に使われています', rateLimited: 'リクエストが多すぎます。少し待ってください',
  },
  about: { title: 'FlagHigh について', p1: 'FlagHigh はライブの世界競争です。有効な参加ごとに選んだ都市へ1ポイントが入り、世界地図でその旗がより目立つようになります。', principlesTitle: '私たちの原則', disclaimer: 'これは技術プロジェクトであり、法的な認証を主張するものではありません。プライバシーと規約はテンプレートであり法的レビューが必要です。' },
  rules: {
    title: '競争ルール', intro: 'これらのルールはサーバーで適用され、すべてのスコアは承認された有効なイベントに基づきます。',
    sections: [
      { h: '有効な参加', p: '認証済みの登録ユーザーは4時間（14,400秒）ごとに1回、有効な参加を登録できます。制限はデータベースとサーバーのトランザクション内で適用されます。' },
      { h: 'スコアの仕組み', p: '都市：有効イベント数。国：都市の合計。ユーザー：あなたの有効イベント数。チーム：承認時点でのメンバーの有効イベント。' },
      { h: 'チーム', p: '1人のユーザーは同時に1つのチームにだけ所属できます。チームを変更しても過去のポイントは移動しません。' },
      { h: 'チャレンジ', p: 'チャレンジ期間内の有効イベントのみ集計されます。最終結果はスナップショットとして保存されます。' },
    ],
  },
  privacy: { title: 'プライバシー', intro: 'これは実際の運用前に法律専門家のレビューが必要なテンプレートです。', sections: [{ h: '保存するデータ', p: 'メール、ユーザー名、言語、設定、参加イベント。生のIPアドレスは永続的に保存しません。' }, { h: '表示しないデータ', p: 'メールアドレスは公開プロフィールやランキングに表示されません。' }, { h: 'Cookie', p: '認証にはHttpOnlyのセッションCookie、フォーム保護にはCSRF Cookieを使用します。' }] },
  terms: { title: '利用規約', intro: 'これは法的レビューが必要なテンプレートです。', sections: [{ h: 'サービス', p: 'FlagHigh は有効な参加のための公開競争プラットフォームです。' }, { h: 'アカウント', p: 'メールと端末の安全はご自身の責任です。' }, { h: '行為', p: '迷惑なコンテンツ、自動化、システムへの侵入試行は禁止されています。' }] },
  footer: { tagline: 'あなたの街の旗を掲げる世界規模の競争', dataCredit: 'データ：Natural Earth · GeoNames · world-countries · flag-icons', legalNote: '法的文書はテンプレートでありレビューが必要です。', rights: '無断転載を禁じます。' },
  errors: { network: 'サーバーに接続できません。回線を確認してください。', unauthorized: '先にログインしてください。', forbidden: '権限がありません。', notFound: '対象が見つかりません。', rateLimited: 'リクエストが多すぎます。少し待ってください。', cooldown: 'まだ4時間の待機中です。', captcha: 'ボット確認に失敗しました。', anonymousDisabled: '匿名参加は無効です。ログインしてください。', server: 'サーバーエラー。後で再試行してください。', validation: '入力が無効です。', retry: '再試行' },
};
