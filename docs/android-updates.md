# 健康中枢 Android 应用内更新

2.5.0 起，Android 正式版可在「我的 → 应用更新 → 检查更新」手动检查版本。未登录时，登录页底部也有入口。调试包与 iOS 不提供 APK 安装。

## 第一次升级

从[正式版下载页](https://github.com/fengx1e/better-mi-fitness-sync/releases/latest)取得 BetterMiFitnessSync.apk，直接覆盖现有同包名同签名的应用。不要先卸载，卸载会移除本机数据库和配置。小米登录如已过期，请重新登录原账号。

## 检查、下载和安装

1. 点「检查更新」后，应用向 GitHub 请求本仓库的[最新正式版](https://api.github.com/repos/fengx1e/better-mi-fitness-sync/releases/latest)。此请求独立于小米账号、健康数据和私有站点，不附带其凭据或健康记录。
2. 新版会显示版本、体积和发布说明。选择下载后可以取消。下载失败时检查网络和可用空间，再重试。
3. 校验通过后点「安装更新」。如 Android 要求，进入系统设置允许本应用安装软件，再返回确认。拒绝权限或取消安装均可继续使用现有版本。部分设备可能受管理策略限制。
4. 安装完成后，在「我的」查看新版本。升级不会主动开启站点上传、系统写入或「来硬的」训练心率。

## 发布约定

- 使用稳定标签 `vX.Y.Z`，与 `scripts/resolve-version.sh` 的版本号公式一致。只接受版本码高于当前安装的正式包。发布时必须附带唯一的 `BetterMiFitnessSync.apk`，且 GitHub 的资产状态为 uploaded，含 SHA-256 和准确字节数。其他附件不会作为更新源。
- 从固定仓库的 HTTPS 地址开始，下载重定向仅放行明确列出的 GitHub 主机。元数据限制为 1 MiB，APK 上限为 150 MiB。暂存文件只在应用私有缓存中。下载后及发起安装前都核对长度、GitHub 返回的 SHA-256、包名、版本名称、版本码、非调试标志与当前安装的签名证书。
- 本仓库沿用上游公开的历史签名密钥以维持覆盖安装。相同证书本身无法证明来源。更新依赖受信任的 GitHub 仓库和 HTTPS 返回的资产摘要，发布账号或仓库失守时，摘要不能提供独立保护。手动升级时也请使用正式发布页。
- 只有用户触发安装时才交给 Android 系统确认。实现使用 [Android 安装来源权限](https://developer.android.com/reference/android/content/pm/PackageManager#canRequestPackageInstalls()) 和 [FileProvider](https://developer.android.com/reference/androidx/core/content/FileProvider) 的临时只读 URI 授权。

## 回归检查

在隔离模拟器中验证旧版、当前版和更高本地版本。覆盖断网、非法版本与附件、取消下载、安装权限拒绝后重试和系统安装。检查登录前与登录后的入口、中文和英文提示、浅色和深色、窄屏大字及页面滚动到末尾时的按钮可达性。所有测试只用构造数据。
