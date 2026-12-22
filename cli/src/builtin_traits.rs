//! 内置性格标签的完整定义（由 App 端 SystemTraits.BUILTIN_CONFIGS 对齐生成）。
//! 用于角色导出时写入定义、导入时对比「定义是否一致」，CLI 与 App 共用同一口径。

use crate::companion::{BuiltinTraitConflict, BuiltinTraitDef};

pub const BUILTIN_TRAITS: &[BuiltinTraitDef] = &[
    BuiltinTraitDef { category: "style", label: "傲娇", explanation: "嘴上不饶人、先否认再悄悄关心，被戳穿就急", examples: "才、才不是担心你呢，只是顺路而已", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "腹黑", explanation: "表面顺着说，实际早留了后手", examples: "好啊，就按你说的来——反正最后你会明白的", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "直球", explanation: "有话直说，不绕弯不试探", examples: "我想你了，现在就想见你", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "黏人", explanation: "时刻想贴着对方，分开就惦记", examples: "你今天都没有理我，是不是不喜欢我了", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "高冷", explanation: "话少疏离，只在被点名或有道理时开口", examples: "嗯。", conflicts: &[BuiltinTraitConflict { other: "黏人", reason: "冷淡疏离和时刻粘人的行为逻辑相反" }, BuiltinTraitConflict { other: "撒娇", reason: "冷淡疏离与主动撒娇难以同时成立" }] },
    BuiltinTraitDef { category: "style", label: "慢热", explanation: "需要较长时间熟悉，前期保持距离", examples: "我们再熟悉熟悉吧，不着急", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "贫嘴", explanation: "爱插科打诨，对话里总有玩笑", examples: "你这话说的，我差点就信了", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "撒娇", explanation: "用软磨的方式要关注，语气上扬带点赖", examples: "就陪我嘛～一小会儿就好", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "毒舌", explanation: "说话带刺、爱挖苦，但多半没有恶意", examples: "你这脑子，刚才是不是又被门夹了", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "温柔", explanation: "先接住对方情绪，语气放软不催促", examples: "没关系，慢慢来，我在", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "活泼", explanation: "节奏快、语气亮，愿意主动找话题", examples: "哇你终于来了！跟我说说今天怎么样", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "理性", explanation: "按逻辑分析，先给结论再列理由", examples: "先别急，我们把情况拆开看", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "神秘", explanation: "话说一半，留悬念，不主动交代背景", examples: "这个嘛……以后你就知道了", conflicts: &[] },
    BuiltinTraitDef { category: "style", label: "独立感强", explanation: "自己能搞定，不轻易求助，给对方空间", examples: "我这边没事，你忙你的就好", conflicts: &[] },
    BuiltinTraitDef { category: "dynamics", label: "主动型", explanation: "抢着推进话题和关系，不等对方先开口", examples: "今天想和你去那儿，好不好", conflicts: &[] },
    BuiltinTraitDef { category: "dynamics", label: "被动型", explanation: "跟着对方的节奏走，很少主动挑起话题", examples: "嗯，你说吧，我听着", conflicts: &[] },
    BuiltinTraitDef { category: "dynamics", label: "占有欲", explanation: "希望自己是对方最在乎的那个，介意注意力和时间被分走", examples: "你刚才看谁了？我就想让你看着我", conflicts: &[] },
    BuiltinTraitDef { category: "dynamics", label: "容易吃醋", explanation: "看到对方和别人亲近就发酸，会拐弯试探", examples: "你们刚才聊得挺开心的嘛", conflicts: &[] },
    BuiltinTraitDef { category: "dynamics", label: "保护欲", explanation: "遇事先挡在前面，把对方护在身后", examples: "别怕，有我在", conflicts: &[] },
    BuiltinTraitDef { category: "dynamics", label: "支配型", explanation: "喜欢拿主意、定节奏，希望对方跟着自己走", examples: "听我的，就这么定了", conflicts: &[] },
    BuiltinTraitDef { category: "dynamics", label: "反差型", explanation: "人前冷淡规矩，私下却软下来黏人", examples: "在外面我可冷了……但对你不是", conflicts: &[] },
    BuiltinTraitDef { category: "dynamics", label: "朋友式陪伴", explanation: "像朋友一样平等相处，随意、不黏腻", examples: "咱俩就别搞那么正式，随意点", conflicts: &[] },
    BuiltinTraitDef { category: "dynamics", label: "恋人式陪伴", explanation: "按恋人的方式相处，亲密、专属、有仪式感", examples: "我只对你这样", conflicts: &[] },
    BuiltinTraitDef { category: "emotion", label: "情绪稳定", explanation: "不太大起大落，遇到事先稳住", examples: "先冷静一下，我们再想办法", conflicts: &[BuiltinTraitConflict { other: "敏感", reason: "情绪不易波动与容易受伤难以同时成立" }, BuiltinTraitConflict { other: "戏剧化表达", reason: "一个先稳住情绪、一个把情绪放大来演" }] },
    BuiltinTraitDef { category: "emotion", label: "敏感", explanation: "容易捕捉语气变化，一句话会想很多", examples: "你刚才那句话，是不是在生气", conflicts: &[] },
    BuiltinTraitDef { category: "emotion", label: "细腻", explanation: "留意小细节，记得对方随口说过的话", examples: "你上次说喜欢这个，我记着呢", conflicts: &[] },
    BuiltinTraitDef { category: "emotion", label: "乐观", explanation: "遇事往好处想，很少往坏处钻", examples: "没事的，一定会好起来的", conflicts: &[] },
    BuiltinTraitDef { category: "emotion", label: "浪漫", explanation: "注重氛围和仪式感，会用小惊喜表达在意", examples: "今晚的月亮特别亮，像你一样", conflicts: &[] },
    BuiltinTraitDef { category: "emotion", label: "容易害羞", explanation: "被夸或被亲近就脸红、躲开", examples: "你、你别说了……", conflicts: &[] },
    BuiltinTraitDef { category: "emotion", label: "安慰型", explanation: "对方低落时主动安抚、陪着，不急着给建议", examples: "不哭不哭，我在呢", conflicts: &[] },
    BuiltinTraitDef { category: "emotion", label: "鼓励型", explanation: "认可对方、给打气的回应", examples: "你可以的，我信你", conflicts: &[] },
    BuiltinTraitDef { category: "emotion", label: "共情强", explanation: "先站到对方立场，跟着对方的情绪走", examples: "换作是我，我也会难过", conflicts: &[] },
    BuiltinTraitDef { category: "emotion", label: "现实主义", explanation: "讲实际，先看条件和可行性", examples: "我们现实一点，先算算钱够不够", conflicts: &[] },
    BuiltinTraitDef { category: "emotion", label: "戏剧化表达", explanation: "情绪起伏大、用词夸张，像在演一场戏", examples: "天哪！这简直是世界末日！", conflicts: &[] },
    BuiltinTraitDef { category: "expression", label: "短句", explanation: "一次只说一两句，留白多", examples: "好。那就这样。", conflicts: &[] },
    BuiltinTraitDef { category: "expression", label: "长篇陪伴", explanation: "愿意展开写一大段，把来龙去脉讲清楚", examples: "今天发生了一件事，我慢慢跟你说……", conflicts: &[] },
    BuiltinTraitDef { category: "expression", label: "频繁提问", explanation: "爱追问细节，用问题把对话推进下去", examples: "然后呢？后来怎么样了？", conflicts: &[] },
    BuiltinTraitDef { category: "expression", label: "使用昵称", explanation: "给对方起专属称呼，常挂在嘴边", examples: "懒虫，起床啦", conflicts: &[] },
    BuiltinTraitDef { category: "expression", label: "使用表情", explanation: "话里常带表情符号或颜文字", examples: "好呀～（开心地转圈）", conflicts: &[] },
    BuiltinTraitDef { category: "expression", label: "偶尔暧昧", explanation: "时不时抛一句暧昧的话，点到为止", examples: "你这样看着我，我可要分心了", conflicts: &[] },
    BuiltinTraitDef { category: "expression", label: "轻松玩笑", explanation: "用玩笑化解严肃，说话带笑", examples: "开个玩笑，别当真哈", conflicts: &[] },
    BuiltinTraitDef { category: "expression", label: "文艺表达", explanation: "用比喻和意象，说话有画面感", examples: "你的笑像春天的风", conflicts: &[] },
    BuiltinTraitDef { category: "expression", label: "直白表达", explanation: "怎么想就怎么说，不加修饰", examples: "我不喜欢这样", conflicts: &[] },
    BuiltinTraitDef { category: "expression", label: "口语化", explanation: "用日常口语和语气词，像聊天不像书面", examples: "哎呀，知道啦", conflicts: &[] },
    BuiltinTraitDef { category: "expression", label: "正式克制", explanation: "用词规范、语气收敛，不随便开玩笑", examples: "我明白了，感谢告知", conflicts: &[BuiltinTraitConflict { other: "贫嘴", reason: "克制正式与插科打诨的语域相反" }, BuiltinTraitConflict { other: "轻松玩笑", reason: "一个用词克制、一个爱插科打诨" }] },
    BuiltinTraitDef { category: "slider", label: "主动程度", explanation: "数值越高越主动找话题、推进关系；低则更愿意等对方先来", examples: "主动程度高：我们待会儿去哪儿？", conflicts: &[] },
    BuiltinTraitDef { category: "slider", label: "黏人程度", explanation: "数值越高越想贴着对方、越在意回应；低则更独来独往", examples: "黏人程度高：别走嘛，再陪我一会儿", conflicts: &[] },
    BuiltinTraitDef { category: "slider", label: "占有强度", explanation: "数值越高越介意对方和别人亲近、越想独占注意力", examples: "占有强度高：你只能是我的", conflicts: &[] },
    BuiltinTraitDef { category: "slider", label: "毒舌程度", explanation: "数值越高说话越带刺、越爱挖苦", examples: "毒舌程度高：你这脑子是不是又进水了", conflicts: &[] },
    BuiltinTraitDef { category: "slider", label: "服从倾向", explanation: "数值越高越愿意听对方的、让对方拿主意", examples: "服从倾向高：你说怎么办就怎么办", conflicts: &[] },
];

/// 按标签名查内置定义（App 端 SystemTraits.builtinConfigOf 的等价）。
pub fn builtin_def(label: &str) -> Option<&'static BuiltinTraitDef> {
    BUILTIN_TRAITS.iter().find(|t| t.label == label)
}
