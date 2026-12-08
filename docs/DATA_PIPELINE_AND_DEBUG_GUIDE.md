# Better Mi Fitness Sync 数据链路分析与调试指南

## 1. 原项目完整数据链路梳理（Commit `45587fc`）

```
小米健康云端 (hlth.io.mi.com / <region>.hlth.io.mi.com)
  └─ POST /app/v1/data/get_fitness_data_by_time (key=steps, calories, heart_rate, spo2, ...)
  └─ POST /app/v1/data/get_latest_fitness_data  (key=sleep, watch_night_sleep, watch_daytime_sleep, resting_heart_rate, weight)
  └─ POST /app/v1/data/get_sport_records_by_time (运动会话)
        │
        ▼  [Stage 1: 原始数据获取] MiDataClient.kt + MiDirectApi.kt
        │  - 原始 data_list 条目包含 key / time / value 以及外层 sid / zone_offset / update_time
        │  - 原实现在 parseDataListResponse 中丢弃了外层 sid、zone_offset、update_time
        ▼  [Stage 2: 数据解析与小时分桶] MiFitnessParsers.kt
        │  - steps: parseHourlySteps() 遍历每条记录，按 (t / 3600) * 3600 归入 UTC 整点小时桶并直接累加 steps
        │  - distance: parseHourlyDistanceFromSteps() 复用 steps 原始流中的 distance 字段按小时累加
        │  - active_calories: parseHourlyActiveCalories() 按小时累加 calories 字段
        │  - sleep: parseSleepSessions() 展开 segment_details[] 并填补 >=60s 清醒间隙
        │  - workouts: parseWorkouts() 解析运动起止时间、steps/total_steps、distance、calories 等
        ▼  [Stage 3: 运动重叠扣减与规范化] HealthDataNormalizer.kt
        │  - subtractWorkoutSteps / Distance / Calories(): 按运动时长与小时桶重叠比例从小时桶扣减，并设置下限 MIN_ADJUSTED_STEPS=1 与 workoutAdjusted=true
        │  - normalizeSteps(): 过滤未来时间与非法值，按 hourStart 分组取 maxBy { it.steps }
        ▼  [Stage 4: Health Connect 写入] HealthWriter.android.kt + AndroidWorkoutRecordFactory.kt
        │  - 小时步数写入 StepsRecord:
        │      clientRecordId = "mifit-steps-<hourStartSec>"
        │      clientRecordVersion = counterVersion(steps, hourStartSec) + (if workoutAdjusted then 1e12 else 0)
        │      interval = [hourStart, min(hourStart+3599, now)], metadata = Metadata.manualEntry(...)
        │  - 运动步数写入 StepsRecord:
        │      clientRecordId = "mifit-workout-<workoutStartSec>:steps"
        │      interval = [workoutStart, workoutEnd], count = session.totalSteps
        ▼  [Stage 5: Health Connect 回读与聚合]
           - 原始记录回读 readRecords(StepsRecord::class) 与官方聚合 aggregate(StepsRecord.COUNT_TOTAL)
           - 按 dataOrigin.packageName 分来源统计
```

## 2. 改造后数据链路与已验证修复点

在保留原项目完整功能的基础上，本 Fork 通过真机抓包与 Health Connect 回读完成了全链路定位，并实施了以下针对性修复（详见 [STEP_ANOMALY_DIAGNOSIS_REPORT.md](./STEP_ANOMALY_DIAGNOSIS_REPORT.md)）：

1. **外层元数据保留**（`MiDirectApi.kt`、`Models.kt`）：解析 `data_list` 时完整保留 `sid`（设备来源）、`zone_offset`、`update_time` 及脱敏后的原始 JSON，为跨设备去重与链路诊断提供依据。
2. **30 分钟窗口多设备源（`sid`）融合去重**（`MiFitnessParsers.kt`）：
   - 先对同 `(sid, minuteStart)` 去重；
   - 按 30 分钟窗口（1800s）对手机（`hlth.gen_*`）与手表（如 Watch S4 `sid=886438714`）重叠记录融合，窗口内选步数更高的主来源（平局优先可穿戴源），与小米运动健康 App 官方步数达成 **0 步误差**；
   - 同步对 `distance` 与 `active_calories` 应用 30 分钟多 `sid` 去重并提升写入版本（`DEDUP_V2_VERSION_BUMP = 1e13`）。
3. **分钟级细粒度 Health Connect 写入**（`HealthWriter.android.kt`）：
   - 步数由 1 小时整点粗块改为分钟级 `[minuteStart, minuteStart + 60s)` 记录（`mifit-steps-min-<minuteStartSec>`、`Metadata.autoRecorded(Device.TYPE_WATCH)`），避免破坏 Android 17 系统内置手机计步的多源重叠聚合；
   - 写入前自动清理本应用自身遗留的旧小时步数记录（`mifit-steps-<hourStartSec>`），确保升级后无双计。
4. **24 小时查询前扩防 UTC 截断**（`HealthRepository.kt`、`DiagnosticInspector.kt`）：调用 `get_fitness_data_by_time` 时 `start_time` 统一前扩 24 小时，返回后按本地日期范围精确过滤，彻底解决中国区（UTC+8）`00:00~07:59` 步数遗漏。
5. **非步数指标精度加固**：
   - **睡眠**：在 `HealthDataNormalizer.normalizeSleep()` 中对同夜重叠的双 `sid` 睡眠段按「有效分期数 → 可穿戴优先」去重，并清理本应用旧重复睡眠段；
   - **静息心率**：`writeRestingHeartRate()` 改为读取本应用已有记录后按 `max(existingVersion + 1, baseVer)` 递增更新（值未变时幂等跳过）；
   - **心率**：5 分钟窗口改用按采样点数量单调递增的 `counterVersion`。

## 3. 调试版包名与安全隔离

- **调试版包名**：`com.bettermifitness.sync.debug`（应用名：`Mi Fitness Sync Debug`）
- **正式版包名**：`com.bettermifitness.sync`（应用名：`Better Mi Fitness Sync`）
- 调试版可与原版正式 APK 共存，**默认开启全局 Dry Run 模式**（仅拉取、解析、回读，不向 Health Connect 写入）。
- 进行真实写入测试前，请先暂停原版应用的自动同步。
- 调试页面内置「清理本调试包当日测试数据」功能，严格校验 `dataOrigin.packageName == context.packageName`，绝不删除其他应用的数据。

## 4. 编译、安装与 ADB 真机调试命令

### 4.1 编译调试版 APK 与单元测试

```powershell
$env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"
gradle :composeApp:testAndroidHostTest :androidApp:assembleDebug
```

调试 APK 输出路径：
`androidApp/build/outputs/apk/debug/androidApp-debug.apk`

### 4.2 安装与启动

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb devices -l
& $adb install -r androidApp\build\outputs\apk\debug\androidApp-debug.apk
& $adb shell monkey -p com.bettermifitness.sync.debug -c android.intent.category.LAUNCHER 1
```

### 4.3 采集结构化诊断日志 (Logcat)

所有关键链路均输出至 `BMFS_DIAG` tag（已过滤任何 Token/Cookie/密码等敏感字段）：

```powershell
& $adb logcat -c
& $adb logcat -s BMFS_DIAG:I
```

### 4.4 拉取本地导出的 JSON 诊断文件

在应用内「健康数据查看」或「Debug 调试」页面点击「导出 JSON」后，文件保存在应用外部私有目录，无需 Root 即可拉取：

```powershell
& $adb shell ls -la /sdcard/Android/data/com.bettermifitness.sync.debug/files/exports/
& $adb pull /sdcard/Android/data/com.bettermifitness.sync.debug/files/exports/ .\exported_diagnostics\
```
