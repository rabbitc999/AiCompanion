# 语言增强包

- **作者**：小兔糖糖_OvO（`rabbitc`）
- **访问别名**：`rabbitc.language-boost`
- **版本**：2.0.0

## 能做什么

在 `on_prompt` 里读配置后才决定是否注入 SKILL。它是「表层语气层」，不改变角色人格和事实结论。

## 五档风格

温柔 / 傲娇 / 文艺 / 简洁 / 毒舌。每档有独立文案文件：

- `styles/gentle.md`
- `styles/tsundere.md`
- `styles/literary.md`
- `styles/concise.md`
- `styles/sarcastic.md`

每个文件包含目标、强度 1–5 锚点、必须做、不要做与改写示例。

## 配置项

- 强度 1–5（0 或不启用时不注入）；语言；适用范围；软性偏好 / 硬性要求。
- 额外要求与禁用词（逗号分隔）会在注入片段中优先于默认风格。
- 修改任意设置后 `on_settings_changed` 清空文案缓存，下一条消息立即生效。

## 优先级

安全与事实 > 用户当轮要求 > 角色设定 > 自定义要求 > 风格偏好。
