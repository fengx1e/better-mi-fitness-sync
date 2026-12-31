# 个人运动健康数据中心 · ChatGPT Sites 私有插件 (`site-plugin`)

基于 **ChatGPT Sites（Cloudflare Workers + 原生 D1 SQLite，最高 10 GB）** 托管的个人私有 MCP 插件，将 **小米运动健康（中国区精准去重数据）** 与 **「来硬的」力量训练明细** 融合在同一套 **北京时间（`Asia/Shanghai`, UTC+8）** 时间轴下，供个人在 ChatGPT（Web / 桌面 / Android）中直接查询分析。

> 同时支持导出部署到个人 Cloudflare Workers + D1（方案 B），零第三方 npm 依赖。

---

## 「来硬的」新旧 v2 备份兼容

二合一站点使用整合后的「来硬的」源码生成 44 个训练工具，加上 9 个健康与融合工具。两组同步路径 `/laiyingde/v1/*`、`/gangji/v1/*` 共用上传密钥、快照、变更队列及原有二合一站点的 `gangji_*` 表。保留已执行的迁移，升级无需清库。这里不涉及把另一套独立站点的 `laiyingde_*` 表合并到现有数据库。

- `GET /hub/v1/laiyingde/export` 返回 `laiyingde-backup`。旧地址 `GET /hub/v1/gangji/export` 仅把外层标识改为 `gangji-backup`，兼容旧中枢。训练主键沿用 `gangji:<session>`，同一训练只保留一份。
- `GET /hub/v1/health/export` 支持北京时间日期范围与 `include_hr=false`。未升级的原版训练站点返回 404 时，手机隐藏健康区域。新手机向旧站点同步时，仅在新同步路径返回 404 后改用旧路径、旧请求头和备份标识。
- 有运动明细时，`include_hr=true` 额外返回 `workoutHeartRate`。按秒合并与训练时间重叠的部分，空列表保留缺失。旧版全天数据仍可读取。`include_hr=false` 同时省略运动明细和全天心率数组。
- 两款 Android App 在同一手机上可直接读取运动心率，打开「来硬的 → 我的 → 显示训练心率」即可。此功能不依赖 Site，也不启用云同步。
- 先更新二合一站点，再升级中枢和「来硬的」。沿用原来的网关令牌、上传密钥和同步设置。只有开启「同步训练设置」才会上传排程。

详见[双向对接与心率匹配说明](../docs/laiyingde-integration-spec.md)。

查询单组指标时可向 `get_exercise_heart_rate` 传入 `timeline_limit: 0` 以省略大数组。逐秒查看时可传入 `timeline_limit`（1 至 1000）和 `timeline_offset`，按 `sessionTimelinePage.nextOffset` 继续取下一页。省略这两个参数时仍返回完整曲线。分页只影响输出的采样列表，所有统计与缺口判断始终使用完整数据。

### 本地三端回归

在 `site-plugin` 运行下列命令。默认读取中枢仓库旁的 `laiyingde` 目录，也可设置 `GANGJI_REPO`，或在命令后追加 `--gangji <来硬的整合工作树>`。测试使用构造数据，不读取真实健康记录。

```sh
node scripts/test-integrated.mjs
node scripts/test-integrated.mjs --native
```

第一条命令构建独立版和二合一版，运行 Node 24、内存 SQLite、模拟 D1 及手机页面模块测试。第二条额外执行两端 JVM 测试，需要 JDK 21、Android SDK、手机项目的小米 AAR、PATH 中的 Gradle 9.7.1 和已缓存的 Gradle 依赖。手机使用真实勾选逻辑、序列化和压缩代码，站点处理上传及授权，中枢 Kotlin 读取两种导出并比对全程心率、单组恢复、体成分、计划和排程。断言失败会使测试退出。两端测试数据保存在各自的 `build/hub-e2e`。调试过程不连接线上网关和手表。

## 核心特性

1. **严格私有双层鉴权**（与「来硬的」私有 Sites 方案完全一致）：
   - **私有 Sites 网关层**：手机端携带 `OAI-Sites-Authorization: Bearer <Sites bypass token>` 通过 OpenAI 私有站点网关（站点可见性保持 **`Only me`**）；
   - **插件业务密钥层**：手机端携带 `Authorization: Bearer <上传密钥>`，服务端仅在 D1 保存 SHA-256 哈希，可在 `/manage/sync` 随时更换或作废；
   - **MCP 调用层**：严格校验站点所有者的 `oai-authenticated-user-id`，持有上传密钥不能调用 MCP。
2. **原生兼容双数据源**：
   - **`PUT /hub/v1/health`**：接收本仓库 Android App 上传的小米健康数据（支持 gzip 或明文 JSON、`merge: true` 增量合并历史天数、`409` 防旧快照回退）；
   - **`PUT /laiyingde/v1/backup`**：与 **「来硬的」** Android App 内置「同步到 ChatGPT」协议完全兼容（`v1/v2`），可直接把「来硬的」训练明细同步到同一个站点；
   - **`GET /hub/v1/health/export`**：供健身软件按日期范围回读清洗后的北京时间健康汇总与心率采样。
3. **10 个内置 MCP 工具（全北京时间、公制单位）**：
   - `get_health_summary`：每日/多日健康汇总（步数、距离、热量、睡眠、心率、静息心率、血氧、体重、HRV、训练概况）
   - `get_sleep`：睡眠入睡/起床时间、深/浅/REM/清醒分期与占比
   - `get_heart_rate`：指定日期或精确北京时间区间的心率采样曲线与区间分布
   - `get_recovery_metrics`：近 N 天恢复指标趋势（睡眠、静息心率基线差值、HRV、血氧、训练负荷）
   - `get_workout_history`：融合「来硬的」力量训练与小米运动记录（自动按时间重叠合并，不双计）
   - `get_workout_detail`：单次训练完整动作、每组重量/次数/RPE/容量 + 同期心率与睡眠上下文
   - `get_exercise_heart_rate`：**训练动作/每组心率匹配与休息 60 秒后心率回落分析**
   - `get_training_trends`：多周训练容量、特定动作（如卧推）最大重量与估算 1RM 趋势 + 睡眠/RHR 关联
   - `search_workouts`：按动作名或训练标题检索历史记录
   - `get_sync_status`：查看小米健康与「来硬的」数据的同步状态、日期覆盖与完整度

---

## 本地构建与单元测试（Node.js 24+）

```powershell
cd site-plugin
node scripts/build.mjs
node --test test/hub.test.mjs
```

构建产物位于 `site-plugin/dist/`：
- `dist/server/index.js`（单文件 Worker + MCP Server）
- `dist/.openai/hosting.json`（`d1: "DB"`, `capabilities: ["mcp"]`）
- `dist/drizzle/0000_health_hub.sql`（D1 建表迁移）

---

## 部署到 ChatGPT Sites（个人或朋友自行部署流程）

1. 在 ChatGPT（Plus / Pro）中新建一个私有 **ChatGPT Site**（访问权限设为 **Only me / 仅自己可见**），启用 **D1 数据库（绑定名 `DB`）** 与 **MCP** 能力，并应用迁移 `drizzle/0000_health_hub.sql` 及打包产物 `dist/server/index.js`（如使用本地 source helper，可运行 `node scripts/stage.mjs <Sites 本地目录>` 后执行 `node scripts/build.mjs`）。
2. 发布 Site 并自动生成私有 MCP 插件（在 ChatGPT 对话中启用「个人运动健康数据中心」）。
3. 浏览器用自己的 ChatGPT 账号打开私有站点 `/manage/sync`，点击 **「生成上传密钥」** 并复制保存（仅显示一次）。
4. 在 Sites 设置页面生成/复制 **Sign in with ChatGPT bypass token**（用于 `OAI-Sites-Authorization`）。
5. 在手机端 **Better Mi Fitness Sync**（以及可选的 **「来硬的」** App）填入：
   - 站点 HTTPS 基地址（`https://<your-site>`）
   - Sites 网关令牌（`OAI-Sites-Authorization`）
   - 上传密钥（`Authorization`）
6. 点击「测试连接」并执行一次同步，随后即可在手机/网页 ChatGPT 中直接用中文提问（如：“查一下我 12 月 7 日的健康汇总和卧推心率”）。
