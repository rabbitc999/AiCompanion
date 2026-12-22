// 扫码登录页前端逻辑（QQ 机器人 + 微信 ClawBot 合并页）。
// 源码是 TypeScript，由 tools/build_cli.py 用 Node 内置 stripTypeScriptTypes 去掉类型后
// 输出到 cli/web/dist/login.js（不引入 npm 依赖）。只使用可擦除语法（无 enum / 命名空间）。
//
// 状态全部在后端：本文件只负责轮询两个通道的登录会话、渲染后端生成的内联二维码 SVG，
// 以及在「登录完成」后隐藏二维码、提供「重新登录」「删除凭据」。

interface LoginView {
  status?: string;
  message?: string;
  active?: boolean;
  finished?: boolean;
  qr_svg?: string | null;
  qr_url?: string | null;
  qr_content?: string | null;
  verify_required?: boolean;
  channel_started?: boolean;
  connected?: boolean;
  channel_error?: string | null;
}

type TabName = 'qq' | 'weixin';

const injectedToken: string = (window as any).__LOGIN_TOKEN__ || '';
const queryToken: string = new URLSearchParams(location.search).get('token') || '';
// 本机回环打开时服务端已注入 token，优先用它并从地址栏清掉 ?token=，避免留在历史记录里
const token: string = injectedToken || queryToken;
if (injectedToken && location.search.includes('token=')) {
  history.replaceState(null, '', location.pathname + location.hash);
}

function el<T extends HTMLElement>(id: string): T {
  return document.getElementById(id) as T;
}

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
    const message = payload && payload.error && payload.error.message
      ? payload.error.message
      : ('HTTP ' + resp.status);
    throw new Error(message);
  }
  return payload.data as T;
}

/* ------------------------------ QQ 机器人 ------------------------------ */

function createQqController() {
  const msg = el('qqMsg');
  const qr = el('qqQr');
  const url = el('qqUrl');
  const refresh = el<HTMLButtonElement>('qqRefresh');
  const logout = el<HTMLButtonElement>('qqLogout');
  const chan = el('qqChan');
  const idleLabel = '重新生成二维码';
  let starting = false;
  let autoStarted = false;

  function showQr(v: LoginView | null): void {
    const st = (v && v.status) || 'idle';
    const hasQr = !!(v && v.qr_svg && st !== 'confirmed' && st !== 'error' && st !== 'expired');
    if (hasQr) { qr.innerHTML = v!.qr_svg as string; qr.hidden = false; }
    else { qr.hidden = true; qr.innerHTML = ''; }
    url.textContent = (hasQr && v && v.qr_url) ? ('二维码扫不了时，可在手机 QQ 里打开：' + v.qr_url) : '';
  }

  function render(v: LoginView): void {
    if (!v) return;
    const st = v.status || 'idle';
    // 扫码完成：只报「登录完成」，不再显示二维码；此时可删除凭据或重新登录
    msg.textContent = (st === 'confirmed') ? '登录完成' : (v.message || st);
    showQr(v);
    refresh.textContent = (st === 'confirmed') ? '重新登录' : idleLabel;
    if (st === 'confirmed') {
      chan.hidden = false;
      if (v.channel_started) {
        chan.textContent = v.connected ? 'QQ 通道已连接，可以直接在 QQ 里聊天了。' : 'QQ 通道已启动，正在连接 QQ 网关…（稍等几秒）';
      } else if (v.channel_error) {
        chan.textContent = '通道启动失败：' + v.channel_error;
      } else {
        chan.textContent = '正在启动 QQ 通道…';
      }
    } else if (st === 'error' || st === 'expired') {
      chan.hidden = false;
      chan.textContent = v.message || ('状态：' + st);
    } else {
      chan.hidden = true;
    }
  }

  async function start(force: boolean): Promise<void> {
    if (starting) return;
    starting = true;
    try {
      const v = await api<LoginView>('/api/v1/qq/login/start' + (force ? '?force=1' : ''), { method: 'POST' });
      render(v);
    } catch (e) {
      msg.textContent = (force ? '刷新失败：' : '发起失败：') + (e as Error).message;
    } finally {
      starting = false;
    }
  }

  async function poll(): Promise<void> {
    try {
      const v = await api<LoginView>('/api/v1/qq/login/status');
      if (v.status === 'idle') {
        if (!autoStarted && !starting) { autoStarted = true; await start(false); }
        return;
      }
      render(v);
    } catch (e) {
      msg.textContent = '状态查询失败：' + (e as Error).message;
    }
  }

  refresh.addEventListener('click', () => { void start(true); });
  logout.addEventListener('click', async () => {
    if (!confirm('删除凭据会停掉 QQ 通道并删除 data_dir/qq_credentials.json（环境变量凭据不受影响）。继续？')) return;
    autoStarted = true; // 删除凭据后不自动重新弹二维码，等用户点「重新生成二维码」
    try {
      await api<unknown>('/api/v1/qq/logout', { method: 'POST' });
      msg.textContent = '凭据已删除。需要时点「重新生成二维码」重新绑定。';
      qr.hidden = true; qr.innerHTML = ''; url.textContent = ''; chan.hidden = true;
      refresh.textContent = idleLabel;
    } catch (e) {
      msg.textContent = '删除凭据失败：' + (e as Error).message;
    }
  });

  return { poll, start };
}

/* ------------------------------ 微信 ClawBot ------------------------------ */

function createWxController() {
  const msg = el('wxMsg');
  const qr = el('wxQr');
  const url = el('wxUrl');
  const verifyRow = el('wxVerify');
  const codeInput = el<HTMLInputElement>('wxCode');
  const submitCode = el<HTMLButtonElement>('wxSubmitCode');
  const refresh = el<HTMLButtonElement>('wxRefresh');
  const logout = el<HTMLButtonElement>('wxLogout');
  const chan = el('wxChan');
  const idleLabel = '重新获取二维码';
  let starting = false;
  let autoStarted = false;

  function showQr(v: LoginView | null): void {
    const st = (v && v.status) || 'idle';
    const hasQr = !!(v && v.qr_svg && st !== 'confirmed' && st !== 'error' && st !== 'expired');
    if (hasQr) { qr.innerHTML = v!.qr_svg as string; qr.hidden = false; }
    else { qr.hidden = true; qr.innerHTML = ''; }
    url.textContent = (hasQr && v && v.qr_content && !v.qr_svg) ? ('二维码内容：' + v.qr_content) : '';
  }

  function render(v: LoginView): void {
    if (!v) return;
    const st = v.status || 'idle';
    // 扫码完成：只报「登录完成」，不再显示二维码；此时可删除凭据或重新登录
    msg.textContent = (st === 'confirmed') ? '登录完成' : (v.message || st);
    showQr(v);
    const needCode = (st === 'need_verifycode') && !!v.verify_required;
    verifyRow.hidden = !needCode;
    if (needCode) codeInput.focus();
    refresh.textContent = (st === 'confirmed') ? '重新登录' : idleLabel;
    if (st === 'confirmed') {
      chan.hidden = false;
      if (v.channel_started) {
        chan.textContent = v.connected ? '微信通道已连接 iLink，可以给 ClawBot 发消息了。' : '微信通道已启动，正在连接 iLink…（稍等）';
      } else if (v.channel_error) {
        chan.textContent = '通道启动失败：' + v.channel_error;
      } else {
        chan.textContent = '正在启动微信通道…';
      }
    } else if (st === 'error' || st === 'expired') {
      chan.hidden = false;
      chan.textContent = v.message || ('状态：' + st);
    } else {
      chan.hidden = true;
    }
  }

  async function start(force: boolean): Promise<void> {
    if (starting) return;
    starting = true;
    try {
      const v = await api<LoginView>('/api/v1/weixin/login/start' + (force ? '?force=1' : ''), { method: 'POST' });
      render(v);
    } catch (e) {
      msg.textContent = (force ? '刷新失败：' : '发起失败：') + (e as Error).message;
    } finally {
      starting = false;
    }
  }

  async function poll(): Promise<void> {
    try {
      const v = await api<LoginView>('/api/v1/weixin/login/status');
      if (v.status === 'idle') {
        if (!autoStarted && !starting) { autoStarted = true; await start(false); }
        return;
      }
      render(v);
    } catch (e) {
      msg.textContent = '状态查询失败：' + (e as Error).message;
    }
  }

  async function submit(): Promise<void> {
    const code = codeInput.value.trim();
    if (!code) return;
    try {
      const v = await api<LoginView>('/api/v1/weixin/login/verifycode', {
        method: 'POST',
        body: JSON.stringify({ code }),
      });
      codeInput.value = '';
      render(v);
    } catch (e) {
      msg.textContent = '提交验证码失败：' + (e as Error).message;
    }
  }

  submitCode.addEventListener('click', () => { void submit(); });
  codeInput.addEventListener('keydown', (ev: KeyboardEvent) => { if (ev.key === 'Enter') void submit(); });
  refresh.addEventListener('click', () => { void start(true); });
  logout.addEventListener('click', async () => {
    if (!confirm('删除凭据会停掉微信通道并删除 data_dir/weixin/credentials.json。继续？')) return;
    autoStarted = true; // 删除凭据后不自动重新弹二维码，等用户点「重新获取二维码」
    try {
      await api<unknown>('/api/v1/weixin/logout', { method: 'POST' });
      msg.textContent = '凭据已删除。需要时点「重新获取二维码」重新登录。';
      qr.hidden = true; qr.innerHTML = ''; url.textContent = ''; chan.hidden = true; verifyRow.hidden = true;
      refresh.textContent = idleLabel;
    } catch (e) {
      msg.textContent = '删除凭据失败：' + (e as Error).message;
    }
  });

  return { poll, start, submit };
}

/* ------------------------------ 合并页：Tab + 轮询 ------------------------------ */

const qqCtrl = createQqController();
const wxCtrl = createWxController();

function selectTab(name: TabName, updateHash: boolean = true): void {
  const tabs: TabName[] = ['qq', 'weixin'];
  for (const t of tabs) {
    const active = t === name;
    const tabBtn = el('tab-' + t);
    tabBtn.classList.toggle('active', active);
    tabBtn.setAttribute('aria-selected', active ? 'true' : 'false');
    el('panel-' + t).hidden = !active;
  }
  if (updateHash && location.hash !== '#' + name) {
    history.replaceState(null, '', location.pathname + location.search + '#' + name);
  }
}

for (const t of ['qq', 'weixin'] as TabName[]) {
  el('tab-' + t).addEventListener('click', () => {
    selectTab(t, true);
    if (token) void pollActive();
  });
}

function initialTab(): TabName {
  if (location.pathname === '/weixin' || location.hash === '#weixin') return 'weixin';
  return 'qq';
}

let polling = false;
async function pollActive(): Promise<void> {
  if (polling) return;
  polling = true;
  try {
    if (el('panel-qq').hidden) await wxCtrl.poll();
    else await qqCtrl.poll();
  } finally {
    polling = false;
  }
}

if (!token) {
  const tip = '缺少 token：请用 http://127.0.0.1:<端口>/?token=<token> 打开（token 见 data_dir/server_token）。';
  el('qqMsg').textContent = tip;
  el('wxMsg').textContent = tip;
  el<HTMLButtonElement>('qqRefresh').disabled = true;
  el<HTMLButtonElement>('qqLogout').disabled = true;
  el<HTMLButtonElement>('wxRefresh').disabled = true;
  el<HTMLButtonElement>('wxLogout').disabled = true;
} else {
  selectTab(initialTab(), false);
  void pollActive();
  window.setInterval(() => { void pollActive(); }, 1300);
}
