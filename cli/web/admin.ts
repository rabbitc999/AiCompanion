// 陪伴Ta 本地 CLI 的用户管理台前端逻辑。
// 入口与路由：`/` 是唯一入口，`/admin` `/login` `/qq` `/weixin` 均回落到同一页面；
// QQ / 微信扫码登录集成在「机器人管理」中，不设独立登录页。
// 视觉参考 MyMetro（左侧分组导航 + 右侧白卡片），样式见 admin.css，纯效果原型见 admin-preview.html。
//
// 构建：源码是 TypeScript，由 tools/build_cli.py 用 Node 内置 stripTypeScriptTypes 去掉类型后
// 输出到 cli/web/dist/admin.js（不引入 npm 依赖）。只使用可擦除语法（无 enum / 命名空间）。
// HTML 里的 __TOKEN_JSON__ 占位符由本机服务在回环绑定时替换为 token 的 JSON 字面量。
//
// 原则：只向用户展示名称、状态、数量、时间和开关，不展示任何接口地址、标识、路径或错误码；
// 注释也不记录密钥、真实 ID 或敏感信息。

// ---- token 与工具 ----
// 取鉴权 token：本机注入优先，其次兼容地址栏 ?token= 参数；
// 注入成功时抹掉地址栏中的 token，避免它在历史记录、截图或分享链接中泄露。
const injectedToken: string = (window as any).__ADMIN_TOKEN__ || '';
const queryToken: string = new URLSearchParams(location.search).get('token') || '';
const token: string = injectedToken || queryToken;
if (injectedToken && location.search.includes('token=')) {
  history.replaceState(null, '', location.pathname + location.hash);
}

// 按 id 取页面节点；esc() 用于拼接 innerHTML 前转义，防止角色名/消息内容破坏结构；
// I() 把 SVG 路径包成统一的线性图标，避免每个按钮重复写 viewBox 与描边属性。
function el(id: string): HTMLElement { return document.getElementById(id) as HTMLElement; }
function esc(s: any): string {
  return String(s == null ? '' : s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
}
const I = (p: string): string => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">${p}</svg>`;

// 顶部轻提示与通用弹窗：弹窗期间由 canRender() 暂停定时重绘，避免操作被打断。
function toast(t: string): void {
  const r = el('toastRoot');
  r.innerHTML = `<div class="toast">${esc(t)}</div>`;
  clearTimeout((window as any).__tt);
  (window as any).__tt = setTimeout(() => { r.innerHTML = ''; }, 2400);
}
function modal(title: string, body: string): void {
  el('modalRoot').innerHTML = `<div class="modal" id="m"><div class="modal-box">
    <div class="modal-head"><span>${esc(title)}</span><button class="btn-close" onclick="closeModal()">×</button></div>
    <div class="modal-body">${body}</div></div></div>`;
  el('m').onclick = (e: MouseEvent) => { if ((e.target as HTMLElement).id === 'm') closeModal(); };
}
(window as any).closeModal = (): void => { el('modalRoot').innerHTML = ''; };
const closeModal = (window as any).closeModal as () => void;

/**
 * 统一的本机 API 请求封装：自动附带 Bearer token，并拆出响应中的 data 字段。
 * - 请求体存在时补 Content-Type，允许调用方覆盖其他请求头。
 * - 非 JSON 响应按空对象处理，避免解析异常盖过真实的 HTTP 错误。
 * - 失败时优先使用服务端可读的 error.message，否则退化为 HTTP 状态码；
 *   不向用户回显接口地址、标识或原始错误码。
 */
async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  const headers: Record<string, string> = Object.assign(
    { Authorization: 'Bearer ' + token },
    (options.headers as Record<string, string>) || {},
  );
  if (options.body) headers['Content-Type'] = 'application/json';
  const resp = await fetch(path, Object.assign({}, options, { headers }));
  const text = await resp.text();
  let payload: any = {};
  try { payload = text ? JSON.parse(text) : {}; } catch (_e) { payload = {}; }
  if (!resp.ok) {
    const message = payload && payload.error && payload.error.message ? payload.error.message : ('请求失败（' + resp.status + '）');
    throw new Error(String(message));
  }
  return payload.data as T;
}

// 二次确认弹窗：先关弹窗再执行回调，保证重绘时不再被 canRender() 拦住。
function confirmAction(title: string, body: string, onOk: () => void): void {
  modal(title, `<div class="card-desc">${esc(body)}</div>
    <div class="btn-row"><button class="btn primary sm" id="confirmOk">确定</button>
    <button class="btn sm" onclick="closeModal()">取消</button></div>`);
  el('confirmOk').onclick = () => { closeModal(); onOk(); };
}

// 时间与文案格式化：兼容秒级与毫秒级时间戳；当天只显示时分，跨天带月日；
// channelLabel() 把后端通道值映射成用户可读名称，未知通道统一归到「本地」。
function pad(n: number): string { return String(n).padStart(2, '0'); }
function fmtTime(at: any): string {
  const n = Number(at || 0);
  if (!n) return '';
  const d = new Date(n < 1e12 ? n * 1000 : n);
  const now = new Date();
  const sameDay = d.getFullYear() === now.getFullYear() && d.getMonth() === now.getMonth() && d.getDate() === now.getDate();
  return sameDay ? `${pad(d.getHours())}:${pad(d.getMinutes())}`
    : `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}
function dayOf(at: any): string {
  const n = Number(at || 0);
  if (!n) return '';
  const d = new Date(n < 1e12 ? n * 1000 : n);
  return `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
}
function channelLabel(ch: string): string {
  if (ch === 'c2c' || ch === 'qq') return 'QQ';
  if (ch === 'group' || ch === 'qq_group') return 'QQ 群';
  if (ch === 'weixin') return '微信';
  if (ch === 'template') return '模板';
  return '本地';
}
// 开关按钮模板：状态由 .on 表达，data-* 属性由 bind() 读取用于提交切换请求。
function switchHtml(on: boolean, attrs: string): string {
  return `<button class="switch ${on ? 'on' : ''}" ${attrs}></button>`;
}

// ---- 状态与数据 ----
// 仅保存视图选择与筛选条件；其余后端数据存在下面的模块级缓存里，供定时刷新比对签名。
const state = {
  view: 'overview',
  bot: 'qq',
  conv: '',
  chan: '全部',
  loading: false,
};
let overview: any = null;
let qqStatus: any = null;
let wxStatus: any = null;
let qqBindings: any[] = [];
let qqConfig: any = null;
let conversations: any[] = [];
let messages: any[] = [];
let msgCursor: number | null = null;
let characters: any[] = [];
let outbox: any[] = [];
let outboxCfg: any = null;
let plugins: any[] = [];
let serverSettings: any = null;
// 按通道缓存扫码登录视图（二维码 / 验证码 / 等待确认等状态）。
let loginViews: Record<string, any> = {};
// olderLoaded 标记当前会话是否已点过「加载更早的消息」：
// 未加载时实时刷新可直接替换最近 20 条，已加载时只能追加新消息以免丢历史。
let olderLoaded = false;
// ticking 是 500ms 定时器的重入锁，避免上一轮请求未回来时重复发请求。
let ticking = false;

// ---- 顶栏与数据加载 ----
// 顶栏状态点随 overview 汇总实时更新，pending 非 0 时显示待补发角标。
function updateTopbar(): void {
  const qqOn = !!(overview && overview.qq_connected);
  const wxOn = !!(overview && overview.weixin_connected);
  const pending = overview ? Number(overview.outbox_pending || 0) : 0;
  el('dotQq').className = 'dot ' + (qqOn ? 'good' : 'warn');
  el('txtQq').textContent = qqOn ? '已连接' : '待扫码';
  el('dotWx').className = 'dot ' + (wxOn ? 'good' : 'warn');
  el('txtWx').textContent = wxOn ? '已连接' : '待扫码';
  el('dotOutbox').className = 'dot ' + (pending > 0 ? 'warn' : 'good');
  el('txtOutbox').textContent = pending + ' 条';
  const badge = el('navOutbox');
  badge.hidden = pending === 0;
  badge.textContent = String(pending);
}

/**
 * 拉取当前会话消息，默认只请求最近 20 条。
 * - 默认只取最近 20 条：聊天记录可能很长，一次全量渲染会拖慢 500ms 刷新并影响滚动；
 *   更早的内容由「加载更早的消息」按 next_cursor 分批补进列表。
 * - 服务端按时间升序返回，这里反转成自上而下的聊天顺序；
 *   older=true 时把更早一批拼到前面，并标记 olderLoaded 供实时刷新区分处理。
 * - 未选中会话时直接返回，避免发出无效请求。
 */
async function loadMessages(older: boolean): Promise<void> {
  if (!state.conv) return;
  const q = (older && msgCursor) ? ('?before=' + msgCursor + '&limit=20') : '?limit=20';
  const r = await api<any>('/api/v1/conversations/' + encodeURIComponent(state.conv) + '/messages' + q);
  const list = ((r && r.messages) || []).slice().reverse();
  messages = older ? list.concat(messages) : list;
  msgCursor = r && r.next_cursor != null ? Number(r.next_cursor) : null;
  olderLoaded = older;
}

/**
 * 定时刷新时同步当前会话最近 20 条消息，不重置翻页游标。
 * - 未加载历史：直接整体替换，可及时反映清空记忆或消息删除，不残留旧气泡。
 * - 已加载历史：以整条消息序列化去重后只把新到的追加到末尾，
 *   避免重建已翻页内容、丢失 olderLoaded 与 msgCursor。
 */
async function refreshMessagesLive(): Promise<void> {
  if (!state.conv) return;
  const r = await api<any>('/api/v1/conversations/' + encodeURIComponent(state.conv) + '/messages?limit=20');
  const latest = ((r && r.messages) || []).slice().reverse();
  if (olderLoaded) {
    // 已加载更早消息时，只在末尾补上新到的消息，保留已有历史与翻页游标
    const seen = new Set(messages.map(m => JSON.stringify(m)));
    messages = messages.concat(latest.filter(m => !seen.has(JSON.stringify(m))));
  } else {
    messages = latest;
    msgCursor = r && r.next_cursor != null ? Number(r.next_cursor) : null;
  }
}

/**
 * 按当前视图一次性拉取所需数据（viewApi 为纯说明页，无需请求）。
 * 切换视图或会话时重置消息列表、翻页游标与 olderLoaded，避免串会话显示旧消息。
 */
async function loadView(): Promise<void> {
  const v = state.view;
  if (v === 'overview' || v === 'backup') {
    overview = await api<any>('/api/v1/admin/overview');
  } else if (v === 'bots') {
    const [q, w, binds, cfg] = await Promise.all([
      api<any>('/api/v1/qq/status'),
      api<any>('/api/v1/weixin/status'),
      api<any[]>('/api/v1/qq/bindings'),
      api<any>('/api/v1/qq/config'),
    ]);
    qqStatus = q; wxStatus = w; qqBindings = binds || []; qqConfig = cfg;
    overview = await api<any>('/api/v1/admin/overview');
  } else if (v === 'messages') {
    conversations = await api<any[]>('/api/v1/conversations');
    if (!conversations.some(c => c.id === state.conv)) {
      state.conv = conversations.length ? conversations[0].id : '';
    }
    msgCursor = null;
    messages = [];
    olderLoaded = false;
    if (state.conv) await loadMessages(false);
    overview = await api<any>('/api/v1/admin/overview');
  } else if (v === 'characters') {
    characters = await api<any[]>('/api/v1/characters?include_qq=1');
  } else if (v === 'outbox') {
    const r = await api<any>('/api/v1/outbox');
    outbox = (r && r.items) || [];
    outboxCfg = r && r.config;
    overview = await api<any>('/api/v1/admin/overview');
  } else if (v === 'plugins') {
    plugins = await api<any[]>('/api/v1/plugins');
  } else if (v === 'settings') {
    serverSettings = await api<any>('/api/v1/server/settings');
  }
}

// ---- 视图渲染 ----
/**
 * 高亮当前导航、刷新顶栏，并用对应 viewXxx() 的结果替换 #content 后重新绑定事件。
 * 由于是 innerHTML 整体重建，调用方（尤其 500ms 定时刷新）必须先经 canRender() 确认
 * 弹窗未打开且焦点不在输入控件上，否则会打断用户输入或丢失光标位置。
 */
function render(): void {
  document.querySelectorAll('.nav-item').forEach(el0 => el0.classList.toggle('active', (el0 as HTMLElement).dataset.view === state.view));
  updateTopbar();
  const c = el('content');
  const v = state.view;
  if (v === 'overview') c.innerHTML = viewOverview();
  else if (v === 'bots') c.innerHTML = viewBots();
  else if (v === 'messages') c.innerHTML = viewMessages();
  else if (v === 'characters') c.innerHTML = viewCharacters();
  else if (v === 'outbox') c.innerHTML = viewOutbox();
  else if (v === 'plugins') c.innerHTML = viewPlugins();
  else if (v === 'backup') c.innerHTML = viewBackup();
  else if (v === 'settings') c.innerHTML = viewSettings();
  else if (v === 'api') c.innerHTML = viewApi();
  bind();
}

/**
 * 切换视图：先用缓存数据立即重绘，再异步 loadView() 并二次重绘，
 * 让点击导航有即时反馈；失败只提示可读文案，不暴露接口细节。
 * 同时挂到 window.go，供 HTML 内联 onclick 调用。
 */
async function go(view: string, bot?: string): Promise<void> {
  state.view = view;
  if (bot) state.bot = bot;
  render();
  try {
    await loadView();
    render();
  } catch (e) {
    toast('加载失败：' + (e as Error).message);
  }
}
(window as any).go = go;

/** 服务概览：只展示连接状态、绑定数量与消息总量等汇总指标，不暴露内部地址或标识。 */
function viewOverview(): string {
  const o = overview || {};
  const qqOn = !!o.qq_connected;
  const wxOn = !!o.weixin_connected;
  const pending = Number(o.outbox_pending || 0);
  return `<div class="card"><h2>服务概览 <span class="tag good"><span class="dot good"></span>运行中</span></h2>
    <div class="grid">
      <div class="tile"><div class="label">QQ 机器人</div><div class="value ${qqOn ? 'good' : 'warn'}">${qqOn ? '已连接' : '待扫码'}</div><div class="sub">${Number(o.qq_bindings || 0)} 个会话绑定</div></div>
      <div class="tile"><div class="label">微信 ClawBot</div><div class="value ${wxOn ? 'good' : 'warn'}">${wxOn ? '已连接' : '待扫码'}</div><div class="sub">${Number(o.weixin_bindings || 0)} 个会话绑定</div></div>
      <div class="tile"><div class="label">限流待补发</div><div class="value ${pending ? 'warn' : ''}">${pending} 条</div><div class="sub">稍后自动补发</div></div>
      <div class="tile"><div class="label">会话总数</div><div class="value">${Number(o.conversations || 0)}</div><div class="sub">共 ${Number(o.messages || 0)} 条消息</div></div>
    </div></div>
  <div class="card"><h2>运行状态</h2>
    <div class="field"><span>QQ 机器人</span><span class="val ${qqOn ? 'good' : 'warn'}">${qqOn ? '运行正常' : '等待扫码登录'}</span></div>
    <div class="field"><span>微信 ClawBot</span><span class="val ${wxOn ? 'good' : 'warn'}">${wxOn ? '运行正常' : '等待扫码登录'}</span></div>
    <div class="field"><span>消息发送</span><span class="val nowrap">限流时暂存，恢复后自动补发</span></div>
    <div class="btn-row"><button class="btn soft sm" data-go="bots" data-bot="qq">进入机器人管理</button></div></div>`;
}

/**
 * 机器人管理：QQ / 微信扫码登录集成在此页（无独立登录页），
 * 并展示连接状态、QQ 会话绑定开关与消息显示设置。
 * 二维码仅在未连接且登录状态有效时显示；需验证码时单独渲染输入框。
 */
function viewBots(): string {
  const isQq = state.bot === 'qq';
  const st = isQq ? qqStatus : wxStatus;
  const connected = !!(st && st.connected);
  const count = isQq ? Number(qqBindings.length) : Number((overview && overview.weixin_bindings) || 0);
  const lv = loginViews[state.bot];
  const hasQr = !connected && lv && lv.qr_svg && lv.status !== 'confirmed' && lv.status !== 'error' && lv.status !== 'expired';
  const needCode = !connected && lv && lv.status === 'need_verifycode' && lv.verify_required;
  const name = isQq ? 'QQ 机器人' : '微信 ClawBot';
  const loginAction = isQq ? 'qq' : 'weixin';
  return `<div class="card"><h2>机器人通道</h2>
    <div class="chips"><button class="chip ${isQq ? 'active' : ''}" data-bot="qq">QQ 机器人</button>
      <button class="chip ${!isQq ? 'active' : ''}" data-bot="weixin">微信 ClawBot</button></div>
    <div style="margin-top:14px"><h2>${name} <span class="tag ${connected ? 'good' : 'warn'}"><span class="dot ${connected ? 'good' : 'warn'}"></span>${connected ? '已连接' : '未登录'}</span></h2>
      ${connected ? `<div class="field"><span>当前状态</span><span class="val good">正常在线</span></div>
        <div class="field"><span>绑定会话</span><span class="val">${count} 个</span></div>
        <div class="field"><span>消息发送</span><span class="val">正常</span></div>
        <div class="btn-row"><button class="btn soft sm" id="btnRefreshStatus">刷新状态</button>
          <button class="btn danger sm" id="btnLogout">退出登录</button></div>`
      : `<div class="card-desc">手机扫码完成登录后只显示「登录完成」，可随时重新登录或退出登录。</div>
        ${hasQr ? `<div class="qrbox">${lv.qr_svg}</div>` : ''}
        ${needCode ? `<div class="chips" style="margin:8px 0"><input id="wxCode" inputmode="numeric" autocomplete="one-time-code" placeholder="手机微信上显示的数字验证码" style="flex:1;border:1px solid var(--line-strong);border-radius:9px;padding:8px 11px;outline:none"><button class="btn primary sm" id="btnWxCode">提交验证码</button></div>` : ''}
        <div class="btn-row"><button class="btn primary sm" id="btnStartLogin">${hasQr ? '刷新二维码' : '扫码登录'}</button>
          <button class="btn danger sm" id="btnLogout">退出登录</button></div>
        ${lv && lv.status === 'confirmed' ? '<div class="card-desc" style="margin-top:10px">登录完成</div>' : ''}`}
    </div></div>
  ${isQq ? `<div class="card"><h2>会话绑定 <span class="tag">${qqBindings.length}</span></h2>
    <div class="card-desc">每个会话都有独立的形象与记忆，互不串扰。</div>
    ${qqBindings.length ? qqBindings.map(b => `<div class="list-row">
      <span class="line-dot" style="background:${b.enabled ? '#0ea5e9' : '#cbd5e1'}"></span>
      <div class="grow"><div class="name">${esc(b.alias || b.template_character || '会话')}</div>
        <div class="sub">${b.scope === 'group' ? '群聊形象' : '私聊形象'}</div></div>
      ${switchHtml(!!b.enabled, `data-bind="${esc(b.peer_key)}" data-enabled="${b.enabled ? '1' : '0'}"`)}</div>`).join('') : '<div class="card-desc">还没有绑定会话。用 QQ 给机器人发消息后会自动出现。</div>'}</div>
  <div class="card"><h2>消息显示</h2>
    <div class="field"><span>删除末尾标点</span>${switchHtml(!!(qqConfig && qqConfig.strip_trailing_punctuation), 'data-cfg="strip_trailing_punctuation"')}</div>
    <div class="field"><span>双换行分为多条消息</span>${switchHtml(!!(qqConfig && qqConfig.split_double_newline), 'data-cfg="split_double_newline"')}</div>
    <div class="field"><span>图片清晰度</span>
      <select id="selResolution"><option>720p</option><option>1080p</option><option>2K</option><option>4K</option></select>
    </div></div>` : ''}`;
}

/**
 * 消息记录：通道筛选 + 会话列表 + 当前会话聊天气泡。
 * 列表去掉右箭头、字段单行显示；会话预览只取后端滚动摘要的 40 字截断
 * （后端摘要按 user 轮次滚动，不把整段历史拉到前端），避免长文本撑破布局。
 * 只渲染最近 20 条（或已加载的更早批次），system 消息不展示给用户。
 */
function viewMessages(): string {
  const conv = conversations.find(c => c.id === state.conv) || conversations[0];
  const list = state.chan === '全部' ? conversations
    : conversations.filter(c => channelLabel(c.channel || 'local') === state.chan
      || (state.chan === 'QQ' && c.channel === 'group'));
  let lastDay = '';
  const bubbles = messages.map(m => {
    const role = m.role || '';
    if (role === 'system') return '';
    const isUser = role === 'user';
    const day = dayOf(m.at);
    const sep = (day && day !== lastDay) ? `<div class="msg-meta">${esc(fmtTime(m.at))}</div>` : '';
    lastDay = day;
    return sep + `<div class="msg-row ${isUser ? 'user' : 'bot'}">
      ${isUser ? '' : `<span class="chat-avatar bot">${esc((conv && conv.character ? conv.character : 'Ta').slice(0, 1))}</span>`}
      <div class="bubble ${isUser ? 'user' : 'bot'}">${esc(m.content || (m.images && m.images.length ? '[图片]' : ''))}</div>
      ${isUser ? '<span class="chat-avatar me">我</span>' : ''}
    </div>`;
  }).join('');
  return `<div class="card"><h2>消息记录 <span class="tag blue">按通道筛选</span></h2>
    <div class="chips">${['全部', 'QQ', '微信', '本地'].map(x => `<button class="chip ${state.chan === x ? 'active' : ''}" data-chan="${x}">${x}</button>`).join('')}</div></div>
  <div class="card"><h2>会话列表 <span class="tag">${list.length}</span></h2>
    ${list.length ? list.map(c => `<div class="list-row" data-conv="${esc(c.id)}">
      <span class="line-dot" style="background:${c.channel === 'weixin' ? '#10b981' : c.channel === 'local' ? '#8b5cf6' : '#0ea5e9'}"></span>
      <div class="grow"><div class="name">${esc(c.character || '会话')}（${esc(channelLabel(c.channel || 'local'))}${c.channel === 'c2c' ? '私聊' : ''}）</div>
        <div class="sub">${esc((c.summary_preview || '暂无最近消息').slice(0, 40))}</div></div>
      <span class="tiny faint">${Number(c.message_count || 0)} 条</span><span class="tiny faint">${esc(fmtTime(c.updated_at))}</span></div>`).join('')
      : '<div class="card-desc">还没有消息记录。</div>'}</div>
  ${conv ? `<div class="card"><h2>${esc(conv.character || '会话')} <span class="tag">${esc(channelLabel(conv.channel || 'local') + (conv.channel === 'c2c' ? '私聊' : ''))} · ${Number(conv.message_count || 0)} 条</span></h2>
    <div class="chat-thread">${bubbles || '<div class="card-desc">暂无消息。</div>'}</div>
    <div class="btn-row">
      <button class="btn sm" id="btnOlder" ${msgCursor == null ? 'disabled' : ''}>加载更早的消息</button>
      <button class="btn sm" id="btnExportMsgs">${I('<path d="M12 3v12m0 0-4-4m4 4 4-4M4 17v3h16v-3"/>')}导出记录</button>
      <button class="btn danger sm" id="btnResetConv">清空记忆</button></div></div>` : ''}`;
}

/** 角色与会话：提供角色导入入口，以及按角色导出（可勾选记忆、关系、名字）的列表。 */
function viewCharacters(): string {
  return `<div class="card"><h2>角色导入 / 导出</h2>
    <div class="btn-row"><button class="btn primary sm" id="btnImportChar">导入角色</button></div></div>
  <div class="card"><h2>现有角色 <span class="tag">${characters.length}</span></h2>
    ${characters.map(c => `<div class="list-row">
      <span class="line-dot" style="background:${c.channel === 'weixin' ? '#10b981' : c.channel === 'local' ? '#8b5cf6' : '#0ea5e9'}"></span>
      <div class="grow"><div class="name">${esc(c.name || c.id)}</div>
        <div class="sub">${esc(channelLabel(c.channel || 'local'))} · ${Number(c.message_count || 0)} 条消息</div></div>
      <button class="btn sm" data-export="${esc(c.id)}">导出</button></div>`).join('')}</div>`;
}

// ---- 待补发队列文案 ----
// 将后端限流/失败原因翻译成用户可读说法，不回显原始错误码；
// friendlyNext() 根据下次重试时间与当前时间的差值给出粗略等待提示。
function friendlyReason(err: string): string {
  const s = String(err || '');
  if (s.includes('429') || s.includes('频控')) return '发送较频繁，稍后再试';
  if (s.includes('ret=-2')) return '对方暂时无法接收，稍后再试';
  if (s.includes('ret=0') || s.includes('静默')) return '暂时发送失败，稍后自动补发';
  return '稍后自动补发';
}
function friendlyNext(item: any): string {
  const s = String(item.last_error || '');
  if (s.includes('ret=-2') && Number(item.attempts || 0) > 0) return '收到新消息后自动补发';
  const diff = Number(item.next_try_at || 0) - Math.floor(Date.now() / 1000);
  if (diff <= 5) return '即将补发';
  const mins = Math.ceil(diff / 60);
  return mins < 60 ? `约 ${mins} 分钟后重试` : '稍后自动补发';
}

/** 限流待补发：展示暂存消息、可读原因与补发设置，支持单条或全部立即重试。 */
function viewOutbox(): string {
  const cfg = outboxCfg || {};
  const maxAge = Number(cfg.max_age_secs || 21600);
  const hours = Math.round(maxAge / 3600);
  return `<div class="card"><h2>限流待补发 <span class="tag warn">${outbox.length} 条</span></h2>
    <div class="card-desc">发送太频繁时，消息会先暂存，等对方恢复接收后自动补发；重启后也会继续发送。</div>
    ${outbox.length ? outbox.map(o => `<div class="outbox-item">
      <span class="avatar ${o.channel === 'qq' ? 'qq' : 'wx'}">${o.channel === 'qq' ? 'QQ' : '微信'}</span>
      <div class="grow"><div class="row"><b>${esc(o.text || '一条消息')}</b><span class="tag warn">第 ${Number(o.attempts || 0) + 1} 次</span></div>
        <div class="err">${esc(friendlyReason(o.last_error))} · ${esc(friendlyNext(o))}</div></div>
      <button class="btn sm soft" data-retry="${esc(o.id)}">立即重试</button></div>`).join('')
      : '<div class="card-desc">当前没有待补发的消息。</div>'}
    <div class="btn-row"><button class="btn primary sm" id="btnRetryAll" ${outbox.length ? '' : 'disabled'}>全部立即重试</button>
      <button class="btn danger sm" id="btnClearOutbox" ${outbox.length ? '' : 'disabled'}>清空队列</button></div></div>
  <div class="card"><h2>补发设置</h2>
    <div class="field"><span>检查间隔</span><span class="val">${Number(cfg.poll_secs || 10)} 秒</span></div>
    <div class="field"><span>单条最多补发 / 最长保留</span><span class="val nowrap">最多 ${Number(cfg.max_attempts || 12)} 次、最长 ${hours} 小时</span></div>
    <div class="field"><span>最多暂存</span><span class="val">${Number(cfg.max_items || 256)} 条</span></div></div>`;
}

/** 插件管理：默认只启用联网搜索与导航服务，其余按开关即时启用或关闭。 */
function viewPlugins(): string {
  const enabledCount = plugins.filter(p => p.enabled).length;
  return `<div class="card"><h2>插件管理 <span class="tag blue">${enabledCount} / ${plugins.length} 启用</span></h2>
    <div class="card-desc">默认只启用「联网搜索」与「导航服务」，其余插件有需要时再打开。</div>
    ${plugins.map(p => `<div class="list-row"><span class="line-dot" style="background:${p.enabled ? '#0ea5e9' : '#cbd5e1'}"></span>
      <div class="grow"><div class="name">${esc(p.name || p.id)} ${p.id === 'web-search' || p.id === 'navigation-service' ? '<span class="tag blue">默认启用</span>' : ''}</div></div>
      ${switchHtml(!!p.enabled, `data-plugin="${esc(p.id)}" data-enabled="${p.enabled ? '1' : '0'}"`)}</div>`).join('')}</div>`;
}

/** 备份同步：展示本机备份位置与最近备份时间、大小，文件加密由本地服务对接。 */
function viewBackup(): string {
  const recent = overview && overview.recent_backup;
  return `<div class="card"><h2>手机备份同步 <span class="tag good">已就绪</span></h2>
    <div class="card-desc">与手机「备份到电脑 / 从电脑加载」对接，文件全程加密，本地服务不接触明文和密码。</div>
    <div class="field"><span>备份位置</span><span class="val nowrap">本机备份文件夹</span></div>
    <div class="field"><span>最近备份</span><span class="val nowrap">${recent && recent.time ? esc(recent.time + ' · ' + recent.size_mb) : '还没有备份文件'}</span></div>
    <div class="btn-row"><button class="btn soft sm" id="btnRefreshBackup">刷新列表</button></div></div>`;
}

/** 服务设置：隐藏控制台与开机自启动等开关改动即时生效，无需保存按钮。 */
function viewSettings(): string {
  const s = serverSettings || {};
  return `<div class="card"><h2>服务设置</h2>
    <div class="field"><span>运行状态</span><span class="val good">运行中</span></div>
    <div class="field"><span>隐藏控制台</span>${switchHtml(!!s.hide_console, 'data-server="hide_console"')}</div>
    <div class="field"><span>开机自启动</span>${switchHtml(!!s.autostart, 'data-server="autostart"')}</div>
    <div class="field"><span>运行记录</span><span class="val">已开启，自动保存</span></div>
    <div class="field"><span>聊天背景</span><span class="val">与手机端共用</span></div>
    <div class="card-desc" style="margin-top:12px">改动即时生效，无需手动保存。</div></div>`;
}

/**
 * OpenAI 兼容接口说明页：只向用户呈现本机自动连接与数据归属说明。
 * 边界：兼容对话接口只取最后一条 user 消息作为当前轮输入，
 * 忽略外部传入的 system 与历史 assistant，避免覆盖本地稳定人设或篡改记忆；
 * 因此页面不展示接口地址、请求格式或密钥，只做高层连接说明。
 */
function viewApi(): string {
  return `<div class="card"><h2>连接说明 <span class="tag good">本机自动连接</span></h2>
    <div class="card-desc">管理台、手机端与机器人服务都在同一台电脑上运行，无需手动填写地址或密钥。</div>
    <div class="field"><span>数据位置</span><span class="val">全部保存在本机，不上传云端</span></div>
    <div class="field"><span>身份校验</span><span class="val">由本机服务自动完成</span></div>
    <div class="field"><span>实时状态</span><span class="val">自动更新</span></div></div>`;
}

// ---- 登录与 500ms 实时刷新 ----
/**
 * 发起指定通道（qq / weixin）的扫码登录，force=1 表示重新获取二维码。
 * 结果存入 loginViews 后重绘；后续由 tick() 轮询登录状态直到 confirmed。
 */
function startLogin(bot: string): void {
  const path = bot === 'qq' ? '/api/v1/qq/login/start?force=1' : '/api/v1/weixin/login/start?force=1';
  api<any>(path, { method: 'POST' }).then(v => {
    loginViews[bot] = v;
    render();
  }).catch(e => toast('发起登录失败：' + e.message));
}

/**
 * 为当前视图生成数据快照签名，覆盖该 viewXxx() 用到的全部状态与缓存。
 * 500ms 刷新时比对签名：不变就不重建 DOM，从而避免无意义重绘带来的闪烁、
 * 滚动位置跳动和输入焦点丢失；viewApi 无数据依赖，直接返回视图名。
 */
function viewSignature(): string {
  const v = state.view;
  if (v === 'overview' || v === 'backup') return JSON.stringify([v, overview]);
  if (v === 'bots') return JSON.stringify([v, state.bot, qqStatus, wxStatus, qqBindings, qqConfig, loginViews[state.bot], overview]);
  if (v === 'messages') return JSON.stringify([v, state.chan, state.conv, conversations, messages, msgCursor, overview]);
  if (v === 'characters') return JSON.stringify([v, characters]);
  if (v === 'outbox') return JSON.stringify([v, outbox, outboxCfg, overview]);
  if (v === 'plugins') return JSON.stringify([v, plugins]);
  if (v === 'settings') return JSON.stringify([v, serverSettings]);
  return v;
}

/**
 * 判断此刻是否允许定时重绘：弹窗打开时不允许，焦点位于 #content 或 #modalRoot
 * 内的输入框/下拉框/文本域时也不允许，避免整块 innerHTML 替换打断输入与光标。
 * 顶栏状态点仍会由 updateTopbar() 单独更新，不受此限制。
 */
function canRender(): boolean {
  if (el('modalRoot').innerHTML) return false;
  const a = document.activeElement;
  if (a && a.closest && a.closest('#content, #modalRoot')
      && (a.tagName === 'INPUT' || a.tagName === 'SELECT' || a.tagName === 'TEXTAREA')) return false;
  return true;
}

/**
 * 每 500ms 由启动处调用一次，轻量刷新当前页数据。
 * - ticking 重入锁保证上一轮请求未结束时跳过，避免请求堆积。
 * - 只取当前视图所需数据，顶栏始终刷新；仅当 viewSignature() 变化且 canRender() 通过时
 *   才调用 render()，避免数据没变时重建 DOM 造成闪烁、滚动跳动或输入焦点丢失。
 * - 轮询到扫码 confirmed 时清掉 loginViews 并在 finally 里回到机器人页重绘状态。
 * - 网络抖动等失败保持静默，等待下个周期重试。
 */
async function tick(): Promise<void> {
  if (ticking || !token) return;
  ticking = true;
  let confirmedLogin = false;
  try {
    const v = state.view;
    const before = viewSignature();
    if (v === 'overview' || v === 'backup') {
      overview = await api<any>('/api/v1/admin/overview');
    } else if (v === 'bots') {
      const [q, w, binds, cfg, o] = await Promise.all([
        api<any>('/api/v1/qq/status'),
        api<any>('/api/v1/weixin/status'),
        api<any[]>('/api/v1/qq/bindings'),
        api<any>('/api/v1/qq/config'),
        api<any>('/api/v1/admin/overview'),
      ]);
      qqStatus = q; wxStatus = w; qqBindings = binds || []; qqConfig = cfg; overview = o;
      const bot = state.bot;
      if (loginViews[bot]) {
        const path = bot === 'qq' ? '/api/v1/qq/login/status' : '/api/v1/weixin/login/status';
        const lv = await api<any>(path);
        loginViews[bot] = lv;
        if (lv.status === 'confirmed') {
          delete loginViews[bot];
          confirmedLogin = true;
        }
      }
    } else if (v === 'messages') {
      const [cs, o] = await Promise.all([
        api<any[]>('/api/v1/conversations'),
        api<any>('/api/v1/admin/overview'),
      ]);
      conversations = cs; overview = o;
      if (!conversations.some(c => c.id === state.conv)) {
        state.conv = conversations.length ? conversations[0].id : '';
        msgCursor = null; messages = []; olderLoaded = false;
      }
      if (state.conv) await refreshMessagesLive();
    } else if (v === 'characters') {
      characters = await api<any[]>('/api/v1/characters?include_qq=1');
    } else if (v === 'outbox') {
      const [r, o] = await Promise.all([
        api<any>('/api/v1/outbox'),
        api<any>('/api/v1/admin/overview'),
      ]);
      outbox = (r && r.items) || []; outboxCfg = r && r.config; overview = o;
    } else if (v === 'plugins') {
      plugins = await api<any[]>('/api/v1/plugins');
    } else if (v === 'settings') {
      const [s, o] = await Promise.all([
        api<any>('/api/v1/server/settings'),
        api<any>('/api/v1/admin/overview'),
      ]);
      serverSettings = s; overview = o;
    } else {
      overview = await api<any>('/api/v1/admin/overview');
      updateTopbar();
      return;
    }
    updateTopbar();
    if (viewSignature() !== before && canRender()) render();
  } catch (_e) { /* 刷新失败静默等待下次 */ }
  finally {
    ticking = false;
    if (confirmedLogin) void go('bots', state.bot);
  }
}

// ---- 导出与下载 ----
// 用临时 Blob 链接触发浏览器下载，随后释放 URL 防止内存泄漏。
function downloadText(filename: string, text: string, mime: string): void {
  const blob = new Blob([text], { type: mime });
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}

/**
 * 按弹窗勾选项（聊天记忆 / 关系与好感度 / 角色名字）导出角色 JSON。
 * 先读取勾选状态并关闭弹窗，再直接 fetch 下载：导出内容可能很大，
 * 不经 api() 的 JSON 解析，也不把角色标识或请求细节展示给用户。
 */
async function exportChar(id: string, name: string): Promise<void> {
  const memory = (el('optMemory') as HTMLInputElement).checked;
  const relation = (el('optRelation') as HTMLInputElement).checked;
  const includeName = (el('optName') as HTMLInputElement).checked;
  closeModal();
  const q = `?memory=${memory ? '1' : '0'}&relation=${relation ? '1' : '0'}&name=${includeName ? '1' : '0'}`;
  try {
    const resp = await fetch('/api/v1/characters/' + encodeURIComponent(id) + '/export' + q,
      { headers: { Authorization: 'Bearer ' + token } });
    if (!resp.ok) throw new Error('HTTP ' + resp.status);
    downloadText((name || '角色') + '.json', await resp.text(), 'application/json;charset=utf-8');
    toast('已导出角色');
  } catch (e) { toast('导出失败：' + (e as Error).message); }
}

// ---- 事件绑定 ----
/**
 * 每次 render() 重建 #content 后重新绑定全部交互事件（使用 onclick/onchange 覆盖，
 * 避免重复 addEventListener 累积）。按功能分组：导航、机器人登录与配置、
 * 消息记录、角色导入导出、待补发队列、插件与系统设置。
 */
function bind(): void {
  // 导航与筛选：侧栏切换、卡片内跳转、通道/机器人/会话选择。
  document.querySelectorAll('.nav-item').forEach(el0 => el0.onclick = () => {
    void go((el0 as HTMLElement).dataset.view || 'overview');
  });
  document.querySelectorAll('[data-go]').forEach(el0 => el0.onclick = () => {
    const d = (el0 as HTMLElement).dataset;
    void go(d.go || 'overview', d.bot);
  });
  document.querySelectorAll('[data-bot]').forEach(el0 => el0.onclick = () => {
    const b = (el0 as HTMLElement).dataset.bot || 'qq';
    void go('bots', b);
  });
  document.querySelectorAll('[data-chan]').forEach(el0 => el0.onclick = () => {
    state.chan = (el0 as HTMLElement).dataset.chan || '全部';
    render();
  });
  document.querySelectorAll('[data-conv]').forEach(el0 => el0.onclick = () => {
    state.conv = (el0 as HTMLElement).dataset.conv || '';
    void go('messages');
  });

  // 机器人管理：刷新状态、扫码登录、微信数字验证码、退出登录、会话绑定与消息显示设置。
  const btnRefresh = el('btnRefreshStatus');
  if (btnRefresh) btnRefresh.onclick = () => { void go('bots', state.bot); };
  const btnStartLogin = el('btnStartLogin');
  if (btnStartLogin) btnStartLogin.onclick = () => startLogin(state.bot === 'qq' ? 'qq' : 'weixin');
  const btnWxCode = el('btnWxCode');
  if (btnWxCode) btnWxCode.onclick = async () => {
    const code = (el('wxCode') as HTMLInputElement).value.trim();
    if (!code) return;
    try {
      const v = await api<any>('/api/v1/weixin/login/verifycode', { method: 'POST', body: JSON.stringify({ code }) });
      loginViews.weixin = v;
      toast('验证码已提交');
      render();
    } catch (e) { toast('提交失败：' + (e as Error).message); }
  };
  const btnLogout = el('btnLogout');
  if (btnLogout) btnLogout.onclick = () => {
    const bot = state.bot;
    confirmAction('退出登录', '退出后需要重新扫码登录，历史会话与消息会保留。', async () => {
      try {
        await api('/api/v1/' + (bot === 'qq' ? 'qq' : 'weixin') + '/logout', { method: 'POST' });
        delete loginViews[bot];
        toast('已退出登录');
        await go('bots', bot);
      } catch (e) { toast('退出失败：' + (e as Error).message); }
    });
  };
  document.querySelectorAll('[data-bind]').forEach(el0 => el0.onclick = async () => {
    const d = (el0 as HTMLElement).dataset;
    const enabled = d.enabled !== '1';
    try {
      await api('/api/v1/qq/bindings/' + encodeURIComponent(d.bind || ''), {
        method: 'PATCH', body: JSON.stringify({ enabled }),
      });
      toast(enabled ? '已启用该会话' : '已停用该会话');
      await go('bots', 'qq');
    } catch (e) { toast('操作失败：' + (e as Error).message); }
  });
  document.querySelectorAll('[data-cfg]').forEach(el0 => el0.onclick = async () => {
    const key = (el0 as HTMLElement).dataset.cfg || '';
    const val = !(el0 as HTMLElement).classList.contains('on');
    try {
      await api('/api/v1/qq/config', { method: 'PATCH', body: JSON.stringify({ [key]: val }) });
      await go('bots', 'qq');
    } catch (e) { toast('设置失败：' + (e as Error).message); }
  });
  const sel = el('selResolution') as HTMLSelectElement | null;
  if (sel) {
    sel.value = (qqConfig && qqConfig.image_resolution) || '1080p';
    sel.onchange = async () => {
      try {
        await api('/api/v1/qq/config', { method: 'PATCH', body: JSON.stringify({ image_resolution: sel.value }) });
        toast('图片清晰度已更新');
      } catch (e) { toast('设置失败：' + (e as Error).message); }
    };
  }

  // 消息记录：加载更早消息、导出当前会话文本、二次确认清空记忆。
  const btnOlder = el('btnOlder');
  if (btnOlder) btnOlder.onclick = async () => {
    try { await loadMessages(true); render(); } catch (e) { toast('加载失败：' + (e as Error).message); }
  };
  const btnExportMsgs = el('btnExportMsgs');
  if (btnExportMsgs) btnExportMsgs.onclick = () => {
    const conv = conversations.find(c => c.id === state.conv);
    const lines = messages.map(m => `${fmtTime(m.at)} ${m.role === 'user' ? '我' : '对方'}：${m.content || ''}`);
    downloadText((conv ? conv.character : '会话') + '·消息记录.txt', lines.join('\n'), 'text/plain;charset=utf-8');
    toast('已导出消息记录');
  };
  const btnResetConv = el('btnResetConv');
  if (btnResetConv) btnResetConv.onclick = () => {
    const conv = conversations.find(c => c.id === state.conv);
    confirmAction('清空会话记忆', `将清空「${conv ? conv.character : '该会话'}」的全部消息与聊天摘要，对方不再记得此前对话。`, async () => {
      try {
        await api('/api/v1/conversations/' + encodeURIComponent(state.conv) + '/reset', { method: 'POST' });
        toast('已清空记忆');
        await go('messages');
      } catch (e) { toast('清空失败：' + (e as Error).message); }
    });
  };

  // 角色与会话：导入走隐藏 file input，导出先弹出内容勾选项。
  const btnImportChar = el('btnImportChar');
  if (btnImportChar) btnImportChar.onclick = () => (el('importFile') as HTMLInputElement).click();
  document.querySelectorAll('[data-export]').forEach(el0 => el0.onclick = () => {
    const id = (el0 as HTMLElement).dataset.export || '';
    const c = characters.find(x => x.id === id);
    modal('导出角色', `<div class="card-desc">选择要一起带走的内容。</div>
      <label style="display:flex;align-items:center;gap:8px;margin:8px 0"><input type="checkbox" id="optMemory"> 带聊天记忆</label>
      <label style="display:flex;align-items:center;gap:8px;margin:8px 0"><input type="checkbox" id="optRelation" checked> 继承关系与好感度</label>
      <label style="display:flex;align-items:center;gap:8px;margin:8px 0"><input type="checkbox" id="optName" checked> 继承角色名字</label>
      <div class="btn-row"><button class="btn primary sm" id="btnDoExport">导出</button><button class="btn sm" onclick="closeModal()">取消</button></div>`);
    el('btnDoExport').onclick = () => { void exportChar(id, c ? c.name : '角色'); };
  });

  // 限流待补发：单条重试、全部重试、二次确认清空队列。
  document.querySelectorAll('[data-retry]').forEach(el0 => el0.onclick = async () => {
    try {
      await api('/api/v1/outbox/' + encodeURIComponent((el0 as HTMLElement).dataset.retry || '') + '/retry', { method: 'POST' });
      toast('已触发补发');
      await go('outbox');
    } catch (e) { toast('重试失败：' + (e as Error).message); }
  });
  const btnRetryAll = el('btnRetryAll');
  if (btnRetryAll) btnRetryAll.onclick = async () => {
    try {
      await api('/api/v1/outbox/retry', { method: 'POST' });
      toast('已触发全部补发');
      await go('outbox');
    } catch (e) { toast('重试失败：' + (e as Error).message); }
  };
  const btnClearOutbox = el('btnClearOutbox');
  if (btnClearOutbox) btnClearOutbox.onclick = () => {
    confirmAction('清空待补发队列', '清空后这些消息将不再补发，确定继续？', async () => {
      try {
        await api('/api/v1/outbox', { method: 'DELETE' });
        toast('已清空队列');
        await go('outbox');
      } catch (e) { toast('清空失败：' + (e as Error).message); }
    });
  };

  // 插件与系统设置：开关变更后即时生效并重载当前视图。
  document.querySelectorAll('[data-plugin]').forEach(el0 => el0.onclick = async () => {
    const d = (el0 as HTMLElement).dataset;
    const enabled = d.enabled !== '1';
    try {
      await api('/api/v1/plugins/' + encodeURIComponent(d.plugin || ''), {
        method: 'PATCH', body: JSON.stringify({ enabled }),
      });
      toast(enabled ? '已启用插件' : '已关闭插件');
      await go('plugins');
    } catch (e) { toast('操作失败：' + (e as Error).message); }
  });
  const btnRefreshBackup = el('btnRefreshBackup');
  if (btnRefreshBackup) btnRefreshBackup.onclick = () => { void go('backup'); };
  document.querySelectorAll('[data-server]').forEach(el0 => el0.onclick = async () => {
    const key = (el0 as HTMLElement).dataset.server || '';
    const on = !(el0 as HTMLElement).classList.contains('on');
    try {
      await api('/api/v1/server/settings', { method: 'PATCH', body: JSON.stringify({ [key]: on }) });
      toast('设置已更新');
      await go('settings');
    } catch (e) { toast('设置失败：' + (e as Error).message); }
  });
}

// ---- 启动 ----
// 角色导入文件监听：只绑定一次，放在 render() 之外因为隐藏 input 在 #content 外面；
// 读完后清空 value，保证重复选择同一个文件也能触发 onchange。
el('importFile').onchange = async (ev: Event) => {
  const input = ev.target as HTMLInputElement;
  const file = input.files && input.files[0];
  if (!file) return;
  try {
    const text = await file.text();
    const v = await api<any>('/api/v1/characters/import', { method: 'POST', body: text });
    toast('已导入角色：' + (v && (v.name || v.id) ? (v.name || v.id) : '成功'));
    await go('characters');
  } catch (e) { toast('导入失败：' + (e as Error).message); }
  input.value = '';
};

// 没有 token 时给出「需要本机打开」提示，不发起任何请求、不启动定时器；
// 否则进入总览并开启 500ms 实时刷新。
if (!token) {
  el('content').innerHTML = '<div class="card"><h2>需要本机打开</h2><div class="card-desc">请用本地服务给出的地址打开管理台。</div></div>';
} else {
  void go('overview');
  window.setInterval(() => { void tick(); }, 500);
}
