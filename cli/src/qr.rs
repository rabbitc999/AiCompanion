//! 二维码 SVG/终端渲染（给 QQ / 微信扫码登录共用）。
//!
//! 浏览器登录页需要 `<img src="data:image/svg+xml;base64,...">` 或直接内联 SVG，
//! 这里用 `qrcode` crate 的矩阵自己拼一个极简 SVG（白底黑块、4 格静区），不依赖 svg feature。

use anyhow::{anyhow, Result};

/// 把文本编码为二维码 SVG（`viewBox` 按模块数缩放；`module_px` 仅用于默认显示尺寸）。
/// 注意：二维码永远是白底黑块（深色主题下也用白底），不要跟随主题换色，否则扫不出来。
pub fn qr_svg(content: &str, module_px: u32) -> Result<String> {
    if content.trim().is_empty() {
        return Err(anyhow!("二维码内容为空"));
    }
    let code = qrcode::QrCode::with_error_correction_level(content.as_bytes(), qrcode::EcLevel::M)
        .map_err(|e| anyhow!("生成二维码失败：{e}"))?;
    let n = code.width();
    let colors = code.to_colors();
    if n == 0 || colors.len() != n * n {
        return Err(anyhow!("二维码矩阵长度异常"));
    }
    let quiet = 4usize;
    let total = n + quiet * 2;
    let px = module_px.max(2) as usize * total;
    let mut path = String::new();
    for y in 0..n {
        for x in 0..n {
            if matches!(colors[y * n + x], qrcode::Color::Dark) {
                let (px_, py_) = (x + quiet, y + quiet);
                path.push_str(&format!("M{px_} {py_}h1v1h-1z"));
            }
        }
    }
    Ok(format!(
        "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"{px}\" height=\"{px}\" viewBox=\"0 0 {total} {total}\" shape-rendering=\"crispEdges\" role=\"img\" aria-label=\"二维码\"><rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/><path d=\"{path}\" fill=\"#000000\"/></svg>"
    ))
}

/// 终端半块字符二维码（`--qq-bind` / `--wx-bind` CLI 用）。
pub fn qr_terminal(content: &str) -> Result<String> {
    let code = qrcode::QrCode::with_error_correction_level(content.as_bytes(), qrcode::EcLevel::M)
        .map_err(|e| anyhow!("生成二维码失败：{e}"))?;
    Ok(code
        .render::<qrcode::render::unicode::Dense1x2>()
        .dark_color(qrcode::render::unicode::Dense1x2::Light)
        .light_color(qrcode::render::unicode::Dense1x2::Dark)
        .build())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn qr_svg_contains_matrix_and_white_background() {
        let svg = qr_svg("https://example.com/qqbot/connect", 4).unwrap();
        assert!(svg.starts_with("<svg "));
        assert!(svg.contains("fill=\"#ffffff\""));
        assert!(svg.contains("fill=\"#000000\""));
        assert!(svg.contains("<path d=\"M"));
        // 空内容应报错
        assert!(qr_svg("   ", 4).is_err());
    }

    #[test]
    fn qr_terminal_renders_blocks() {
        let art = qr_terminal("hello").unwrap();
        assert!(art.lines().count() > 5);
        assert!(art.contains('█') || art.contains('▀') || art.contains('▄'));
    }
}
