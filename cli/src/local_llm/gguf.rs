//! GGUF 权重文件头解析（只读元数据，不加载张量）。
//!
//! 用途：用户自带 `.gguf` 时识别架构、层数、上下文长度、量化档与 chat template，
//! 从而决定思考模式与稳定区提示词兼容策略。实现遵循 GGUF v2/v3 公开格式，
//! 只读取文件前若干 MB，不把整个模型读进内存。

use anyhow::{anyhow, Context, Result};
use std::collections::HashMap;
use std::fs::File;
use std::io::{Cursor, Read, Seek, SeekFrom};
use std::path::Path;

// ---- 数据结构 ----

/// 从 GGUF 头部解析出的关键信息。
#[derive(Debug, Clone, Default)]
pub struct GgufInfo {
    /// 格式版本（2 或 3）。
    pub version: u32,
    /// 张量数量，可用于估算层数。
    pub tensor_count: u64,
    /// `general.architecture`，如 `qwen3` / `qwen2`。
    pub architecture: String,
    /// `general.name`。
    pub name: String,
    /// `general.file_type` 对应的量化标签，如 `Q4_K_M`。
    pub quantization: String,
    /// `<arch>.block_count`（Transformer 层数）。
    pub block_count: u32,
    /// `<arch>.context_length`（训练上下文长度）。
    pub context_length: u32,
    /// chat template 是否含 `enable_thinking` 变量（Qwen3 思考开关）。
    pub template_has_thinking: bool,
    /// chat template 是否声明了 system 角色（部分 R1-Distill 导出版虽然官方不建议 system，
    /// 但模板会把它放在 BOS 之后作为稳定前缀；此时不应把 system 折叠进 user）。
    pub template_has_system_role: bool,
}

impl GgufInfo {
    /// 一行摘要，供 `/local doctor` 展示。
    pub fn summary(&self) -> String {
        format!(
            "GGUF v{} · {} · {} · {} 层 · 训练上下文 {} · 模板思考={} · 模板system={}",
            self.version,
            if self.architecture.is_empty() { "未知架构" } else { &self.architecture },
            if self.quantization.is_empty() { "未知量化" } else { &self.quantization },
            self.block_count,
            self.context_length,
            if self.template_has_thinking { "支持" } else { "未声明" },
            if self.template_has_system_role { "支持" } else { "未声明" },
        )
    }
}

// ---- GGUF 类型常量 ----

const GGUF_MAGIC: &[u8; 4] = b"GGUF";
const TYPE_UINT8: u32 = 0;
const TYPE_INT8: u32 = 1;
const TYPE_UINT16: u32 = 2;
const TYPE_INT16: u32 = 3;
const TYPE_UINT32: u32 = 4;
const TYPE_INT32: u32 = 5;
const TYPE_FLOAT32: u32 = 6;
const TYPE_BOOL: u32 = 7;
const TYPE_STRING: u32 = 8;
const TYPE_ARRAY: u32 = 9;
const TYPE_UINT64: u32 = 10;
const TYPE_INT64: u32 = 11;
const TYPE_FLOAT64: u32 = 12;

/// GGUF `general.file_type` → 常见量化标签。
fn quant_label(file_type: u32) -> &'static str {
    match file_type {
        0 => "F32", 1 => "F16", 2 => "Q4_0", 3 => "Q4_1",
        7 => "Q8_0", 8 => "Q5_0", 9 => "Q5_1",
        10 => "Q2_K", 11 => "Q3_K_S", 12 => "Q3_K_M", 13 => "Q3_K_L",
        14 => "Q4_K_S", 15 => "Q4_K_M", 16 => "Q5_K_S", 17 => "Q5_K_M",
        18 => "Q6_K", 19 => "IQ2_XXS", 20 => "IQ2_XS", 21 => "IQ3_XS",
        22 => "IQ2_S", 23 => "IQ2_M", 24 => "IQ3_S", 25 => "IQ3_M",
        26 => "IQ3_XXS", 27 => "IQ1_S", 28 => "IQ4_NL", 29 => "IQ3_XSS",
        30 => "IQ4_XS", 31 => "IQ1_M", 32 => "BF16",
        _ => "未知",
    }
}

// ---- 解析 ----

/// 读取指定路径的 GGUF 头部；只取前 4 MiB，避免大文件全量读入。
pub fn inspect(path: &Path) -> Result<GgufInfo> {
    let mut file = File::open(path).with_context(|| format!("打开权重失败：{}", path.display()))?;
    let mut buf = vec![0u8; 4 * 1024 * 1024];
    let n = file.read(&mut buf)?;
    buf.truncate(n);
    let info = parse_header(&buf)?;
    // 文件名里若带量化标签（如 Q8_0），比通用 file_type 更精确。
    let file_name = path.file_name().and_then(|s| s.to_str()).unwrap_or("");
    let detected_quant = detect_quant_from_name(file_name);
    if !detected_quant.is_empty() {
        let mut info = info;
        info.quantization = detected_quant.to_string();
        return Ok(info);
    }
    Ok(info)
}

/// 从文件名中提取量化标签。
pub fn detect_quant_from_name(name: &str) -> &'static str {
    let upper = name.to_ascii_uppercase();
    for q in ["Q4_K_M", "Q4_K_S", "Q5_K_M", "Q5_K_S", "Q6_K", "Q8_0",
              "IQ4_XS", "IQ3_M", "IQ3_S", "IQ2_M", "Q3_K_M", "Q2_K", "F16"] {
        if upper.contains(q) { return q; }
    }
    ""
}

/// 解析内存中的 GGUF 头部字节。
pub fn parse_header(buf: &[u8]) -> Result<GgufInfo> {
    let mut cur = Cursor::new(buf);
    let mut magic = [0u8; 4];
    cur.read_exact(&mut magic).context("文件过短，不是 GGUF")?;
    if &magic != GGUF_MAGIC { return Err(anyhow!("不是有效的 GGUF 文件（magic 不匹配）")); }
    let version = read_u32(&mut cur)?;
    if version != 2 && version != 3 { return Err(anyhow!("不支持的 GGUF 版本：{version}")); }
    let tensor_count = read_u64(&mut cur)?;
    let kv_count = read_u64(&mut cur)?;
    if kv_count > 100_000 { return Err(anyhow!("GGUF 元数据数量异常：{kv_count}")); }

    let mut kv: HashMap<String, String> = HashMap::new();
    let mut numbers: HashMap<String, u64> = HashMap::new();
    for _ in 0..kv_count {
        let key = match read_string(&mut cur) {
            Ok(s) => s,
            Err(_) => break, // 头部截断时保留已读到的元数据
        };
        let Ok(kind) = read_u32(&mut cur) else { break };
        match read_value(&mut cur, kind) {
            Ok(Value::Text(s)) => { kv.insert(key, s); }
            Ok(Value::Number(n)) => { numbers.insert(key, n); }
            Ok(Value::Skip) => continue, // 数组等元数据跳过，继续读后续 KV
            Err(_) => break,
        }
    }
    let arch = kv.get("general.architecture").cloned().unwrap_or_default();
    let block_count = numbers.get(&format!("{arch}.block_count")).copied().unwrap_or(0) as u32;
    let context_length = numbers.get(&format!("{arch}.context_length")).copied().unwrap_or(0) as u32;
    let file_type = numbers.get("general.file_type").copied().unwrap_or(999) as u32;
    let template = kv.get("tokenizer.chat_template").cloned().unwrap_or_default();
    Ok(GgufInfo {
        version,
        tensor_count,
        architecture: arch,
        name: kv.get("general.name").cloned().unwrap_or_default(),
        quantization: quant_label(file_type).to_string(),
        block_count,
        context_length,
        template_has_thinking: template.contains("enable_thinking") || template.contains("thinking"),
        template_has_system_role: template.contains("'system'") || template.contains("\"system\""),
    })
}

// ---- GGUF 小端二进制读取（只扫描头部元数据，不加载张量） ----

/// KV 元数据值：仅需读取字符串与数值，其余按类型宽度跳过。
#[derive(Debug)]
enum Value { Text(String), Number(u64), Skip }

/// 读取 1 字节无符号整数。
fn read_u8(c: &mut Cursor<&[u8]>) -> Result<u8> {
    let mut b = [0u8; 1];
    c.read_exact(&mut b)?;
    Ok(b[0])
}
/// 读取 2 字节小端无符号整数。
fn read_u16(c: &mut Cursor<&[u8]>) -> Result<u16> {
    let mut b = [0u8; 2];
    c.read_exact(&mut b)?;
    Ok(u16::from_le_bytes(b))
}
/// 读取 4 字节小端无符号整数（GGUF 类型枚举与数组元素类型均为 u32）。
fn read_u32(c: &mut Cursor<&[u8]>) -> Result<u32> {
    let mut b = [0u8; 4];
    c.read_exact(&mut b)?;
    Ok(u32::from_le_bytes(b))
}
/// 读取 8 字节小端无符号整数（长度字段与 u64 元数据）。
fn read_u64(c: &mut Cursor<&[u8]>) -> Result<u64> {
    let mut b = [0u8; 8];
    c.read_exact(&mut b)?;
    Ok(u64::from_le_bytes(b))
}
/// 读取 4 字节小端浮点数。
fn read_f32(c: &mut Cursor<&[u8]>) -> Result<f32> {
    let mut b = [0u8; 4];
    c.read_exact(&mut b)?;
    Ok(f32::from_le_bytes(b))
}
/// 读取 8 字节小端浮点数。
fn read_f64(c: &mut Cursor<&[u8]>) -> Result<f64> {
    let mut b = [0u8; 8];
    c.read_exact(&mut b)?;
    Ok(f64::from_le_bytes(b))
}

/// 读取 GGUF 长度前缀字符串（上限 4 MiB，防止损坏权重触发超大分配）。
fn read_string(c: &mut Cursor<&[u8]>) -> Result<String> {
    let len = read_u64(c)?;
    if len > 4 * 1024 * 1024 { return Err(anyhow!("GGUF 字符串长度异常：{len}")); }
    let mut buf = vec![0u8; len as usize];
    c.read_exact(&mut buf)?;
    Ok(String::from_utf8_lossy(&buf).to_string())
}

/// 数组元素字节宽度（用于跳过非字符串数组）。
fn fixed_width(kind: u32) -> Option<u64> {
    match kind {
        TYPE_UINT8 | TYPE_INT8 | TYPE_BOOL => Some(1),
        TYPE_UINT16 | TYPE_INT16 => Some(2),
        TYPE_UINT32 | TYPE_INT32 | TYPE_FLOAT32 => Some(4),
        TYPE_UINT64 | TYPE_INT64 | TYPE_FLOAT64 => Some(8),
        _ => None,
    }
}

/// 按 GGUF 类型读取一个 KV 值；不支持或超长数组返回 `Value::Skip` 并跳过其字节。
fn read_value(c: &mut Cursor<&[u8]>, kind: u32) -> Result<Value> {
    match kind {
        TYPE_UINT8 => Ok(Value::Number(read_u8(c)? as u64)),
        TYPE_INT8 => Ok(Value::Number(read_u8(c)? as i8 as i64 as u64)),
        TYPE_UINT16 => Ok(Value::Number(read_u16(c)? as u64)),
        TYPE_INT16 => Ok(Value::Number(read_u16(c)? as i16 as i64 as u64)),
        TYPE_UINT32 => Ok(Value::Number(read_u32(c)? as u64)),
        TYPE_INT32 => Ok(Value::Number(read_u32(c)? as i32 as i64 as u64)),
        TYPE_FLOAT32 => Ok(Value::Number(read_f32(c)? as u64)),
        TYPE_BOOL => Ok(Value::Number(read_u8(c)? as u64)),
        TYPE_STRING => Ok(Value::Text(read_string(c)?)),
        TYPE_UINT64 => Ok(Value::Number(read_u64(c)?)),
        TYPE_INT64 => Ok(Value::Number(read_u64(c)?)),
        TYPE_FLOAT64 => Ok(Value::Number(read_f64(c)? as u64)),
        TYPE_ARRAY => {
            let elem = read_u32(c)?;
            let len = read_u64(c)?;
            if elem == TYPE_STRING {
                // 逐项跳过字符串；部分 v3 导出器按 32 字节对齐数组元素，
                // 先按无对齐尝试，若长度异常则回退到按数组起点对齐。
                if len > 2_000_000 { return Err(anyhow!("GGUF 字符串数组过长：{len}")); }
                let array_base = c.position();
                let mut aligned = false;
                loop {
                    let probe = c.position();
                    let ok = (0..len).try_for_each(|_| {
                        if aligned {
                            let pos = c.position();
                            let rem = (pos - array_base) % 32;
                            if rem != 0 { c.seek(SeekFrom::Current((32 - rem) as i64))?; }
                        }
                        read_string(c).map(|_| ())
                    });
                    match ok {
                        Ok(()) => break,
                        Err(e) if !aligned => {
                            aligned = true;
                            c.seek(SeekFrom::Start(probe))?;
                            let _ = e;
                        }
                        Err(e) => return Err(e),
                    }
                }
            } else if let Some(w) = fixed_width(elem) {
                c.seek(SeekFrom::Current((len.saturating_mul(w)).min(1024 * 1024 * 16) as i64))?;
            } else {
                return Err(anyhow!("GGUF 不支持的数组元素类型：{elem}"));
            }
            Ok(Value::Skip)
        }
        _ => Ok(Value::Skip),
    }
}

// ---- 单元测试 ----

#[cfg(test)]
mod tests {
    use super::*;

    fn build_gguf(version: u32, pairs: &[(&str, u32, Vec<u8>)]) -> Vec<u8> {
        let mut out = Vec::new();
        out.extend_from_slice(GGUF_MAGIC);
        out.extend_from_slice(&version.to_le_bytes());
        out.extend_from_slice(&0u64.to_le_bytes());
        out.extend_from_slice(&(pairs.len() as u64).to_le_bytes());
        for (key, kind, val) in pairs {
            // GGUF v3 顶层字符串不做 32 字节对齐（对齐仅用于字符串数组元素）。
            out.extend_from_slice(&(key.len() as u64).to_le_bytes());
            out.extend_from_slice(key.as_bytes());
            out.extend_from_slice(&kind.to_le_bytes());
            if *kind == TYPE_STRING {
                out.extend_from_slice(&(val.len() as u64).to_le_bytes());
            }
            out.extend_from_slice(val);
        }
        out
    }

    /// 构造一个字符串数组 KV（Unsloth 等导出器采用无对齐字符串）。
    fn push_string_array(out: &mut Vec<u8>, key: &str, items: &[&str]) {
        out.extend_from_slice(&(key.len() as u64).to_le_bytes());
        out.extend_from_slice(key.as_bytes());
        out.extend_from_slice(&TYPE_ARRAY.to_le_bytes());
        out.extend_from_slice(&TYPE_STRING.to_le_bytes());
        out.extend_from_slice(&(items.len() as u64).to_le_bytes());
        for s in items {
            out.extend_from_slice(&(s.len() as u64).to_le_bytes());
            out.extend_from_slice(s.as_bytes());
        }
    }

    #[test]
    fn parse_v3_qwen3_metadata() {
        let pairs: Vec<(&str, u32, Vec<u8>)> = vec![
            ("general.architecture", TYPE_STRING, b"qwen3".to_vec()),
            ("general.name", TYPE_STRING, b"Qwen3 4B".to_vec()),
            ("general.file_type", TYPE_UINT32, 15u32.to_le_bytes().to_vec()),
            ("qwen3.block_count", TYPE_UINT32, 36u32.to_le_bytes().to_vec()),
            ("qwen3.context_length", TYPE_UINT32, 32768u32.to_le_bytes().to_vec()),
            ("tokenizer.chat_template", TYPE_STRING, b"{% if enable_thinking %}think{% endif %}".to_vec()),
        ];
        let buf = build_gguf(3, &pairs);
        let info = parse_header(&buf).unwrap();
        assert_eq!(info.version, 3);
        assert_eq!(info.architecture, "qwen3");
        assert_eq!(info.quantization, "Q4_K_M");
        assert_eq!(info.block_count, 36);
        assert_eq!(info.context_length, 32768);
        assert!(info.template_has_thinking);
        assert!(info.summary().contains("Q4_K_M"));
    }

    /// 真实 GGUF v3 顶层字符串无 padding；数组 KV 不应中断后续元数据读取。
    #[test]
    fn parse_v3_skips_string_arrays_and_keeps_template() {
        let mut buf = Vec::new();
        buf.extend_from_slice(GGUF_MAGIC);
        buf.extend_from_slice(&3u32.to_le_bytes());
        buf.extend_from_slice(&0u64.to_le_bytes());
        buf.extend_from_slice(&4u64.to_le_bytes());
        buf.extend_from_slice(&(20u64).to_le_bytes());
        buf.extend_from_slice(b"general.architecture");
        buf.extend_from_slice(&TYPE_STRING.to_le_bytes());
        buf.extend_from_slice(&(5u64).to_le_bytes());
        buf.extend_from_slice(b"qwen2");
        push_string_array(&mut buf, "tokenizer.ggml.tokens", &["hello", "world", "thinking"]);
        let key3 = b"qwen2.context_length";
        buf.extend_from_slice(&(key3.len() as u64).to_le_bytes());
        buf.extend_from_slice(key3);
        buf.extend_from_slice(&TYPE_UINT32.to_le_bytes());
        buf.extend_from_slice(&131072u32.to_le_bytes());
        let key4 = b"tokenizer.chat_template";
        buf.extend_from_slice(&(key4.len() as u64).to_le_bytes());
        buf.extend_from_slice(key4);
        buf.extend_from_slice(&TYPE_STRING.to_le_bytes());
        let tpl = b"{% if message['role'] == 'system' %}enable_thinking!{% endif %}";
        buf.extend_from_slice(&(tpl.len() as u64).to_le_bytes());
        buf.extend_from_slice(tpl);
        let info = parse_header(&buf).unwrap();
        assert_eq!(info.architecture, "qwen2");
        assert_eq!(info.context_length, 131072);
        assert!(info.template_has_thinking);
        assert!(info.template_has_system_role);
    }

    #[test]
    fn parse_v2_rejects_invalid_magic() {
        assert!(parse_header(b"NOTGGUF\x00\x00\x00\x00\x00\x00\x00").is_err());
        let buf = build_gguf(2, &[("general.architecture", TYPE_STRING, b"qwen2".to_vec())]);
        assert_eq!(parse_header(&buf).unwrap().architecture, "qwen2");
    }

    #[test]
    fn filename_quant_overrides_generic_type() {
        assert_eq!(detect_quant_from_name("Qwen3-8B-Q8_0.gguf"), "Q8_0");
        assert_eq!(detect_quant_from_name("model.gguf"), "");
    }
}
