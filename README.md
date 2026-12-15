# 设计稿是怎么生成的（完整可复现）

**先澄清一个误解**：设计图不是"把 App 源码自动转成 HTML"，也不是 AI 一键渲染。
它是我**手写了一份 HTML/CSS 设计稿**，再用 Playwright 无头浏览器截图得到的 PNG。
所以：
- 对"所有开源应用一键转换 UI"——**做不到**。那需要另写一个「Android 布局/Compose → DOM/CSS」转换器（解析 XML/Compose AST 再映射），是独立工程。
- 但"照着任意 App 的截图/源码，手写等价 HTML 设计稿"——**可以做**，本文就是可复现模板。

## 三个文件

```
design/
├── design.html   # 手写的设计稿（内联 CSS 画 6 个屏幕）
├── shot.js       # Playwright 截图脚本
└── preview.png   # 生成的预览图
```

## 生成命令（一键）

```bash
# 依赖：/workspace/node_modules/playwright（已安装）
cd /workspace/dance-recorder/design
NODE_PATH=/workspace/node_modules node shot.js
# 产出 preview.png
```

`shot.js` 核心：
```js
const { chromium } = require('playwright');
const b = await chromium.launch({args:['--no-sandbox']});
const p = await b.newPage({viewport:{width:1400,height:1100},deviceScaleFactor:1.5});
await p.goto('file:///workspace/dance-recorder/design/design.html');
await p.waitForTimeout(600);
await p.screenshot({path:'preview.png', fullPage:true});
```

## design.html 是怎么"对照 App"手写的

| App 里的东西 | HTML 里怎么画 |
|---|---|
| 主页面大卡片 | `.bigcard` 一个 `div`，红色渐变 + 圆角 + 阴影 |
| 胶囊悬浮窗 | `.capsule` 一个 `div`，红点用 CSS `@keyframes pulse` 脉冲 |
| 展开预览框 | `.expanded` 一个 `div` + 顶部切摄/收起圆钮 + 底部结束条 |
| 储存页视频墙 | `.grid` CSS Grid 3 列，`gap:2px`、圆角 3px |
| 关于页 logo | `.logo` 四个 `<i>` 取景角 + 中心红点 |
| 结束飞入动画 | `@keyframes fly` 位移+缩放+淡出 |
| 桌面图标 | 两个 `div` 画青底/白底 + 取景框红点 |

颜色全部来自 App 的 Theme.kt / 设计约定（#F5F5F5 / #FF453A / #00A88F）。

## 为什么这样有效
HTML+CSS 的布局/圆角/阴影/动画，跟 Jetpack Compose 的 Modifier 一一对应，
所以"手写 HTML 设计稿"能高保真预览 App 的最终观感，且比改 Compose 代码再截图迭代快得多。
