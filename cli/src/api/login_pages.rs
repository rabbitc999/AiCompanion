//! 浏览器扫码登录页资源（QQ 机器人 + 微信 ClawBot 合并页）。
//!
//! 源码在 `cli/web/`（`login.html` / `login.css` / `login.ts`）；
//! `login.css` 与 `login.ts` 由 `python tools/build_cli.py` 编译/复制到 `cli/web/dist/`，
//! 这里用 `include_str!` 编译期嵌入（产物入库，直接用 cargo build 也能编过）。
//!
//! `login.html` 里的 `__TOKEN_JSON__` 占位符由 `api::render_login_page` 在默认回环绑定时
//! 替换为当前本机 token 的 JSON 字面量；JS 从 `window.__LOGIN_TOKEN__` 读取。

/// 合并后的登录页 HTML（`/`，兼容旧路径 `/qq` `/weixin`）。
pub const LOGIN_HTML: &str = include_str!("../../web/login.html");
/// 由 `cli/web/login.ts` 构建出的前端脚本（`/assets/login.js`）。
pub const LOGIN_JS: &str = include_str!("../../web/dist/login.js");
/// 由 `cli/web/login.css` 复制出的样式（`/assets/login.css`）。
pub const LOGIN_CSS: &str = include_str!("../../web/dist/login.css");
