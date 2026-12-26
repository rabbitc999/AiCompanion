//! 内置本机模型目录、显存估算与能力分级。
//!
//! 只维护元数据（公开 GGUF 仓库、量化档、思考与工具能力），不随程序分发权重；
//! 权重由用户在本机下载并校验后落到 `<data_dir>/models/`。

use super::gpu::GpuDevice;

// ---- 模型家族与能力等级 ----

/// 模型家族：决定 system prompt 兼容策略与采样参数。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ModelFamily {
    /// Qwen3：原生支持 system prompt 与 `enable_thinking` 模板变量。
    Qwen3,
    /// DeepSeek-R1-Distill-Qwen：base 微调，官方建议不使用 system prompt。
    R1DistillQwen,
    /// 自带 GGUF：按文件名与模板内容保守推断。
    Custom,
}

impl ModelFamily {
    /// 稳定区提示词是否可以直接放进 `Role::System`。
    pub fn supports_system_prompt(self) -> bool {
        self != ModelFamily::R1DistillQwen
    }
}

/// 小模型能力等级：用于自动降级 JSON 约束与插件工具调用。
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub enum Capability {
    /// 1.5B / 1.7B 等超小模型：关闭 JSON 约束与工具调用，走文本容错解析。
    Small,
    /// 4B 及以上：可稳定输出 JSON 与 function calling。
    Standard,
}

impl Capability {
    /// 是否允许 `response_format=json_object`。
    pub fn allow_json_mode(self) -> bool { self >= Capability::Standard }
    /// 是否允许向模型暴露插件工具定义。
    pub fn allow_tools(self) -> bool { self >= Capability::Standard }
}

/// 一条内置模型目录记录（默认 Q4_K_M 档）。
#[derive(Debug, Clone, Copy)]
pub struct ModelEntry {
    /// 简短 id，用于 `/local use <id>` 与 `[api].model` 别名。
    pub id: &'static str,
    /// 模型家族。
    pub family: ModelFamily,
    /// 参数量（十亿）。
    pub params_b: f32,
    /// Hugging Face 仓库。
    pub repo: &'static str,
    /// 量化档位标签。
    pub quant: &'static str,
    /// 默认 GGUF 文件名（下载失败时回退查 HF 文件树）。
    pub file: &'static str,
    /// Q4_K_M 权重体积估算（MiB）。
    pub weight_mib: u64,
    /// 建议上下文长度。
    pub ctx_recommended: u32,
    /// 是否支持思考模式。
    pub thinking: bool,
    /// 能力等级。
    pub capability: Capability,
    /// 一句话选型说明。
    pub note: &'static str,
}

impl ModelEntry {
    /// 用于 `--alias` 的稳定模型名。
    pub fn alias(&self) -> String {
        self.id.to_string()
    }
    /// HF 文件下载路径（`<repo>/resolve/main/<file>`）。
    pub fn download_path(&self) -> String {
        format!("{}/resolve/main/{}", self.repo, self.file)
    }
}

// ---- 内置目录 ----

/// Qwen3（1.7B 起，满足「1.1B 以上 + 带思考」的最小档）与 DeepSeek-R1-Distill-Qwen 系列。
pub const CATALOG: &[ModelEntry] = &[
    ModelEntry {
        id: "qwen3-1.7b", family: ModelFamily::Qwen3, params_b: 1.7,
        repo: "Qwen/Qwen3-1.7B-GGUF", quant: "Q4_K_M",
        file: "Qwen3-1.7B-Q4_K_M.gguf", weight_mib: 1220,
        ctx_recommended: 8192, thinking: true, capability: Capability::Small,
        note: "最小思考档，纯 CPU 也能跑，建议关插件工具与 JSON 约束",
    },
    ModelEntry {
        id: "qwen3-4b", family: ModelFamily::Qwen3, params_b: 4.0,
        repo: "Qwen/Qwen3-4B-GGUF", quant: "Q4_K_M",
        file: "Qwen3-4B-Q4_K_M.gguf", weight_mib: 2560,
        ctx_recommended: 8192, thinking: true, capability: Capability::Standard,
        note: "6 GB 显卡推荐，思考与工具调用平衡",
    },
    ModelEntry {
        id: "qwen3-8b", family: ModelFamily::Qwen3, params_b: 8.0,
        repo: "Qwen/Qwen3-8B-GGUF", quant: "Q4_K_M",
        file: "Qwen3-8B-Q4_K_M.gguf", weight_mib: 5000,
        ctx_recommended: 8192, thinking: true, capability: Capability::Standard,
        note: "12 GB 显卡推荐，人格与军师角色表现更稳",
    },
    ModelEntry {
        id: "qwen3-14b", family: ModelFamily::Qwen3, params_b: 14.0,
        repo: "Qwen/Qwen3-14B-GGUF", quant: "Q4_K_M",
        file: "Qwen3-14B-Q4_K_M.gguf", weight_mib: 8700,
        ctx_recommended: 8192, thinking: true, capability: Capability::Standard,
        note: "16 GB 显卡推荐，接近云端小模型质量",
    },
    ModelEntry {
        id: "r1-distill-qwen-1.5b", family: ModelFamily::R1DistillQwen, params_b: 1.5,
        repo: "unsloth/DeepSeek-R1-Distill-Qwen-1.5B-GGUF", quant: "Q4_K_M",
        file: "DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf", weight_mib: 1100,
        ctx_recommended: 8192, thinking: true, capability: Capability::Small,
        note: "推理链突出，稳定区提示词会并入首条用户消息",
    },
    ModelEntry {
        id: "r1-distill-qwen-7b", family: ModelFamily::R1DistillQwen, params_b: 7.0,
        repo: "unsloth/DeepSeek-R1-Distill-Qwen-7B-GGUF", quant: "Q4_K_M",
        file: "DeepSeek-R1-Distill-Qwen-7B-Q4_K_M.gguf", weight_mib: 4700,
        ctx_recommended: 8192, thinking: true, capability: Capability::Standard,
        note: "8 GB 显卡可跑，DeepSeek 蒸馏主力档",
    },
    ModelEntry {
        id: "r1-distill-qwen-14b", family: ModelFamily::R1DistillQwen, params_b: 14.0,
        repo: "unsloth/DeepSeek-R1-Distill-Qwen-14B-GGUF", quant: "Q4_K_M",
        file: "DeepSeek-R1-Distill-Qwen-14B-Q4_K_M.gguf", weight_mib: 9000,
        ctx_recommended: 8192, thinking: true, capability: Capability::Standard,
        note: "16 GB 显卡推荐，思考链更长，建议设推理预算",
    },
    ModelEntry {
        id: "r1-distill-qwen-32b", family: ModelFamily::R1DistillQwen, params_b: 32.0,
        repo: "unsloth/DeepSeek-R1-Distill-Qwen-32B-GGUF", quant: "Q4_K_M",
        file: "DeepSeek-R1-Distill-Qwen-32B-Q4_K_M.gguf", weight_mib: 20000,
        ctx_recommended: 4096, thinking: true, capability: Capability::Standard,
        note: "24 GB 显卡需缩短上下文或降量化",
    },
];

/// 按 id 精确查找内置模型。
pub fn by_id(id: &str) -> Option<&'static ModelEntry> {
    CATALOG.iter().find(|m| m.id.eq_ignore_ascii_case(id.trim()))
}

/// 从权重文件名或路径推断内置模型（用于自带 GGUF 时的兼容策略）。
pub fn infer_family(path: &str) -> (ModelFamily, Capability) {
    let lower = path.to_lowercase();
    if lower.contains("r1-distill") || lower.contains("r1_0528") {
        let cap = if lower.contains("1.5b") { Capability::Small } else { Capability::Standard };
        return (ModelFamily::R1DistillQwen, cap);
    }
    if lower.contains("qwen3") {
        let cap = if lower.contains("0.6b") || lower.contains("1.7b") { Capability::Small } else { Capability::Standard };
        return (ModelFamily::Qwen3, cap);
    }
    (ModelFamily::Custom, Capability::Standard)
}

// ---- 显存估算与适配 ----

/// 估算运行所需显存（MiB）：权重 + 运行时开销 + KV cache。
///
/// KV 经验式 `ctx * (0.08 + params_b * 0.025)` 偏保守，留足余量避免 OOM；
/// 实际占用以启动日志里的 `load_tensors` 分层与 KV cache 行为准。
pub fn estimate_vram_mib(weight_mib: u64, ctx: u32, params_b: f32) -> u64 {
    let kv = (ctx as f64) * (0.08 + params_b as f64 * 0.025);
    (weight_mib as f64 * 1.08 + kv + 256.0).round() as u64
}

/// 模型与当前显存的匹配等级。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FitLevel {
    /// 可全量 GPU 卸载（含 KV cache）。
    FullGpu,
    /// 权重可放进显存，需缩小上下文或减少卸载层数。
    Partial,
    /// 单卡放不下，只能纯 CPU / 多卡切分。
    CpuOnly,
}

impl FitLevel {
    /// 用于目录展示的中文标签。
    pub fn label(self) -> &'static str {
        match self {
            FitLevel::FullGpu => "可全量 GPU",
            FitLevel::Partial => "需分层/缩上下文",
            FitLevel::CpuOnly => "仅 CPU/多卡",
        }
    }
}

/// 判断某模型在给定显存下的适配等级。
pub fn fit_level(entry: &ModelEntry, vram_mib: u64) -> FitLevel {
    if vram_mib == 0 { return FitLevel::CpuOnly; }
    let need = estimate_vram_mib(entry.weight_mib, entry.ctx_recommended, entry.params_b);
    if vram_mib >= need {
        FitLevel::FullGpu
    } else if vram_mib >= (entry.weight_mib as f64 * 1.05) as u64 {
        FitLevel::Partial
    } else {
        FitLevel::CpuOnly
    }
}

/// 按显存从大到小排序目录，方便向导优先推荐能跑得动的模型。
pub fn recommended_for_vram(vram_mib: u64) -> Vec<(&'static ModelEntry, FitLevel)> {
    let mut rows: Vec<(&'static ModelEntry, FitLevel)> = CATALOG.iter()
        .map(|m| (m, fit_level(m, vram_mib)))
        .collect();
    rows.sort_by(|a, b| {
        let rank = |f: FitLevel| match f { FitLevel::FullGpu => 0, FitLevel::Partial => 1, FitLevel::CpuOnly => 2 };
        rank(a.1).cmp(&rank(b.1)).then_with(|| b.0.params_b.total_cmp(&a.0.params_b))
    });
    rows
}

/// 结合设备列表给出建议上下文长度（显存紧张时缩到 4096）。
pub fn suggest_ctx(entry: &ModelEntry, devices: &[GpuDevice]) -> u32 {
    let vram = super::gpu::max_vram_mib(devices);
    if vram == 0 { return 4096.min(entry.ctx_recommended); }
    let need = estimate_vram_mib(entry.weight_mib, entry.ctx_recommended, entry.params_b);
    if vram >= need { entry.ctx_recommended } else { 4096.min(entry.ctx_recommended) }
}

// ---- 单元测试 ----

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn catalog_covers_qwen3_and_r1_distill_above_1_1b() {
        assert!(CATALOG.len() >= 8);
        assert!(CATALOG.iter().all(|m| m.params_b >= 1.1));
        assert!(CATALOG.iter().all(|m| m.thinking));
        assert!(by_id("qwen3-1.7b").is_some());
        assert!(by_id("r1-distill-qwen-1.5b").is_some());
        assert_eq!(by_id("QWEN3-4B").unwrap().id, "qwen3-4b");
    }

    #[test]
    fn r1_distill_disables_system_prompt_and_small_disables_tools() {
        let r1 = by_id("r1-distill-qwen-7b").unwrap();
        assert!(!r1.family.supports_system_prompt());
        assert!(r1.capability.allow_tools());
        let small = by_id("qwen3-1.7b").unwrap();
        assert!(!small.capability.allow_json_mode());
        assert!(!small.capability.allow_tools());
    }

    #[test]
    fn vram_estimate_matches_conservative_planning() {
        let m = by_id("qwen3-4b").unwrap();
        let need = estimate_vram_mib(m.weight_mib, 8192, m.params_b);
        assert!((4200..=5500).contains(&need), "need={need}");
        assert_eq!(fit_level(m, 6144), FitLevel::FullGpu);
        assert_eq!(fit_level(m, 3072), FitLevel::Partial);
        assert_eq!(fit_level(m, 1024), FitLevel::CpuOnly);
    }

    #[test]
    fn recommendation_sorts_fit_first_then_size() {
        let rows = recommended_for_vram(6144);
        assert_eq!(rows[0].1, FitLevel::FullGpu);
        assert!(rows.iter().all(|(m, _)| m.params_b >= 1.5));
    }

    #[test]
    fn infer_family_from_custom_filename() {
        assert_eq!(infer_family("models/DeepSeek-R1-Distill-Qwen-7B-Q4_K_M.gguf").0, ModelFamily::R1DistillQwen);
        assert_eq!(infer_family("models/Qwen3-1.7B-Q8_0.gguf").1, Capability::Small);
        assert_eq!(infer_family("models/other.gguf").0, ModelFamily::Custom);
    }
}
