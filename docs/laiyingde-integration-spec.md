# 「来硬的」与个人运动健康中枢双向对接设计规范（v1）

本文档面向「来硬的」（`laiyingde`，`origin/main`）与个人运动健康数据中枢（`better-mi-fitness-sync` + `site-plugin` 超级二合一私有 ChatGPT Site）两端的协作开发。

目标：**不破坏「来硬的」现有 `gangji-backup` v2 协议与 44 个 MCP 工具**，通过极小增量改动，实现：
1. 「来硬的」训练、体成分、计划与排程全量汇入健康中枢；
2. 升级为**单组级心率融合**（每组峰值心率 + 休息 60 秒后心率回落）；
3. 「来硬的」免 Health Connect 反向读取小米手表连续心率、睡眠与晨起静息心率。

---

## v1 实施说明

下文保留初始协议说明。当前版本同时支持 `laiyingde-backup` 和 `gangji-backup`，两种同步路径共用一份数据。构建和联调见 [二合一站点说明](../site-plugin/README.md)。在 `site-plugin` 执行 `node scripts/test-integrated.mjs --native --gangji <来硬的整合工作树>` 即可用指定工作树同时构建并验证两端应用逻辑和 Site。

- 中枢在本地保留计划动作、周期和排程。训练详情与 MCP 以组完成时刻为基准，只计入执行窗口中的采样。计时组采用记录时长，其余组默认 45 秒。完成后第 45 至 90 秒内取最低心率，峰值减去该值即回落值。缺少采样时对应指标留空。
- 「来硬的 → 我的 → 显示训练心率」默认关闭。开启后优先使用同一部手机的中枢。没有兼容的本机中枢时可选已配置的二合一站点。无匹配时，训练详情保持原布局。旧站点 404 不影响原有同步。
- 首页睡眠与静息心率仍使用已连接的私有站点。按北京时间最近 7 个自然日中有数据的日期计算静息心率均值。仅在手动确认后写入当天缺失的体重。
- 训练总览只绘制实际起止范围内的样本，包含暂停与组间休息。每 30 bpm 一条参考虚线。每个动作独立切片，交替动作分段显示，最后一组之后最多显示 90 秒并避开下个动作的执行窗口。标记显示完成秒的实测值，缺失时保留完成时间和空心点。旧训练不按组数推算时间。
- 确认可解读的室内运动记录按原始秒序列读取。中枢独立保存运动明细和全天心率。仅合并有正时长交集的记录，裁剪到实际训练时段，同一秒去重。秒级记录有缺失就断线，缺口不使用全天测量、运动摘要或相邻读数补齐。旧版只有全天心率的快照沿用中位间隔的 1.5 倍作为断线阈值，最少 5 秒、最多 90 秒。
- `get_exercise_heart_rate` 保留 `sessionTimeline` 和 `sessionCoverage`，返回 `heartRateSource`、`matchedMiWorkoutIds`、单组 `completedAtMs` 和 `completionHr`。组完成时、执行时段和休息时段分别判断有无样本。指定日期优先返回有动作的训练，仍可用 `workout_id` 选择具体记录。
- 新版手机的本地备份包含排程。旧文件中没有排程或时间戳时不会补造数据。云端排程仍需开启「同步训练设置」。

### 本机反向读取

健康中枢 2.4.2-rc4 和「来硬的」0.6.6-rc2 起，Android 可在不连接云端的情况下按需读取运动心率。开启开关后双方核对签名和包名，授权范围仅限 `content://com.bettermifitness.sync.workout/v1/heart-rate` 的只读访问。请求参数为训练起止 Unix 秒，最长 24 小时。中枢同时检索前一天开始的跨午夜运动，返回裁剪后的连续秒段，每段含开始秒和每秒心率字节。关闭开关后释放授权并清除手机私有缓存。此通道不传递小米账号、睡眠、体成分、训练内容或凭据。

### 可选站点扩展

中枢上传的 `days[].sportHeartRateChecked` 表示已检查运动明细。`days[].miWorkouts[].heartRateRuns` 是若干个 `{startEpochSec, bpm: [整数,…]}` 连续秒段。零值和无效读数形成断档。增量上传时，同一运动的摘要未变化且新版明细暂缺，可保留已有明细。全天数据仍用于每日分析。

启用运动明细的站点在 `include_hr=true` 时额外返回顶层字段。示例使用合成数据。

```json
{
  "workoutHeartRate": [
    {"startEpochSec":1765035600,"endEpochSec":1765038600,"samples":[[1765036199,153],[1765036200,141],[1765036260,97]]}
  ]
}
```

站点只返回指定北京时间日期中的样本。列表为空时没有可匹配的运动心率。旧版站点缺少该字段时，客户端使用原来的全天心率路径。仅旧版路径使用前 60 秒和后 120 秒的缓冲。轻量查询 `include_hr=false` 不返回运动明细、连续秒段或全天心率数组。

## 0. 零改动基线（当前已就绪）

「来硬的」在 **我的 → 同步到 ChatGPT** 中填入超级二合一私有 Site 地址、Sites 网关令牌与上传密钥（并开启「同步训练设置」），**无需修改任何代码**即可自动跑通：

- 「来硬的」按现有协议调用 `GET /gangji/v1/status`、`PUT /gangji/v1/backup`、`GET/POST /gangji/v1/changes`；
- 二合一 Site 保留「来硬的」全部 44 个读写/分析 MCP 工具，并新增 9 个小米健康与跨源融合 MCP 工具（共 53 个工具，共用同一把上传密钥）；
- 健康中枢 App 调用 `GET /hub/v1/gangji/export` 自动拉取最新 `gangji-backup` v2 快照，并在无网场景支持通过系统文件选择器直接导入「来硬的」导出的 `.json` 本地备份。

---

## 1. 升级项 A：记录单组完成时间戳 `marks[setId].at`（强烈推荐，约 15 行代码）

### 1.1 现状与价值
- 现状：`Workout.java` 在勾选 `done = 1` 时已计算出毫秒时间戳 `long completed = Math.min(now, Math.max(startedAt, op.optLong("at", now)))`，但仅用于计算组间休息倒计时，未持久化保存。
- 收益：一旦持久化 `marks[setId].at`，健康中枢（`HubAggregator.kt`）与二合一 Site（`fusion.js` 的 `get_exercise_heart_rate`）**已内置解析逻辑**，可立即为每一组输出：
  - 该组执行窗口（`[at - 45s, at]` 或 `[at - durationSec, at]`）的**峰值心率 / 平均心率**；
  - 组间休息 60 秒窗口（`[at + 45s, at + 90s]`）的**心率回落值（bpm）**。

### 1.2 数据格式（兼容 `gangji-backup` v2，不升主版本号）

在 `history[].marks[String.valueOf(setId)]` 对象中增加一个可选字段：

```json
"marks": {
  "1": { "t": "warmup", "at": 1765107120000 },
  "2": { "rpe": 8.5, "at": 1765107305000 }
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `at` | `long`（正整数，毫秒 Unix 时间戳） | 该组勾选完成时的真实时间戳；未完成或手动取消勾选时必须移除 |

> 兼容约定：不修改 4 整数行结构 `[id, weight, reps, done]`，不发送给手表 `wire()` 帧；旧记录不含 `at` 时自动降级为整次训练窗口心率对齐。

### 1.3 「来硬的」端改动点清单

1. **`Workout.java` — `apply()`（勾选/取消完成）**：
   - 当 `field == 3 && value == 1` 时，在计算出 `completed` 后写入 `setMarkField(id, "at", completed)`；
   - 当 `field == 3 && value == 0` 时，从 `marks[String.valueOf(id)]` 中移除 `"at"`（若对象变空则移除该 key）。
2. **`Workout.java` — `mark()` & `editFinished()`**：
   - 保留已有 `marks[id].at`（与保留 `lb`、`target`、`rest` 相同，避免用户修改 RPE/组类型或编辑历史训练时把 `at` 冲掉）。
   - `editFinished()` 校验 `at` 为正整数且合理范围（如 `at >= startedAt && at <= endedAt + 86_400_000L` 或 `> 0 && <= 8.64e15`）。
3. **`Backup.java` — `validMarks()`**：
   - 若 `entry.has("at")`，校验 `long at = entry.optLong("at", -1)` 满足 `at > 0 && at <= 8_640_000_000_000_000L`。
4. **`plugins/gangji-training/server/format.cjs` — `validMove()` / `marks` 校验**：
   - 若插件对 `marks` 键名做白名单检查，放行可选字段 `at`（正安全整数）。
5. **模板与分享**：
   - `Workout.template()` 导出计划模板时**不要**复制 `at`（仅属于单次历史训练）。

---

## 2. 升级项 B：「来硬的」反向拉取小米生理数据（免 Health Connect）

### 2.1 接口定义：`GET /hub/v1/health/export`

复用 `CloudSync.java` 已保存的私有 Site 基地址与双层鉴权请求头（无需用户二次填写配置）：

**请求头**

| Header | 值 |
| --- | --- |
| `OAI-Sites-Authorization` | `Bearer <Sites bypass token>` |
| `Authorization` | `Bearer <上传密钥>` |
| `Accept` | `application/json` |

**查询参数（全部可选）**

| 参数 | 格式 | 说明 |
| --- | --- | --- |
| `from` | `YYYY-MM-DD` | 起始日期（北京时间，含当天） |
| `to` | `YYYY-MM-DD` | 结束日期（北京时间，含当天） |
| `include_hr` | `true` / `false`（默认 `true`） | 传 `false` 时省略心率采样大数组 `heartRate.samples`，适合开练前轻量拉取睡眠/静息心率/体重 |

**响应示例（HTTP 200）**

```json
{
  "ok": true,
  "timeZone": "Asia/Shanghai",
  "exportedAt": 1765112000000,
  "receivedAt": 1765112005123,
  "days": [
    {
      "date": "2025-12-07",
      "steps": 10670,
      "distanceMeters": 7420.0,
      "activeCaloriesKcal": 486.0,
      "restingHeartRateBpm": 54,
      "spo2Avg": 98.2,
      "spo2Min": 96,
      "weightKg": 74.4,
      "hrvAvgMs": 62.5,
      "sleep": {
        "startEpochSec": 1765035000,
        "endEpochSec": 1765063800,
        "totalMinutes": 480,
        "deepMinutes": 112,
        "lightMinutes": 256,
        "remMinutes": 98,
        "awakeMinutes": 14
      },
      "heartRate": {
        "avg": 78,
        "min": 52,
        "max": 165,
        "count": 1384,
        "samples": [
          [1765107120, 134],
          [1765107600, 152]
        ]
      }
    }
  ]
}
```

> 当站点仅部署了原版「来硬的」Site 而未部署二合一版本时，该路径返回 `404`；「来硬的」端应静默忽略 404，不弹出错误提示。

### 2.2 推荐在「来硬的」中的 3 个落地场景

1. **训练历史复盘页叠加心率曲线**：
   - 打开某次训练详情时，按该训练所在日期（跨午夜则取 `date` 与次日）请求 `?from=DATE&to=DATE&include_hr=true`，过滤 `[startedAt/1000 - 60, endedAt/1000 + 120]` 区间的 `heartRate.samples`，绘制整次训练心率曲线并标出平均/峰值心率；若存在 `marks[id].at`，在曲线上打点标注每组完成位置。
2. **开练前恢复参考条**：
   - 首页拉取最近 7 天 `?from=D-6&to=TODAY&include_hr=false`，在开始训练按钮上方展示一句轻量状态提示，例如：`昨晚睡眠 7.8h · 晨起静息心率 54 bpm（-1 vs 7日均值）`。
3. **自动补充体重**：
   - 若当天 `PersonalData` 尚未记录体重且返回数据中有 `weightKg > 0`，提示或一键调用现有 `PersonalData.importWeight(day, kg)` 写入（不覆盖手动记录）。

---

## 3. 离线兜底：本地备份导入

当用户未部署私有 Site 或处于离线状态时：
- 在「来硬的」中执行「导出备份」，生成标准 `gangji-backup` v2 `.json` 文件；
- 在健康中枢 App 的 **同步 → 私有 ChatGPT Sites 中枢** 页面点击 **「从本地导入来硬的备份」**，通过系统文件选择器选中该 `.json` 文件，即可离线将全部力量训练、9 项体成分围度、周期计划与排程导入本地 SQLite 主库并在「概览」页展示。

---

## 4. 验收测试矩阵

| 用例 | 预期结果 |
| --- | --- |
| 在「来硬的」完成 3 组卧推，第 2 组取消勾选再重新勾选 | `marks["1"].at < marks["2"].at`（第 2 组为最新时间），`marks["3"].at` 存在 |
| 取消勾选第 3 组后导出备份 | `marks["3"]` 中无 `at` 字段 |
| 修改第 2 组 RPE 为 8.5 | `marks["2"].at` 保持不变不被清除 |
| 上传含 `at` 的快照至二合一 Site，调用 MCP `get_exercise_heart_rate` | 返回 `matchMode: "exact_set_timestamps"`、每组 `peakHr` 与 `postRest60sHr` |
| 「来硬的」请求 `GET /hub/v1/health/export?from=2025-12-07&to=2025-12-07&include_hr=false` | 返回 HTTP 200，仅包含当日记录且不含 `heartRate.samples` |
| 对未部署二合一的旧 Site 请求 `/hub/v1/health/export` | 返回 404，「来硬的」静默降级不影响正常同步 |
