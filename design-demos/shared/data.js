// 三个 Demo 共用的假数据。字段命名尽量贴近 New-API 真实接口，方便之后直接映射到 Kotlin 数据类。
// 额度已经按 quota_per_unit = 500000 换算成美元。
window.MOCK = (() => {
  const now = Date.now();
  const min = 60 * 1000, hour = 60 * min, day = 24 * hour;

  const sites = [
    { id: 1, name: '主站', url: 'api.example.org', role: 'root', active: true },
    { id: 2, name: '测试站', url: 'staging.example.org', role: 'admin', active: false },
    { id: 3, name: '朋友的站', url: 'ai.friend.dev', role: 'user', active: false },
  ];

  const user = {
    username: 'dahetao', display_name: '大河涛', role: 'root', group: 'vip',
    balance: 1284.62, used: 9312.4, request_count: 1820394,
  };

  // 近 7 天（最后一项是今天）
  const days7 = ['12/01', '12/02', '12/03', '12/04', '12/05', '12/06', '今天'];
  const spend7 = [182.4, 205.1, 166.8, 241.3, 298.7, 263.2, 147.9];
  const tokens7 = [9.8, 11.2, 8.9, 13.4, 16.1, 14.6, 8.2]; // 单位：十亿 tokens
  const requests7 = [212034, 240110, 198322, 281990, 330412, 301877, 171203];

  // 今天按小时的请求量（24 项，后面几小时还没到）
  const hourly = [3,2,2,1,1,2,4,8,14,19,22,21,18,20,23,24,22,19,0,0,0,0,0,0].map(v => v * 900);

  const today = { spend: 147.92, requests: 171203, tokens: 8.2e9, rpm: 412, tpm: 1.94e6, success_rate: 99.31, avg_latency: 1240 };

  // status: 1 启用, 2 手动禁用, 3 自动禁用
  const channels = [
    { id: 12, name: 'Claude 官方 A', type: 'Anthropic', group: 'default,vip', status: 1, response_time: 642, balance: 812.3, used: 2210.4, priority: 10, weight: 5, models: ['claude-opus-4-1', 'claude-sonnet-4-5', 'claude-haiku-4-5'], test_time: now - 4 * min },
    { id: 15, name: 'Claude 官方 B', type: 'Anthropic', group: 'vip', status: 1, response_time: 718, balance: 402.0, used: 1630.9, priority: 10, weight: 3, models: ['claude-opus-4-1', 'claude-sonnet-4-5'], test_time: now - 4 * min },
    { id: 3, name: 'OpenAI 主号', type: 'OpenAI', group: 'default', status: 1, response_time: 1180, balance: 233.7, used: 1902.2, priority: 5, weight: 5, models: ['gpt-5', 'gpt-5-mini', 'gpt-4.1', 'text-embedding-3-large'], test_time: now - 12 * min },
    { id: 4, name: 'Azure 东京', type: 'Azure', group: 'default', status: 1, response_time: 1530, balance: null, used: 880.5, priority: 3, weight: 2, models: ['gpt-4.1', 'gpt-4o'], test_time: now - 12 * min },
    { id: 21, name: 'DeepSeek 官方', type: 'DeepSeek', group: 'default,vip', status: 1, response_time: 905, balance: 96.2, used: 640.0, priority: 5, weight: 5, models: ['deepseek-chat', 'deepseek-reasoner'], test_time: now - 20 * min },
    { id: 22, name: 'Qwen 百炼', type: 'Ali', group: 'default', status: 1, response_time: 2380, balance: 51.8, used: 312.6, priority: 2, weight: 1, models: ['qwen3-max', 'qwen3-coder-plus', 'qwen-plus'], test_time: now - 35 * min },
    { id: 8, name: 'Gemini 付费', type: 'Gemini', group: 'vip', status: 1, response_time: 1320, balance: null, used: 702.3, priority: 5, weight: 3, models: ['gemini-2.5-pro', 'gemini-2.5-flash'], test_time: now - 9 * min },
    { id: 9, name: 'Gemini 免费池', type: 'Gemini', group: 'default', status: 3, response_time: 0, balance: null, used: 120.1, priority: 1, weight: 1, models: ['gemini-2.5-flash'], test_time: now - 2 * hour, reason: '429 Resource exhausted，已自动禁用' },
    { id: 30, name: 'Kimi 开放平台', type: 'Moonshot', group: 'default', status: 1, response_time: 1710, balance: 18.4, used: 98.7, priority: 2, weight: 1, models: ['kimi-k2-turbo', 'kimi-k2'], test_time: now - 40 * min },
    { id: 31, name: '智谱 GLM', type: 'Zhipu', group: 'default', status: 2, response_time: 980, balance: 0.0, used: 44.0, priority: 1, weight: 1, models: ['glm-4.6'], test_time: now - 3 * day },
    { id: 40, name: 'Midjourney 代理', type: 'Midjourney', group: 'vip', status: 1, response_time: 3420, balance: null, used: 210.0, priority: 1, weight: 1, models: ['mj_imagine', 'mj_upscale'], test_time: now - 1 * hour },
    { id: 41, name: 'Claude 逆向测试', type: 'Anthropic', group: 'test', status: 3, response_time: 0, balance: null, used: 3.2, priority: 0, weight: 1, models: ['claude-sonnet-4-5'], test_time: now - 6 * hour, reason: '401 invalid x-api-key，已自动禁用' },
  ];

  // status: 1 启用, 2 禁用, 3 已过期, 4 额度用尽；remain = null 表示无限额度；expired_at = null 表示永不过期
  const tokens = [
    { id: 101, name: 'Cursor 日常', key: 'sk-9fK2…x7Qa', status: 1, used: 312.48, remain: null, expired_at: null, group: 'vip', models: [], created_at: now - 40 * day, last_used: now - 3 * min },
    { id: 102, name: 'Claude Code', key: 'sk-3mPq…Lw02', status: 1, used: 1204.9, remain: 295.1, expired_at: now + 23 * day, group: 'vip', models: ['claude-opus-4-1', 'claude-sonnet-4-5'], created_at: now - 60 * day, last_used: now - 30 * 1000 },
    { id: 103, name: '社区公益池', key: 'sk-a81Z…c9Ty', status: 1, used: 6820.3, remain: 1179.7, expired_at: null, group: 'default', models: [], created_at: now - 120 * day, last_used: now - 2 * 1000 },
    { id: 104, name: '翻译插件', key: 'sk-Ue7v…0RmB', status: 1, used: 18.2, remain: 6.8, expired_at: now + 4 * day, group: 'default', models: ['gpt-5-mini', 'deepseek-chat'], created_at: now - 26 * day, last_used: now - 5 * hour },
    { id: 105, name: '旧项目备份', key: 'sk-Lq0n…88Hs', status: 2, used: 77.0, remain: 23.0, expired_at: null, group: 'default', models: [], created_at: now - 200 * day, last_used: now - 45 * day },
    { id: 106, name: '黑客松临时', key: 'sk-Zz41…kP3d', status: 3, used: 49.9, remain: 0.1, expired_at: now - 2 * day, group: 'default', models: [], created_at: now - 9 * day, last_used: now - 2 * day },
    { id: 107, name: '同学试用', key: 'sk-Hb6c…Wq1x', status: 4, used: 5.0, remain: 0, expired_at: now + 10 * day, group: 'default', models: ['gpt-5-mini'], created_at: now - 15 * day, last_used: now - 1 * day },
  ];

  // type: 2 消费, 5 错误
  const logModels = ['claude-sonnet-4-5', 'claude-opus-4-1', 'gpt-5', 'gpt-5-mini', 'deepseek-chat', 'gemini-2.5-pro', 'qwen3-coder-plus', 'deepseek-reasoner'];
  const logTokens = ['Claude Code', 'Cursor 日常', '社区公益池', '翻译插件'];
  const logs = [];
  let seed = 7;
  const rnd = () => (seed = (seed * 9301 + 49297) % 233280) / 233280;
  for (let i = 0; i < 40; i++) {
    const model = logModels[Math.floor(rnd() * logModels.length)];
    const isErr = rnd() < 0.08;
    const prompt = Math.floor(400 + rnd() * 48000);
    const completion = isErr ? 0 : Math.floor(50 + rnd() * 4000);
    const price = model.includes('opus') ? 30 : model.includes('sonnet') ? 6 : model.includes('gpt-5-mini') ? 0.6 : model.includes('gpt-5') ? 4 : model.includes('gemini') ? 3 : 0.8;
    logs.push({
      id: 900000 - i,
      created_at: now - Math.floor(i * (2 + rnd() * 9) * min),
      type: isErr ? 5 : 2,
      model,
      token_name: logTokens[Math.floor(rnd() * logTokens.length)],
      username: ['dahetao', 'lin', 'xiaoyu', 'chen'][Math.floor(rnd() * 4)],
      channel_id: model.startsWith('claude') ? 12 : model.startsWith('gpt') ? 3 : model.startsWith('gemini') ? 8 : model.startsWith('qwen') ? 22 : 21,
      prompt_tokens: prompt,
      completion_tokens: completion,
      quota: isErr ? 0 : +(((prompt + completion * 4) / 1e6) * price).toFixed(4),
      use_time: isErr ? Math.floor(1 + rnd() * 3) : Math.floor(1 + rnd() * 38),
      first_token_ms: isErr ? null : Math.floor(300 + rnd() * 2200),
      is_stream: rnd() > 0.25,
      group: rnd() > 0.5 ? 'vip' : 'default',
      ip: `113.${Math.floor(rnd() * 255)}.${Math.floor(rnd() * 255)}.${Math.floor(rnd() * 255)}`,
      error: isErr ? ['upstream 529 overloaded_error', 'context_length_exceeded', 'rate limit reached for gpt-5'][Math.floor(rnd() * 3)] : null,
    });
  }

  // 按模型的今日消耗占比
  const modelShare = [
    { model: 'claude-sonnet-4-5', spend: 58.2 },
    { model: 'claude-opus-4-1', spend: 31.7 },
    { model: 'gpt-5', spend: 22.4 },
    { model: 'gemini-2.5-pro', spend: 14.1 },
    { model: 'deepseek-chat', spend: 9.6 },
    { model: '其他', spend: 11.9 },
  ];

  // 管理员才有的入口（网页端侧边栏里那些）
  const adminEntries = [
    { key: 'users', name: '用户管理', desc: '2,184 位用户，今日新增 12' },
    { key: 'redemption', name: '兑换码', desc: '38 个未使用' },
    { key: 'models', name: '模型与定价', desc: '86 个模型，3 个未设价格' },
    { key: 'settings', name: '系统设置', desc: '站点、计费、风控、通知' },
  ];

  // 工具函数
  const fmt = {
    usd: v => v == null ? '无限' : '$' + v.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 }),
    num: v => v.toLocaleString('en-US'),
    compact: v => v >= 1e9 ? (v / 1e9).toFixed(1) + 'B' : v >= 1e6 ? (v / 1e6).toFixed(1) + 'M' : v >= 1e3 ? (v / 1e3).toFixed(1) + 'K' : String(v),
    ago: t => {
      const d = now - t;
      if (d < min) return '刚刚';
      if (d < hour) return Math.floor(d / min) + ' 分钟前';
      if (d < day) return Math.floor(d / hour) + ' 小时前';
      return Math.floor(d / day) + ' 天前';
    },
    until: t => {
      if (t == null) return '永不过期';
      const d = t - now;
      if (d < 0) return '已过期';
      if (d < day) return Math.floor(d / hour) + ' 小时后过期';
      return Math.floor(d / day) + ' 天后过期';
    },
    clock: t => { const d = new Date(t); return String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0'); },
    // 延迟分级：<1000 好，<2000 一般，其他差，0 表示未测/失败
    latencyLevel: ms => !ms ? 'bad' : ms < 1000 ? 'good' : ms < 2000 ? 'ok' : 'slow',
  };

  return { sites, user, days7, spend7, tokens7, requests7, hourly, today, channels, tokens, logs, modelShare, adminEntries, fmt };
})();
