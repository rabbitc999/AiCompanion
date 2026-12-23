//! 浏览器管理台页面资源（`/`；`/admin` `/login` `/qq` `/weixin` 为兼容别名）。
//! QQ / 微信扫码登录直接做在管理台「机器人管理」里，不另设登录页。
//!
//! 源码在 `cli/web/`（`admin.html` / `admin.css` / `admin.ts`）；
//! `admin.css` 与 `admin.ts` 由 `python tools/build_cli.py` 编译/复制到 `cli/web/dist/`，
//! 这里用 `include_str!` 编译期嵌入（产物入库，直接 cargo build 也能编过）。
//!
//! `admin.html` 里的 `__TOKEN_JSON__` 占位符由 `api::render_page` 在默认回环绑定时
//! 替换为当前本机 token 的 JSON 字面量；JS 从 `window.__ADMIN_TOKEN__` 读取。

/// 管理台 HTML（`/`）。
pub const ADMIN_HTML: &str = include_str!("../../web/admin.html");
/// 由 `cli/web/admin.ts` 构建出的前端脚本（`/assets/admin.js`）。
pub const ADMIN_JS: &str = include_str!("../../web/dist/admin.js");
/// 由 `cli/web/admin.css` 复制出的样式（`/assets/admin.css`）。
pub const ADMIN_CSS: &str = include_str!("../../web/dist/admin.css");
