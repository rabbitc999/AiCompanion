//! 用户发来的文件 → 注入模型的纯文本块（对齐手机端 `core/files/FileTextExtractor.kt`）。
//!
//! 手机端的口径：**零重依赖**，只要能读到内容——
//! - 文本类：UTF-8（严格）失败回退 GBK，保留 BOM 处理；
//! - docx：解 zip 读 `word/document.xml`，`<w:t>` 拼文本、`<w:p>` 换行；
//! - xlsx：共享字符串表 + 第一张工作表，列用 tab、行用换行（缺列补 tab）；
//! - PDF：手机端用 Android `PdfRenderer` 渲染成图给视觉模型；CLI 桌面端没有内置渲染器，
//!   这里改为抽取 PDF 文本层（`pdf-extract`），抽不出（扫描件/加密）时给说明文字；
//! - 单文件最多注入 [`TEXT_LIMIT`] 字，超了截断并在块头标注。
//!
//! 文件正文只进**当前这一轮**的 user 消息，不写进历史；历史里只留 `[文件]`/`[文件: 名]` 占位。

use anyhow::Result;
use std::io::{Cursor, Read};

/// 单个文件最多注入多少字（与手机端一致，6000 字≈约半个小上下文）。
pub const TEXT_LIMIT: usize = 6000;

/// 文件类型。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FileKind { Text, Docx, Xlsx, Pdf }

/// 一份能吃进 prompt 的文件。
#[derive(Debug, Clone)]
pub struct FileDoc {
    pub name: String,
    pub text: String,
    pub kind: FileKind,
    /// PDF 总页数（未解析时为 0）。
    pub pages: usize,
    pub truncated: bool,
}

impl FileDoc {
    /// 块头：`【文件: 名（大小）】`，让模型知道这是全貌还是残篇。
    pub fn header(&self) -> String {
        let size = if self.kind == FileKind::Pdf && self.pages > 0 {
            format!("{} 页", self.pages)
        } else if self.text.chars().count() >= 1000 {
            format!("约 {} 千字", self.text.chars().count() / 1000)
        } else {
            format!("{} 字", self.text.chars().count())
        };
        format!("【文件: {}（{}{}）】", self.name, size, if self.truncated { "，已截断" } else { "" })
    }

    /// 注入当前轮正文的完整块（与手机端 `currentBody` 一致：块头 + 正文 + 结束标记）。
    pub fn block(&self) -> String {
        format!("{}\n{}\n【文件到此结束】", self.header(), self.text)
    }
}

/// 可直接当文本读的后缀（含代码文件；与手机端一致）。
const TEXT_EXTS: &[&str] = &[
    "txt", "md", "markdown", "csv", "tsv", "json", "log", "xml", "yaml", "yml", "ini",
    "kt", "java", "py", "js", "ts", "c", "h", "cpp", "cs", "go", "rs", "swift", "sh",
    "html", "htm", "css", "sql", "gradle", "properties", "toml",
];

fn ext_of(name: &str) -> String {
    let base = name.rsplit('/').next().unwrap_or(name);
    match base.rfind('.') {
        Some(p) if p + 1 < base.len() => base[p + 1..].to_ascii_lowercase(),
        _ => String::new(),
    }
}

/// 按文件名判类型。
pub fn kind_of(name: &str) -> FileKind {
    match ext_of(name).as_str() {
        "docx" => FileKind::Docx,
        "xlsx" => FileKind::Xlsx,
        "pdf" => FileKind::Pdf,
        _ => FileKind::Text,
    }
}

/// 是否支持读取这个文件（PDF 也算，走文本层）。
pub fn is_supported(name: &str) -> bool {
    let ext = ext_of(name);
    TEXT_EXTS.contains(&ext.as_str()) || matches!(ext.as_str(), "docx" | "xlsx" | "pdf")
}

/// 抽取文件内容。**失败不抛**：返回一段说明性文字，让模型知道这份文件读不了。
pub fn extract(name: &str, bytes: &[u8], text_limit: usize) -> FileDoc {
    let kind = kind_of(name);
    let raw = match kind {
        FileKind::Docx => docx_text(bytes).unwrap_or_default(),
        FileKind::Xlsx => xlsx_text(bytes).unwrap_or_default(),
        FileKind::Pdf => String::new(),
        FileKind::Text => decode_text(bytes),
    };
    let cleaned = clean(&raw);
    let mut pages = 0usize;
    let body = match kind {
        FileKind::Pdf => match pdf_text(bytes) {
            Ok(text) if !clean(&text).is_empty() => { let c = clean(&text); // 页数估算交给 pdf-extract 不易拿到，保持 0
                let _ = &mut pages; c }
            Ok(_) => "（这份 PDF 没有可抽取的文字层，可能是扫描件或空文档；当前 CLI 版暂不支持把 PDF 渲染成图片交给视觉模型。）".to_string(),
            Err(e) => format!("（PDF 解析失败：{e}；当前 CLI 版只支持 PDF 文本层，未内置渲染成图。）"),
        },
        _ => {
            if cleaned.trim().is_empty() {
                "（这份文件里没有可读的文字，可能是空文档或格式损坏。）".to_string()
            } else {
                cleaned
            }
        }
    };
    let truncated = body.chars().count() > text_limit;
    let text = if truncated {
        let mut t: String = body.chars().take(text_limit).collect();
        t.push_str("\n…（后文省略）");
        t
    } else {
        body
    };
    FileDoc { name: name.to_string(), text, kind, pages, truncated }
}

/// 解码文本：BOM（UTF-8 / UTF-16LE / UTF-16BE）→ 严格 UTF-8 → GBK 兜底。
pub fn decode_text(bytes: &[u8]) -> String {
    if bytes.is_empty() { return String::new(); }
    if bytes.len() >= 3 && bytes[0] == 0xEF && bytes[1] == 0xBB && bytes[2] == 0xBF {
        return String::from_utf8_lossy(&bytes[3..]).into_owned();
    }
    if bytes.len() >= 2 && bytes[0] == 0xFF && bytes[1] == 0xFE {
        return decode_utf16(&bytes[2..], true);
    }
    if bytes.len() >= 2 && bytes[0] == 0xFE && bytes[1] == 0xFF {
        return decode_utf16(&bytes[2..], false);
    }
    if let Ok(s) = std::str::from_utf8(bytes) {
        return s.to_string();
    }
    // GBK（中文用户老文件常见）
    let (cow, _, _) = encoding_rs::GBK.decode(bytes);
    cow.into_owned()
}

fn decode_utf16(bytes: &[u8], little_endian: bool) -> String {
    let units: Vec<u16> = bytes.chunks_exact(2)
        .map(|c| if little_endian { u16::from_le_bytes([c[0], c[1]]) } else { u16::from_be_bytes([c[0], c[1]]) })
        .collect();
    String::from_utf16_lossy(&units)
}

/// 清理控制字符与多余空行（对齐手机端 `clean`）。
pub fn clean(raw: &str) -> String {
    let normalized = raw.replace("\r\n", "\n").replace('\r', "\n");
    let mut out = String::with_capacity(normalized.len());
    for ch in normalized.chars() {
        let c = ch as u32;
        if c <= 0x1F && c != 0x09 && c != 0x0A && c != 0x0D {
            continue; // 去掉除 tab / 换行以外的控制字符
        }
        out.push(ch);
    }
    while out.contains("\n\n\n") {
        out = out.replace("\n\n\n", "\n\n");
    }
    let lines: Vec<String> = out.lines().map(|l| l.trim_end().to_string()).collect();
    lines.join("\n").trim().to_string()
}

// ---------------- zip / xml ----------------

const MAX_XML_BYTES: u64 = 12 * 1024 * 1024; // 防超大 OOXML 解压炸弹

fn zip_entry(bytes: &[u8], name: &str) -> Option<String> {
    let mut archive = zip::ZipArchive::new(Cursor::new(bytes)).ok()?;
    let mut file = archive.by_name(name).ok()?;
    let mut buf = Vec::new();
    file.by_ref().take(MAX_XML_BYTES).read_to_end(&mut buf).ok()?;
    Some(String::from_utf8_lossy(&buf).into_owned())
}

fn first_zip_entry_matching<F: Fn(&str) -> bool>(bytes: &[u8], pred: F) -> Option<(String, String)> {
    let mut archive = zip::ZipArchive::new(Cursor::new(bytes)).ok()?;
    let names: Vec<String> = (0..archive.len()).filter_map(|i| archive.by_index(i).ok().map(|f| f.name().to_string())).collect();
    let target = names.into_iter().find(|n| pred(n))?;
    let mut file = archive.by_name(&target).ok()?;
    let mut buf = Vec::new();
    file.by_ref().take(MAX_XML_BYTES).read_to_end(&mut buf).ok()?;
    Some((target, String::from_utf8_lossy(&buf).into_owned()))
}

/// 极简 XML 扫描：按元素结束事件回调 `(本地名, 属性, 文本, is_end)`。
/// 命名空间前缀剥掉（`w:t` → `t`）；文本 / 属性里的实体解码。
fn scan_xml<F: FnMut(&str, &[(String, String)], &str, bool)>(xml: &str, mut f: F) {
    struct Frame { name: String, attrs: Vec<(String, String)>, text: String }
    let mut stack: Vec<Frame> = Vec::new();
    let bytes = xml.as_bytes();
    let mut i = 0usize;
    while i < bytes.len() {
        if bytes[i] == b'<' {
            // comment / CDATA / PI / doctype
            if xml[i..].starts_with("<!--") {
                if let Some(end) = xml[i + 4..].find("-->") { i = i + 4 + end + 3; continue; }
                break;
            }
            if xml[i..].starts_with("<![CDATA[") {
                if let Some(end) = xml[i + 9..].find("]]>") {
                    if let Some(top) = stack.last_mut() { top.text.push_str(&xml[i + 9..i + 9 + end]); }
                    i = i + 9 + end + 3; continue;
                }
                break;
            }
            if xml[i..].starts_with("<?") || xml[i..].starts_with("<!") {
                if let Some(end) = xml[i..].find('>') { i += end + 1; continue; }
                break;
            }
            // 找到标签结束（跳过引号内的 >）
            let mut j = i + 1;
            let mut quote: Option<u8> = None;
            while j < bytes.len() {
                let c = bytes[j];
                match quote {
                    Some(q) if c == q => quote = None,
                    Some(_) => {}
                    None if c == b'"' || c == b'\'' => quote = Some(c),
                    None if c == b'>' => break,
                    _ => {}
                }
                j += 1;
            }
            if j >= bytes.len() { break; }
            let inner = xml[i + 1..j].trim();
            if let Some(rest) = inner.strip_prefix('/') {
                let local = local_name(rest.trim());
                if let Some(frame) = stack.pop() {
                    f(&frame.name, &frame.attrs, &frame.text, true);
                    if let Some(parent) = stack.last_mut() { parent.text.push_str(&frame.text); }
                    let _ = local;
                }
                i = j + 1;
                continue;
            }
            let self_closing = inner.ends_with('/');
            let content = if self_closing { inner[..inner.len() - 1].trim() } else { inner };
            // 拆标签名与属性
            let mut parts = content.splitn(2, |c: char| c.is_whitespace());
            let raw_name = parts.next().unwrap_or("");
            let attr_str = parts.next().unwrap_or("");
            let name = local_name(raw_name);
            let attrs = parse_attrs(attr_str);
            f(&name, &attrs, "", false);
            if self_closing {
                f(&name, &attrs, "", true);
            } else {
                stack.push(Frame { name, attrs, text: String::new() });
            }
            i = j + 1;
        } else {
            let next = xml[i..].find('<').map(|p| i + p).unwrap_or(bytes.len());
            let raw = decode_entities(&xml[i..next]);
            if let Some(top) = stack.last_mut() { top.text.push_str(&raw); }
            i = next;
        }
    }
    // 容错：未闭合的标签按结束事件补发
    while let Some(frame) = stack.pop() {
        f(&frame.name, &frame.attrs, &frame.text, true);
        if let Some(parent) = stack.last_mut() { parent.text.push_str(&frame.text); }
    }
}

fn local_name(name: &str) -> String {
    name.rsplit(':').next().unwrap_or(name).to_string()
}

fn parse_attrs(s: &str) -> Vec<(String, String)> {
    let mut out = Vec::new();
    let b = s.as_bytes();
    let mut i = 0usize;
    while i < b.len() {
        while i < b.len() && (b[i].is_ascii_whitespace() || b[i] == b'/') { i += 1; }
        let key_start = i;
        while i < b.len() && b[i] != b'=' && !b[i].is_ascii_whitespace() { i += 1; }
        if i >= b.len() || b[i] != b'=' {
            if i == key_start { i += 1; continue; }
            let key = local_name(&s[key_start..i]);
            out.push((key, String::new()));
            continue;
        }
        let key = local_name(&s[key_start..i]).to_string();
        i += 1; // '='
        while i < b.len() && b[i].is_ascii_whitespace() { i += 1; }
        if i < b.len() && (b[i] == b'"' || b[i] == b'\'') {
            let q = b[i]; i += 1;
            let val_start = i;
            while i < b.len() && b[i] != q { i += 1; }
            let val = decode_entities(&s[val_start..i]);
            out.push((key, val));
            if i < b.len() { i += 1; }
        } else {
            let val_start = i;
            while i < b.len() && !b[i].is_ascii_whitespace() { i += 1; }
            out.push((key, decode_entities(&s[val_start..i])));
        }
    }
    out
}

fn decode_entities(s: &str) -> String {
    if !s.contains('&') { return s.to_string(); }
    let mut out = String::with_capacity(s.len());
    let mut rest = s;
    while let Some(p) = rest.find('&') {
        out.push_str(&rest[..p]);
        let after = &rest[p + 1..];
        if let Some(end) = after.find(';') {
            let ent = &after[..end];
            let decoded = match ent {
                "amp" => Some('&'), "lt" => Some('<'), "gt" => Some('>'), "quot" => Some('"'), "apos" => Some('\''),
                _ if ent.starts_with("#x") || ent.starts_with("#X") => u32::from_str_radix(&ent[2..], 16).ok().and_then(char::from_u32),
                _ if ent.starts_with('#') => ent[1..].parse::<u32>().ok().and_then(char::from_u32),
                _ => None,
            };
            if let Some(c) = decoded {
                out.push(c);
                rest = &after[end + 1..];
                continue;
            }
        }
        out.push('&');
        rest = after;
    }
    out.push_str(rest);
    out
}

// ---------------- docx / xlsx / pdf ----------------

/// docx：`word/document.xml` 里 `<w:t>` 拼文本，`<w:tab>` 制表，`<w:br>` / `</w:p>` 换行。
pub fn docx_text(bytes: &[u8]) -> Result<String> {
    let xml = zip_entry(bytes, "word/document.xml").ok_or_else(|| anyhow::anyhow!("缺少 word/document.xml"))?;
    let mut out = String::new();
    scan_xml(&xml, |name, _attrs, text, is_end| {
        if !is_end { return; }
        match name {
            "t" => out.push_str(text),
            "tab" => out.push('\t'),
            "br" => out.push('\n'),
            "p" => out.push('\n'),
            _ => {}
        }
    });
    Ok(out)
}

fn column_index(cell_ref: &str) -> i32 {
    let letters: String = cell_ref.chars().take_while(|c| c.is_ascii_alphabetic()).collect();
    if letters.is_empty() { return -1; }
    let mut n: i32 = 0;
    for ch in letters.to_ascii_uppercase().chars() {
        n = n * 26 + (ch as i32 - 'A' as i32 + 1);
    }
    (n - 1).max(0)
}

/// xlsx：共享字符串表 + 第一张工作表；列用 tab 分隔（缺列补 tab），行用换行。
pub fn xlsx_text(bytes: &[u8]) -> Result<String> {
    let shared: Vec<String> = zip_entry(bytes, "xl/sharedStrings.xml").map(|xml| {
        let mut list = Vec::new();
        scan_xml(&xml, |name, _attrs, text, is_end| {
            if name == "si" && is_end { list.push(text.to_string()); }
        });
        list
    }).unwrap_or_default();

    let sheet = zip_entry(bytes, "xl/worksheets/sheet1.xml")
        .map(|s| ("xl/worksheets/sheet1.xml".to_string(), s))
        .or_else(|| first_zip_entry_matching(bytes, |n| {
            n.starts_with("xl/worksheets/sheet") && n.ends_with(".xml")
        }))
        .ok_or_else(|| anyhow::anyhow!("缺少工作表 XML"))?;
    let (_, sheet_xml) = sheet;

    let mut out = String::new();
    let mut last_col: i32 = -1;
    let mut first_in_row = true;
    let mut cell_ref = String::new();
    let mut cell_type = String::new();
    let mut value = String::new();
    let mut inline = String::new();
    scan_xml(&sheet_xml, |name, attrs, text, is_end| {
        if !is_end {
            match name {
                "row" => { last_col = -1; first_in_row = true; }
                "c" => {
                    cell_ref = attrs.iter().find(|(k, _)| k == "r").map(|(_, v)| v.clone()).unwrap_or_default();
                    cell_type = attrs.iter().find(|(k, _)| k == "t").map(|(_, v)| v.clone()).unwrap_or_default();
                    value.clear();
                    inline.clear();
                }
                _ => {}
            }
            return;
        }
        match name {
            "row" => out.push('\n'),
            "v" => value = text.to_string(),
            "t" => {
                // 单元格内联字符串（<is><t>）或共享字符串（外层 si 已整体回调，这里只收集非 si 的 t）
                if !cell_ref.is_empty() || !cell_type.is_empty() { inline.push_str(text); }
            }
            "c" => {
                let col = column_index(&cell_ref);
                if !first_in_row {
                    let gap = (col - last_col).max(1) as usize;
                    for _ in 0..gap { out.push('\t'); }
                }
                if !inline.is_empty() {
                    out.push_str(&inline);
                } else if cell_type == "s" {
                    let idx: i32 = value.trim().parse().unwrap_or(-1);
                    if idx >= 0 {
                        if let Some(s) = shared.get(idx as usize) { out.push_str(s); } else { out.push_str(&value); }
                    }
                } else {
                    out.push_str(&value);
                }
                last_col = col;
                first_in_row = false;
            }
            _ => {}
        }
    });
    Ok(out)
}

fn pdf_text(bytes: &[u8]) -> Result<String> {
    let text = pdf_extract::extract_text_from_mem(bytes)?;
    Ok(text)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn make_zip(entries: &[(&str, &str)]) -> Vec<u8> {
        let mut buf = Cursor::new(Vec::new());
        {
            let mut zw = zip::ZipWriter::new(&mut buf);
            let opts = zip::write::SimpleFileOptions::default();
            for (name, content) in entries {
                zw.start_file(*name, opts).unwrap();
                zw.write_all(content.as_bytes()).unwrap();
            }
            zw.finish().unwrap();
        }
        buf.into_inner()
    }

    #[test]
    fn decode_text_utf8_gbk_bom_and_clean() {
        assert_eq!(decode_text("你好".as_bytes()), "你好");
        let (gbk, _, _) = encoding_rs::GBK.encode("中文旧文件");
        assert_eq!(decode_text(&gbk), "中文旧文件");
        // UTF-8 BOM
        let mut bom = vec![0xEF, 0xBB, 0xBF];
        bom.extend_from_slice(b"abc");
        assert_eq!(decode_text(&bom), "abc");
        // 控制字符去除 + 三连空行压成两行
        assert_eq!(clean("a\r\n\r\n\r\n\r\nb\u{0007}"), "a\n\nb");
    }

    #[test]
    fn docx_extracts_text_and_paragraphs() {
        let xml = r#"<?xml version="1.0"?><w:document xmlns:w="x"><w:body>
            <w:p><w:r><w:t xml:space="preserve">第一段</w:t></w:r></w:p>
            <w:p><w:r><w:t>Hello &amp; 世界</w:t><w:tab/><w:t>Tab后</w:t></w:r></w:p>
        </w:body></w:document>"#;
        let zip = make_zip(&[("word/document.xml", xml)]);
        let doc = extract("测试.docx", &zip, 1000);
        assert_eq!(doc.kind, FileKind::Docx);
        assert!(doc.text.contains("第一段"), "{}", doc.text);
        assert!(doc.text.contains("Hello & 世界"), "{}", doc.text);
        assert!(doc.text.contains("Tab后"), "{}", doc.text);
        assert!(doc.header().starts_with("【文件: 测试.docx（"));
        assert!(doc.block().contains("【文件到此结束】"));
    }

    #[test]
    fn xlsx_extracts_shared_strings_and_columns() {
        let shared = r#"<sst><si><t>姓名</t></si><si><t>分数</t></si><si><t>小兔</t></si></sst>"#;
        let sheet = r#"<worksheet><sheetData>
            <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row>
            <row r="2"><c r="A2" t="s"><v>2</v></c><c r="C2"><v>95</v></c></row>
        </sheetData></worksheet>"#;
        let zip = make_zip(&[("xl/sharedStrings.xml", shared), ("xl/worksheets/sheet1.xml", sheet)]);
        let doc = extract("成绩.xlsx", &zip, 1000);
        assert_eq!(doc.kind, FileKind::Xlsx);
        let lines: Vec<&str> = doc.text.lines().collect();
        assert_eq!(lines[0], "姓名\t分数");
        // 第二行 B 列空缺 → 补一个 tab 到 C 列
        assert_eq!(lines[1], "小兔\t\t95");
    }

    #[test]
    fn text_file_truncates_at_limit_and_unsupported_is_checked() {
        let big = "字".repeat(40);
        let doc = extract("a.txt", big.as_bytes(), 10);
        assert!(doc.truncated);
        assert!(doc.text.starts_with("字字字"));
        assert!(doc.text.ends_with("…（后文省略）"));
        assert!(is_supported("a.txt"));
        assert!(is_supported("a.docx"));
        assert!(is_supported("a.xlsx"));
        assert!(is_supported("a.pdf"));
        assert!(is_supported("main.rs"));
        assert!(!is_supported("archive.zip"));
        assert!(!is_supported("noext"));
    }

    #[test]
    fn broken_docx_returns_explanatory_text() {
        // 不是 zip：不抛错，正文给出说明
        let doc = extract("坏文件.docx", b"not a zip", 1000);
        assert!(doc.text.contains("没有可读的文字") || doc.text.contains("损坏") || !doc.text.is_empty());
    }
}
