# 从原版 Better Mi Fitness Sync 迁移至改造版操作说明

为避免手机上长期存在两个重复写入 Health Connect 的应用来源（`com.bettermifitness.sync` 与 `com.bettermifitness.sync.debug`），请按以下步骤完成安全迁移。

---

## 1. 两个 APK 的区别

| 版本 | 文件路径 | 包名（Health Connect 数据源） | 默认 Dry Run | 用途 |
|---|---|---|---|---|
| **调试版 APK** | `androidApp/build/outputs/apk/debug/androidApp-debug.apk` | `com.bettermifitness.sync.debug` | **默认开启（只读）** | 隔离测试、真机抓包/日志/幂等验证 |
| **长期使用正式版 APK** | `androidApp/build/outputs/apk/release/androidApp-release.apk` | `com.bettermifitness.sync` | **默认关闭（正常写入）** | 长期日常使用，直接覆盖升级原版应用 |

> [!NOTE]
> 改造版正式 APK 与原版 GitHub Release 使用完全一致的包名（`com.bettermifitness.sync`）与签名证书（`androidApp/debug.keystore`），可直接覆盖安装，**保留您现有的小米账号登录态与定时同步设置**。

---

## 2. 推荐迁移步骤

### 第一步：清理调试版测试数据并卸载调试版（避免双源长期并存）
1. 打开手机上的 **Mi Fitness Sync Debug** → 进入 **「Debug 调试与链路诊断」**。
2. 切到曾执行过真实写入测试的日期（例如 `2026-12-07`），点击红色按钮 **「清理本调试包在 2026-12-07 写入的测试数据」** 并确认（该操作严格校验包名，仅删除 `com.bettermifitness.sync.debug` 写入的数据）。
3. 卸载调试版 App（`com.bettermifitness.sync.debug`）：
   ```powershell
   adb uninstall com.bettermifitness.sync.debug
   ```

### 第二步：覆盖安装改造版长期使用正式 APK
```powershell
adb install -r androidApp\build\outputs\apk\release\androidApp-release.apk
```
或在手机文件管理中直接安装 `androidApp-release.apk`。

### 第三步：补全读取权限并刷新历史 7 天步数
1. 打开 **Better Mi Fitness Sync**（改造版正式应用）。
2. 进入 **「健康数据查看」** 或 **「Debug 调试与链路诊断」**，点击 **「授权 Health Connect 读取/写入权限」**，确保读/写权限完整。
3. 确认全局 **Dry Run 模式已关闭**（正式版默认关闭）。
4. 返回首页点击 **「立即同步」**（默认覆盖最近 7 天）：
   - 改造版会在写入新的分钟级步数记录（`mifit-steps-min-*`）前，**自动删除原版遗留的同小时粗粒度步数记录（`mifit-steps-*`）**；
   - 距离与活动热量会以更高版本号（`+1e13`）自动覆盖原版虚高的历史记录。
5. 若您需要修正更早（超过 7 天，例如最近 30 天）的历史步数，可在 **「高级同步控制」** 中切换到「日期范围」或「最近 N 天（30 天）」执行一次手动同步。

### 第四步：检查 Health Connect 数据源优先级（强烈推荐）
由于 Android 17 系统内置了手机计步来源（`com.android.healthconnect.phone.*`）：
1. 打开手机 **设置 → Health Connect → 数据和访问权限 → 活动 → 步数 → 管理数据 / 应用优先级**。
2. 将 **Better Mi Fitness Sync** 拖动到 **第一位（高于手机系统计步）**。
3. 如您只希望以小米运动健康融合后的步数为唯一权威来源，也可以在 Health Connect 中关闭手机自带计步写入权限（可选，不影响小米运动健康与手表本身）。

### 第五步：验证迁移结果
1. 在应用内打开 **「健康数据查看」**，查看昨天（如 `2026-12-07`）的步数对照：
   - **应用转换结果** 应与小米运动健康 App 显示一致（如 `10,670`）；
   - **HC 回读来源** 中 `com.bettermifitness.sync` 应为精确的 `10,670`（分钟级记录），且不再存在 `com.bettermifitness.sync.debug` 来源；
   - **HC 官方聚合** 不再出现原版 `25,027` 之类的异常虚高。
2. 在「设置」中确认 **后台自动同步** 处于开启状态即可长期稳定使用。
