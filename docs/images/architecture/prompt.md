# architecture · 重绘说明

三层结构图，嵌在 README「工作原理」一节。三件套：本文件说明意图，`index.html` 是源文件，
`architecture.png` 是读者看到的图（从 HTML 无头导出，改了 HTML 必须重新导出，不要直接改 PNG）。

## Must preserve

- 三层与命名以 `AGENTS.md`「结构」一节为准，目录在 `app/src/main/java/com/mario/assistant/`：
  - `application/`：四个运行器（`DailyCheckinRunner`、`WelfareTaskRunner`、`ForestEnergyRunner`、
    `ForestTaskRunner`），只做编排；
  - `domain/`：纯 JVM 判定，全部有单元测试；
  - `infrastructure/`：无障碍树（`UiTree`）、OCR（`MlKitTextReader`）、手势与返回（`Gestures`）、
    启动与日志（`DeviceEnvironment`、`Diag`）。
- 两条关系：编排层「问怎么判」指向判定层（主线，墨蓝）；编排层「看屏幕、做动作」指向设备能力层（辅线）。
  判定层不依赖设备能力层，两层之间不画线。
- 「纯 JVM 判定」是唯一的焦点节点：项目的核心约定是判定逻辑放 `domain/` 并配单测。
  README 正文里强调的也是「判」，与焦点一致。

## Suggested additions

- 暂无。运行器内部的阶段（stage 0–5）、各任务的状态机不进这张图。

## Visual direction

- 自上而下一层带 + 两个并列的框；并列的运行器用细竖线分隔，不各画一张卡。
- 全部坐标对齐 4 的倍数；字号 18 / 20 / 22（18 是全图最小字号，按 README 正文栏约 880px 显示约 13px）。

## Sister boundaries

- 四棒任务的先后顺序在 `../flow/`，本图只画分层与依赖。
- 每一棒具体怎么做，在 README「各任务怎么做」。
