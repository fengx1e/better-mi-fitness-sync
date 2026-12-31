# <img src="branding/app-icon.svg" alt="" width="40" height="40" align="absmiddle" /> Better Mi Fitness Sync → 个人运动健康数据中心 (CN Accuracy + ChatGPT Sites Hub)

> Forked from [ilyasaftr/better-mi-fitness-sync](https://github.com/ilyasaftr/better-mi-fitness-sync) · MIT License

集 **中国区小米运动健康精准同步（Health Connect）**、**本地 SQLite 健康与训练数据主库**、**「来硬的」力量训练×手表心率融合** 与 **私有 ChatGPT Sites MCP 插件（`site-plugin/`）** 于一体的个人运动健康数据中心。

### Android 2.5.0

- 在「我的 → 应用更新」或登录页底部检查正式版。第一次从旧版升级，请先下载下方 APK 覆盖安装，保留原有数据。详见[应用内更新与发布校验](docs/android-updates.md)。
- 概览支持查看历史日期。近 7 日均值和趋势截至所选日期，缺少睡眠或静息心率基线时不计算恢复分。心率区间按采样点统计，图表保留缺测时段。
- 训练详情优先显示小米运动明细。全程图包含休息，动作图标出真实组完成时间。在同一手机的「来硬的」0.6.6 里打开「我的 → 显示训练心率」即可按训练读取。
- 如需离线导入，在「同步 → 训练与备份 → 导入与站点」选择「导入『来硬的』备份」。本地导入不需要站点凭据。

### v2.0.0 新增架构与核心能力

- **私有 ChatGPT Sites 插件（[site-plugin/README.md](site-plugin/README.md)）**：
  - 基于 ChatGPT Sites 原生 D1 SQLite（最高 10 GB）托管 **10 个全北京时间（`Asia/Shanghai`, UTC+8）MCP 工具**，彻底摆脱 ChatGPT Health 的 `UTC-8` 切日与凌晨 04:00 睡眠截断；
  - 采用与 **「来硬的」** 一致的私有 Sites 双层鉴权（`OAI-Sites-Authorization` 网关令牌 + `/manage/sync` 生成的 SHA-256 `Authorization` 上传密钥）；
  - 原生兼容 `PUT /hub/v1/health`（小米健康 gzip 增量合并上传）、`PUT /laiyingde/v1/backup`（「来硬的」 `v1/v2` 备份直传）与 `GET /hub/v1/health/export`（供健身软件回读清洗后心率/睡眠/步数）；
  - 同一手机上的「来硬的」可在「我的 → 显示训练心率」主动开启本机读取。总览展示训练全程，动作图标出每组完成时刻，缺失时段断线。详见[本机直连与站点协议](docs/laiyingde-integration-spec.md)。
  - 自动按时间轴融合「来硬的」力量训练与小米手表心率。训练记录包含单组完成时间、对应时段有实测心率时，可分析单组峰值和休息 60 秒后的心率回落（`get_exercise_heart_rate`）。
- **Android 端重构与防掉登录修复**：
  - 移植上游 PR #69 核心保活修复：收到小米旋转后的新 `passToken` 立刻在 `NonCancellable` 中原子落盘，并修复 `DiagnosticInspector` 并发多次刷新问题；
  - 新增本地 SQLite 主库（`mi_health_hub.db`）与「ChatGPT Sites 私有健康中枢」配置页（Android Keystore AES-256-GCM 加密存储双凭证、测试连接、每次小米同步后自动上传、导出融合 JSON）。

---

## 下载安装 / Download

[![Download Android APK](https://img.shields.io/github/v/release/fengx1e/better-mi-fitness-sync?label=Download%20APK&logo=android&color=3DDC84)](https://github.com/fengx1e/better-mi-fitness-sync/releases/latest/download/BetterMiFitnessSync.apk)
[![All releases](https://img.shields.io/github/v/release/fengx1e/better-mi-fitness-sync?label=All%20releases&logo=github)](https://github.com/fengx1e/better-mi-fitness-sync/releases/latest)

| 版本 | 下载链接 | 包名 | 说明 |
|---|---|---|---|
| **Android 正式版（推荐长期使用）** | [BetterMiFitnessSync.apk](https://github.com/fengx1e/better-mi-fitness-sync/releases/latest/download/BetterMiFitnessSync.apk) | `com.bettermifitness.sync` | 与原版同包名同签名，可直接覆盖升级，保留现有小米登录态与后台同步设置 |
| **Android 调试版（按需本地构建）** | 本地运行 `./gradlew :androidApp:assembleDebug` | `com.bettermifitness.sync.debug` | 与正式版并行安装，默认开启只读 Dry Run 模式，便于离线抓包与排查 |

> 如需向系统健康库写入数据，手机需要安装或内置 [Health Connect](https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata)。本机训练心率读取、离线导入和检查更新均不需要 Health Connect。使用系统同步时，请进入应用补全 Health Connect **读取权限**并执行一次手动同步（默认同步最近 7 天，自动清理原版遗留的旧小时步数与重叠睡眠记录）。详细迁移步骤见 [docs/MIGRATION_GUIDE.md](docs/MIGRATION_GUIDE.md)。

---

## 本 Fork 核心修复（均经真机 ADB 实测验证）

基于国内版小米运动健康 + 小米 Watch S4 + Android 17（Health Connect）真机实测与原始云端数据对照，确认并修复了以下底层问题（完整实验证据与前后对照表见 [docs/STEP_ANOMALY_DIAGNOSIS_REPORT.md](docs/STEP_ANOMALY_DIAGNOSIS_REPORT.md)）：

1. **多设备来源（`sid`）30 分钟窗口融合去重（解决步数/距离/活动热量约 2 倍虚高）**
   - 小米云端同时返回手表源（如 `sid=886438714`）与手机源（`sid=hlth.gen_*`）的分钟级增量，原版丢弃 `sid` 并盲目求和导致数据翻倍。
   - 修复后按与小米运动健康 App 一致的 **30 分钟窗口（1800s）** 融合多 `sid`，在真机连续 3 个完整日期（`10,670` / `3,718` / `3,056` 步）上与小米运动健康官方显示步数达成 **0 步误差（0.00%）**；距离与活动热量同步完成多 `sid` 去重。
2. **分钟级细粒度步数写入（解决 Health Connect 多源聚合额外放大 +25%~30%）**
   - 将原版 1 小时整点粗块（`mifit-steps-<hour>`）改为实际活跃分钟区间 `[t, t+60s)`（`mifit-steps-min-<ts>`，`Device.TYPE_WATCH`），消除与 Android 系统内置手机计步源的重叠放大（如单日 HC 官方聚合由 `25,027` 降至 `10,899`）。
   - 写入分钟记录前自动清理本应用自身遗留的旧小时桶记录，确保平滑覆盖升级且连续重复同步严格幂等。
3. **单日/范围查询前扩 24 小时（解决 UTC+8 凌晨 `00:00~07:59` 步数截断）**
   - 对 `get_fitness_data_by_time` 的 `start_time` 统一前扩 24 小时并本地按精确日期边界过滤，补齐跨 UTC 零点丢失的凌晨步数。
4. **双 `sid` 睡眠会话重叠去重**
   - 同夜手表分期睡眠与手机单段 `UNKNOWN` 估算睡眠自动按「有效分期数 → 可穿戴源优先」去重，并清理本应用旧重复睡眠记录，消除双会话叠加导致的时长拉长。
5. **静息心率 & 心率单调版本号修复**
   - 修复原版随机 FNV-1a 哈希版本号有 ~50% 概率导致静息心率新值（如 `71 → 68 bpm`）被 Health Connect 忽略的问题，改为单调递增版本号并保持值未变时幂等跳过。

---

## 新增可视化与诊断功能

- **健康数据查看页面（Health Data Viewer）**：按日期查看步数、睡眠分期、心率、静息心率、血氧、活动热量、基础代谢（只读回读）、距离与运动记录，同屏对照「小米云端原始值 → 应用转换结果 → Health Connect 回读与官方聚合」。
- **Debug 链路诊断页面（Pipeline Inspector）**：分阶段查看小米云端原始脱敏 JSON、外层 `sid` / `zone_offset`、去重前后明细、待写入 HC 计划记录、分来源（`dataOrigin`）回读统计、最近同步耗时与错误记录，并内置同日连续 2 次同步幂等性自检与调试包测试数据安全清理（严格校验包名，绝不删除其他应用数据）。
- **高级同步控制（Sync Controls）**：保留原有定时后台同步，新增手动指定单日 / 日期范围 / 最近 N 天同步、按数据类型勾选同步、全局 **Dry Run 模式**（仅拉取/解析/回读不写入）、同步历史记录与失败重试。
- **结构化 ADB 日志与本地脱敏 JSON 导出**：所有关键处理阶段输出至 `BMFS_DIAG` Logcat 标签，支持一键导出当日完整链路 JSON 至本地（自动剥离 Token、Cookie、密码等敏感凭证）。

---

## 文档索引 / Documentation

- [步数统计异常诊断报告与修复前后对照验证](docs/STEP_ANOMALY_DIAGNOSIS_REPORT.md)
- [数据链路分析、编译与 ADB 真机调试指南](docs/DATA_PIPELINE_AND_DEBUG_GUIDE.md)
- [从原版 Better Mi Fitness Sync 迁移至改造版操作说明](docs/MIGRATION_GUIDE.md)

---

## 隐私与安全 / Privacy

- 小米账号登录态与健康数据仅保存在手机本地，不经过任何第三方服务器。
- 不修改小米运动健康 App，不影响小米手表原有绑定关系，无需 Root 手机。
- Logcat 诊断日志与本地导出的 JSON 均不包含账号密码、Token、Cookie 等敏感信息。

---

## English Summary

This fork of [Better Mi Fitness Sync](https://github.com/ilyasaftr/better-mi-fitness-sync) focuses on data accuracy for China-region Mi Fitness (`hlth.io.mi.com`) + Xiaomi wearables (tested on Xiaomi Watch S4 + Android 17 Health Connect), while adding built-in data inspection and sync diagnostics:

- **Fixed ~2x step / distance / active-calorie inflation** caused by summing overlapping multi-`sid` (watch + phone) minute streams, using 30-minute window multi-`sid` fusion (0-step delta vs. official Mi Fitness totals across 3 verified full days).
- **Fixed Health Connect multi-origin step over-aggregation** by switching from 1-hour buckets to minute-level `StepsRecord` intervals (`mifit-steps-min-*`) with automatic cleanup of self-owned legacy hourly records.
- **Fixed UTC+8 midnight truncation (`00:00–07:59`)** by padding `start_time` backward 24h and filtering locally.
- **Fixed overlapping dual-`sid` sleep sessions** and **stale Resting HR / HR updates** caused by non-monotonic FNV-1a record versions.
- **Added** Health Data Viewer, Debug Pipeline Inspector, Dry Run / date-range / per-metric sync controls, `BMFS_DIAG` logcat diagnostics, and sanitized local JSON export.
