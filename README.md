# <img src="branding/app-icon.svg" alt="" width="40" height="40" align="absmiddle" /> Better Mi Fitness Sync (CN Accuracy & Diagnostics Fork)

> Forked from [ilyasaftr/better-mi-fitness-sync](https://github.com/ilyasaftr/better-mi-fitness-sync) · MIT License

将 **小米运动健康（Mi Fitness，支持中国区 `hlth.io.mi.com`）** 的云端健康数据精准同步至 Android **Health Connect**（及 iOS Apple Health）。

本 Fork 针对中国区小米运动健康 + 小米穿戴设备（如 **Xiaomi Watch S4**）在 Health Connect 中出现的**步数翻倍虚高、双设备重复睡眠、静息心率更新滞后**等问题进行了真机抓包定位与针对性修复，并新增了**健康数据多阶段对照查看、Debug 链路诊断、Dry Run / 指定日期范围同步与脱敏 JSON 导出**能力。

---

## 下载安装 / Download

[![Download Android APK](https://img.shields.io/github/v/release/fengx1e/better-mi-fitness-sync?label=Download%20APK&logo=android&color=3DDC84)](https://github.com/fengx1e/better-mi-fitness-sync/releases/latest/download/BetterMiFitnessSync.apk)
[![All releases](https://img.shields.io/github/v/release/fengx1e/better-mi-fitness-sync?label=All%20releases&logo=github)](https://github.com/fengx1e/better-mi-fitness-sync/releases/latest)

| 版本 | 下载链接 | 包名 | 说明 |
|---|---|---|---|
| **Android 正式版（推荐长期使用）** | [BetterMiFitnessSync.apk](https://github.com/fengx1e/better-mi-fitness-sync/releases/latest/download/BetterMiFitnessSync.apk) | `com.bettermifitness.sync` | 与原版同包名同签名，可直接覆盖升级，保留现有小米登录态与后台同步设置 |
| **Android 调试版（可选，隔离测试用）** | [BetterMiFitnessSync-debug.apk](https://github.com/fengx1e/better-mi-fitness-sync/releases/latest/download/BetterMiFitnessSync-debug.apk) | `com.bettermifitness.sync.debug` | 与正式版并行安装，默认开启只读 Dry Run 模式，便于离线抓包与排查 |

> 需要手机已安装或系统内置 [Health Connect](https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata)。首次安装覆盖升级后，请进入应用补全 Health Connect **读取权限**并执行一次手动同步（默认同步最近 7 天，自动清理原版遗留的旧小时步数与重叠睡眠记录）。详细迁移步骤见 [docs/MIGRATION_GUIDE.md](docs/MIGRATION_GUIDE.md)。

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
