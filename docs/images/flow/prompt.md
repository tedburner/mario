# flow · 重绘说明

一键自动化流程图，嵌在 README「一键自动化」一节。三件套：本文件说明意图，`index.html` 是源文件，
`flow.png` 是读者看到的图（从 HTML 无头导出，改了 HTML 必须重新导出，不要直接改 PNG）。

## Must preserve

- 顺序固定：每日签到 → 起点任务 → 森林能量 → 森林任务。依据 `app/src/main/java/com/mario/assistant/TaskService.java`
  的 `armAutomation()`：`startChain(DailyCheckinRunner, WelfareTaskRunner, ForestEnergyRunner, ForestTaskRunner)`。
- 入口只有一个「自动化」按钮，出口是结果汇总（完成 N / 未确认 N）。
- 「点「自动化」」是唯一的焦点节点（墨蓝描边 + 浅蓝底），其余都是标准节点。
- 节点第二行只写对象短语（名单、福利中心广告、自己和好友、浏览领取抽奖），不写句子，不写耗时。

## Suggested additions

- 暂无。耗时属于会变的实测数据，放在 README 正文，不进图。

## Visual direction

- 从左到右一条主线：入口胶囊 → 四个等宽节点 → 出口胶囊。节点宽 128、间距 32，箭头两端落在节点边上。
- 全部坐标对齐 4 的倍数；纸色底 + 点纹，象牙色节点，近黑描边，开口箭头。

## Sister boundaries

- 三层结构（流程编排 / 纯 JVM 判定 / 设备能力）在 `../architecture/`，本图不画内部结构。
- 每一棒具体怎么做，在 README「各任务怎么做」，本图不展开。
