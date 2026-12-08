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

## 2. 步数偏高核心疑点清单（待真机实测验证）

在未获取真机实测证据前，**本调试版保留原始步数计算与写入逻辑不变**，优先重点采集以下 6 类证据：

1. **多设备源 (`sid`) 重叠记录**：小米云端 `steps` 流是否同时包含手机计步 (`sid` A) 与小米 Watch S4 (`sid` B) 的重叠分钟记录？当前 `parseHourlySteps` 未按 `(time)` 或 `(sid, time)` 去重，直接全部相加。
2. **同一 `sid` 重复时间戳或分页重叠**：是否存在相同 `(sid, time)` 多条记录或分页边界重复。
3. **运动重叠扣减与双写机制**：小时步数 `mifit-steps-*` 与运动步数 `mifit-workout-*:steps` 区间重叠；若某次同步中 `overlapWorkouts` 拉取失败或运动关闭/开启切换，或比例扣减与实际步数分布不一致，以及 Health Connect 对同源重叠 `StepsRecord` 的官方聚合行为。
4. **Health Connect 多来源 (`dataOrigin`) 叠加**：手机中是否同时存在多个应用（如原版 `com.bettermifitness.sync`、小米运动健康、系统计步、第三方健康 App）向 Health Connect 写入步数。
5. **时间窗口与跨日/跨小时边界**：原版默认同步窗口为 `now - N days`（非本地零点对齐），首小时会被截断；另外 `counterVersion(steps)` 在历史值偏高后，若后续出现更低修正值且无 version bump，HC upsert 不会覆盖旧的高值。
6. **原始字段口径确认**：确认中国区 Watch S4 返回的 `steps` 字段究竟是分钟增量值还是累计值，以及 `daily_report` / `step_daily_report` 是否存在官方汇总口径。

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
