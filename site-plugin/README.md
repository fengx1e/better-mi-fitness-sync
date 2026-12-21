# 个人运动健康数据中心 · ChatGPT Sites 私有插件 (`site-plugin`)

基于 **ChatGPT Sites（Cloudflare Workers + 原生 D1 SQLite，最高 10 GB）** 托管的个人私有 MCP 插件，将 **小米运动健康（中国区精准去重数据）** 与 **杠迹（来硬的）/ 力量训练明细** 融合在同一套 **北京时间（`Asia/Shanghai`, UTC+8）** 时间轴下，供个人在 ChatGPT（Web / 桌面 / Android）中直接查询分析。

> 同时支持导出部署到个人 Cloudflare Workers + D1（方案 B），零第三方 npm 依赖。

---

## 核心特性

1. **严格私有双层鉴权**（与 `杠迹` 私有 Sites 方案完全一致）：
   - **私有 Sites 网关层**：手机端携带 `OAI-Sites-Authorization: Bearer <Sites bypass token>` 通过 OpenAI 私有站点网关（站点可见性保持 **`Only me`**）；
   - **插件业务密钥层**：手机端携带 `Authorization: Bearer <上传密钥>`，服务端仅在 D1 保存 SHA-256 哈希，可在 `/manage/sync` 随时更换或作废；
   - **MCP 调用层**：严格校验站点所有者的 `oai-authenticated-user-id`，持有上传密钥不能调用 MCP。
2. **原生兼容双数据源**：
   - **`PUT /hub/v1/health`**：接收本仓库 Android App 上传的小米健康数据（支持 gzip 或明文 JSON、`merge: true` 增量合并历史天数、`409` 防旧快照回退）；
   - **`PUT /gangji/v1/backup`**：与 **杠迹（来硬的）** Android App 内置「同步到 ChatGPT」协议完全兼容（`v1/v2`），可直接把杠迹训练明细同步到同一个站点；
   - **`GET /hub/v1/health/export`**：供健身软件按日期范围回读清洗后的北京时间健康汇总与逐分钟心率。
3. **10 个内置 MCP 工具（全北京时间、公制单位）**：
   - `get_health_summary`：每日/多日健康汇总（步数、距离、热量、睡眠、心率、静息心率、血氧、体重、HRV、训练概况）
   - `get_sleep`：睡眠入睡/起床时间、深/浅/REM/清醒分期与占比
   - `get_heart_rate`：指定日期或精确北京时间区间的逐分钟心率曲线与区间分布
   - `get_recovery_metrics`：近 N 天恢复指标趋势（睡眠、静息心率基线差值、HRV、血氧、训练负荷）
   - `get_workout_history`：融合杠迹力量训练与小米运动记录（自动按时间重叠合并，不双计）
   - `get_workout_detail`：单次训练完整动作、每组重量/次数/RPE/容量 + 同期心率与睡眠上下文
   - `get_exercise_heart_rate`：**训练动作/每组心率匹配与休息 60 秒后心率回落分析**
   - `get_training_trends`：多周训练容量、特定动作（如卧推）最大重量与估算 1RM 趋势 + 睡眠/RHR 关联
   - `search_workouts`：按动作名或训练标题检索历史记录
   - `get_sync_status`：查看小米健康与杠迹数据的同步状态、日期覆盖与完整度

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
5. 在手机端 **Better Mi Fitness Sync**（以及可选的 **杠迹** App）填入：
   - 站点 HTTPS 基地址（`https://<your-site>`）
   - Sites 网关令牌（`OAI-Sites-Authorization`）
   - 上传密钥（`Authorization`）
6. 点击「测试连接」并执行一次同步，随后即可在手机/网页 ChatGPT 中直接用中文提问（如：“查一下我 12 月 7 日的健康汇总和卧推心率”）。
