# 步数统计异常诊断报告与修复前后对照验证

- **测试设备**：小米手机 `25019PNF3C`（Android 17，ADB 序列号 `ca33d023`）+ 小米 Watch S4
- **小米健康云端区域**：中国区 `hlth.io.mi.com`（时区 `Asia/Shanghai`, `UTC+8`）
- **测试调试包名**：`com.bettermifitness.sync.debug`（与原正式版 `com.bettermifitness.sync` 隔离并行）
- **对照基准**：小米运动健康 App 官方显示的已完成日期总步数（`2026-12-07`、`2026-12-06`、`2026-12-05`）

---

## 1. 根因定位结论（100% 真机原始数据实证）

通过真机采集 3 个完整历史日期的小米云端原始 `data_list` JSON、应用转换中间态及 Health Connect 回读与官方聚合结果，确认步数明显偏高由 **3 个叠加的底层根因** 共同导致：

### 根因 1（主因，造成约 2 倍虚高）：小米云端双设备源（`sid`）重叠分钟记录被盲目累加
- 小米云端 `get_fitness_data_by_time(key="steps")` 返回的是**分钟级增量值**，且同一活跃分钟内同时返回两个设备来源（`sid`）：
  - `sid = 886438714`：**小米 Watch S4**（与运动记录、活力值 `sid` 一致）
  - `sid = hlth.gen_119629705904393`：**手机计步来源**
  - 实例（`2026-12-07 21:35:00`）：
    - Watch S4：`{"time":1796650500,"steps":44,"distance":28,"calories":0}`
    - 手机源：`{"time":1796650500,"steps":42,"distance":25,"calories":1.68}`
- 原版 `MiDirectApi.parseDataListResponse()` 丢弃了外层 `sid`，`MiFitnessParsers.parseHourlySteps()` 未做任何跨源去重直接全部相加，导致 3 天步数全部翻倍（如 12-07：`10,139 + 10,123 = 20,262` 步）。
- **同类波及**：
  - `distance`（同源 `steps` 流中携带）：12-07 `5,939m + 5,891m = 11,830m`（约 2 倍）；
  - `active_calories`（`calories` 流）：同样存在 `886438714` 与 `hlth.gen_*` 在同一分钟重叠（如 `21:33:00` 同时返回 `2.0` 与 `2.84 kcal`）。

### 根因 2（次因，在 2 倍基础上再放大 +25%~30%）：1 小时粗粒度写入破坏 Health Connect 多源去重
- Android 17 系统内置手机计步来源（`com.android.healthconnect.phone.*`）按 **10~90 秒细粒度活跃区间**写入 Health Connect（12-07 共 155 条、官方聚合 `10,289` 步）。
- 原版应用将分钟步数压缩为 **1 小时整点粗块**（`[H:00:00, H:59:59]`）。
- Health Connect 的 `aggregate(StepsRecord.COUNT_TOTAL)` 按区间时长均匀分布假设进行重叠扣减：若某小时内仅步行 10 分钟，系统手机计步仅覆盖该小时块的约 16.7%，Health Connect 会把剩余 83.3% 的小时块步数叠加到手机计步之上，导致 12-07 从原版写入的 `20,262` 被进一步放大为 **`25,027`**（12-06 由 `7,123` 放大至 `9,440`）。

### 根因 3（跨日凌晨缺漏）：小米云端单日查询受 UTC 零点截断
- 查询本地完整一日 `[00:00:00+08, 24:00:00+08)`（即 `prevDay 16:00:00Z .. day 16:00:00Z`）时，小米云端 `get_fitness_data_by_time` 截断丢失了 `00:00~07:59+08`（UTC 00:00 之前）的全部记录：
  - 12-07 丢失 `178` 步（`00:00` 160 步 + `01:00` 18 步）；
  - 12-06 丢失 `87` 步；
  - 12-05 丢失 `56` 步。

### 根因 4（历史修正覆盖障碍）：单调递增版本号阻止修正后的更低值覆盖旧值
- 原版 `clientRecordVersion = counterVersion(steps, ts)` 随步数单调递增，修复后步数从虚高的 `2,461` 降至 `1,284` 时，若无版本跃迁或清理旧小时记录，Health Connect upsert 会忽略低版本更新。

---

## 2. 针对性修复方案

1. **30 分钟窗口多设备（`sid`）融合去重**（`MiFitnessParsers.kt`）：
   - 先对相同 `(sid, minuteStart)` 去重；
   - 按与小米运动健康 App 一致的 **30 分钟窗口（1800s）** 分组，在多 `sid` 同时出现的窗口内选取步数更高的主来源（平局优先非 `hlth.gen_*` 手表源），并保留该主来源的**原始分钟级记录**；
   - 对 `distance` 与 `active_calories` 同步应用 30 分钟窗口多 `sid` 去重（热量优先可穿戴源），并增加 `DEDUP_V2_VERSION_BUMP`（`1e13`）确保覆盖旧虚高记录。
2. **分钟级细粒度 Health Connect 写入与旧小时桶自动清理**（`HealthWriter.android.kt`、`HealthRecordIds.kt`）：
   - 步数改为按实际活跃分钟区间 `[minuteStart, minuteStart + 60s)` 写入，使用稳定 ID `mifit-steps-min-<minuteStartSec>`、`Metadata.autoRecorded(Device.TYPE_WATCH)`；
   - 写入分钟记录前，自动清理**本应用自身包名**在同小时内的旧粗粒度 `mifit-steps-<hourStartSec>` 记录，确保从原版升级后不出现新旧记录双计。
3. **单日/范围查询前扩 24 小时防 UTC 截断**（`HealthRepository.kt`、`DiagnosticInspector.kt`）：
   - 调用 `get_fitness_data_by_time` 时 `start_time` 统一前扩 24 小时，返回后按精确 `[fromSec, toSec]` 本地过滤。

---

## 3. 修复前后真机对照测试结果

### 3.1 步数与小米运动健康 App 官方数据逐日对齐（完整 24 小时）

| 日期 | 小米云端原始总和（双 sid） | 小米运动健康 App 官方融合步数 | 修复前原版写入 HC | 修复后本应用计算/写入 | **与小米官方误差** |
|---|---:|---:|---:|---:|---:|
| **2026-12-07** | 20,262（手表 10,139 + 手机 10,123） | **10,670** | 20,262（+9,592） | **10,670**（166 条分钟记录） | **0 步（0.00%）** |
| **2026-12-06** | 7,123（手机 3,628 + 手表 3,495） | **3,718** | 7,123（+3,405） | **3,718**（62 条分钟记录） | **0 步（0.00%）** |
| **2026-12-05** | 5,803（手机 2,954 + 手表 2,849） | **3,056** | 5,803（+2,747） | **3,056**（60 条分钟记录） | **0 步（0.00%）** |

### 3.2 其他健康指标全量排查与补充修复

对真机 3 天原始数据逐项排查后，除步数外还发现了 **3 个非步数指标的潜在精度问题并已同步修复**：

1. **睡眠（`sleep`）双 `sid` 重复会话**：小米云端每晚同时返回手表完整分期睡眠（`sid=886438714`，23~27 个深/浅/REM 分期）与手机估算睡眠（`sid=hlth.gen_*`，仅 1 个 `UNKNOWN` 分期且入睡/醒来时间偏移几分钟）。原版 `normalizeSleep` 仅按完全相同 `startTime` 合并，导致每晚向 Health Connect 写入 **2 条重叠睡眠**（12-05 聚合时长由 `444m` 被拉长至 `463m`）。**已修复**：在 `HealthDataNormalizer.normalizeSleep()` 中对重叠睡眠段按「有效分期数 → 可穿戴 `sid` 优先」去重，保留无重叠午睡与纯手机监测夜，并在 `HealthWriter.writeSleep()` 中自动清理本应用旧重复睡眠段。
2. **静息心率（`resting_heart_rate`）哈希版本号导致更新失效**：12-07 小米云端已更新为 `68 bpm`，但 Health Connect 仍停留在旧值 `71 bpm`——原因是原版使用随机 64 位 FNV-1a 哈希作为 `clientRecordVersion`，约 50% 概率新值哈希小于旧值哈希而被 Health Connect upsert 忽略。**已修复**：在 `writeRestingHeartRate()` 中读取本应用已有记录，值未变时跳过（幂等），值变化时取 `max(existingVersion + 1, baseVer)` 保证必更新。
3. **心率（`heart_rate`）5 分钟窗口单调版本**：`writeHeartRate()` 改为 `counterVersion(ordered.size, ...)`，确保同一 5 分钟窗口补齐更多心率采样点时版本号单调递增、避免随机哈希退化。

| 日期 | 距离（修复前 HC → 修复后） | 活动热量（修复前 HC → 修复后） | 睡眠（修复前 → 修复后） | 心率（样本数 / 均值） | 静息心率（修复前 HC → 云端最新） | 血氧（样本数 / 均值） |
|---|---|---|---|---|---|---|
| **2026-12-07** | 11,936 m → **6,008 m** | 1,082.6 → **721.3 kcal**（含力量训练 317 kcal） | 2 条重叠(844m) → **1 条完整(428m)** | 156 条 / 81 bpm | 71 bpm → **68 bpm** | 78 条 / 95.6% |
| **2026-12-06** | 4,410 m → **2,368 m** | 346.1 → **201.0 kcal** | 2 条重叠(985m) → **1 条完整(496m)** | 139 条 / 77 bpm | 65 bpm → **65 bpm** | 100 条 / 95.5% |
| **2026-12-05** | 3,587 m → **1,810 m** | 375.2 → **257.0 kcal** | 2 条重叠(聚合 463m) → **1 条完整(444m)** | 144 条 / 77 bpm | 67 bpm → **67 bpm** | 81 条 / 95.5% |

### 3.3 连续 2 次真实写入同步幂等性验证（2026-12-07，`com.bettermifitness.sync.debug`）

日志摘录（`BMFS_DIAG`）：
```text
[HC_READBACK]   before: com.bettermifitness.sync=20262(n=15), phone=10289(n=155), debug=0(n=0) | HC_AGG=25027
[SYNC_END]      IDEMPOTENCY_RUN_1: status=success durationMs=321 plannedHcRecords=166
[HC_READBACK]   run1:   com.bettermifitness.sync.debug=10670/agg=10670(n=166) | HC_AGG=25027
[SYNC_END]      IDEMPOTENCY_RUN_2: status=success durationMs=283 plannedHcRecords=166
[HC_READBACK]   run2:   com.bettermifitness.sync.debug=10670/agg=10670(n=166) | HC_AGG=25027
[IDEMPOTENCY_TEST] date=2026-12-07 passed=true before=170/30552/25027 run1=336/41222/25027 run2=336/41222/25027
```

结论：
- 连续同步 2 次后，`com.bettermifitness.sync.debug` 在 Health Connect 中的记录数恒为 **166 条**、原始求和与单来源官方聚合均恒为 **10,670 步**，**无重复记录、无步数累加、严格幂等**；
- 由于采用分钟级区间写入，即使在已有其他来源的情况下，Health Connect 全局官方聚合也未因本次写入产生额外虚高增量。

### 3.4 迁移至正式版包名（`com.bettermifitness.sync`）后的最终真机回读验证

清理并卸载调试包（`com.bettermifitness.sync.debug`）、覆盖安装正式版 APK（`androidApp-release.apk`）、补齐全部 10 项 Health Connect 读取权限（`missingReadPermissions = 0`）并执行完整 7 天同步（`13/13 succeeded`）后，真机导出 JSON 实测回读如下：

| 日期 | 步数（本应用写入 / HC 官方聚合） | 距离（本应用写入） | 活动热量（本应用写入） | 睡眠（会话数 / 总时长） | 静息心率 | 心率（样本 / 均值） | 血氧（样本 / 均值） | 运动记录 |
|---|---|---|---|---|---|---|---|---|
| **2026-12-07** | **10,670**（166 条） / **10,899**（原 25,027） | **6,008 m**（原 11,936 m） | **721.3 kcal**（日常 404.3 + 运动 317.0） | **1 条 / 428 m**（原 2 条重叠 844 m） | **68 bpm**（已从旧值 71 更新） | 156 条 / 81 bpm | 78 条 / 95.6% | 1 条（力量训练 72 m） |
| **2026-12-05** | **3,056**（60 条） / **3,233**（原 7,267） | **1,810 m**（原 3,587 m） | **257.0 kcal**（原 375.2 kcal） | **1 条 / 444 m**（聚合 443 m，原 463 m） | **67 bpm** | 144 条 / 77 bpm | 81 条 / 95.5% | 0 条 |

> 注：HC 官方聚合步数与小米融合步数之间剩余约 177~229 步微小差异，系 Android 17 系统内置手机计步源（`com.android.healthconnect.phone.*`）在零星未重叠秒区间补充的步数；在 Health Connect 数据源优先级中将 `Better Mi Fitness Sync` 置于首位或关闭系统手机计步写入后，即可与小米运动健康完全一致。

---

## 4. 已知问题与尚未验证项

1. **带计步的跑步/步行运动重叠场景**：本次真机测试的 3 天内仅包含 1 场无步数的力量训练（`strength_training`，`totalSteps=null`），尚未在真机实测“带 `totalSteps` 的户外跑/健走”当天的分钟级运动步数扣减效果（已由单元测试覆盖，后续有步行/跑步运动记录后可直接用 Debug 页复验）。
2. **基础代谢（BMR）写入**：当前小米云端账号体重记录中未包含 `basal_metabolism` 字段，上游 `HealthWriter` 也未写入 `BasalMetabolicRateRecord`，现阶段健康数据查看页已支持基础代谢与总热量的只读回读展示。
3. **Android 手机内置计步来源共存**：正式切换至改造版正式 APK 后，若手机 Health Connect 中同时开启了系统自带手机计步（`com.android.healthconnect.phone.*`）且其优先级或时间戳略有偏移，建议在 Health Connect 数据源优先级中将 `Better Mi Fitness Sync` 置于首位（详见迁移说明）。
4. **上游 HostTest 资源测试**：`:composeApp:testAndroidHostTest` 中 13 项依赖 `moko-resources` `R$string` 的上游测试在纯 JVM HostTest 下存在预存 `NoClassDefFoundError`，不影响 Android 运行及所有纯算法/解析/规范化/诊断单元测试。
5. **含运动日的活动热量 HC 官方聚合偏低观察（保持现状待后续优化）**：在有力量训练的 `2026-12-07`，本应用正确写入了日常小时热量 `404.3 kcal` + 运动热量 `317.0 kcal`（原始记录总和 `721.3 kcal`），但 Health Connect 官方聚合 `ACTIVE_CALORIES_TOTAL` 返回 `404.4 kcal`。原因为上游 `subtractWorkoutCalories()` 对与运动重叠的 `20:00..20:59` 小时桶设置了 `0.01 kcal` 下限，导致该整小时记录与 `20:02..21:15` 运动热量记录时间重叠，被 Health Connect 按同源优先级/重叠规则扣减。非运动日（如 `2026-12-05` `257.0 kcal`）完全一致；当前版本先保持该上游逻辑稳定，后续可按需优化。
