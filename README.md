# LocalGboard

纯离线 Android 系统输入法（Kotlin + 原生 XML + 自定义 Canvas View），仅声明 `android.permission.VIBRATE` 权限，零网络请求。

## 主要特性
- **低延迟毛玻璃键盘**：API 31+ 支持真实跨窗口模糊（`FLAG_BLUR_BEHIND`），低版本自动回退磨砂材质，跟随系统浅色/深色主题。
- **Gboard 交互手势**：Shift 三态、顶排长按输入数字、空格键滑动移光标、退格键加速连删与左滑删词、按键放大气泡与触觉反馈。
- **物理键盘适配**：连接外接键盘后自动收起软键盘，仅保留 `44dp` 紧凑候词栏，支持物理键盘直接打字、空格上屏与数字选词。
- **离线拼音与简繁引擎**：内置常用词库与 DP 拼音切分、Viterbi/DAG 整句解码、`user_dict` 自学习、Bigram 下一词联想及 OpenCC 简繁转换。
- **应用内词库与防投毒**：支持通过系统文件选择器离线导入 `.db / .dict.yaml / .txt`，自动过滤非汉字、控制/双向欺骗字符、异常音节数与越界词频。

## 自动构建并下载 APK（GitHub Actions）
推送到 `main` / `master` 分支后，GitHub Actions 会自动：
1. 拉取雾凇拼音（`rime-ice`）与 `OpenCC` 词表并打包为 `ime_dict.db`（失败时自动回退内置精简词库）。
2. 生成临时调试签名文件并执行 `./gradlew :app:assembleDebug`。
3. 上传可下载安装包：**Actions → Build LocalGboard APK → 对应运行记录 → Artifacts → `LocalGboard-debug-apk`**。

也可在 GitHub 仓库的 **Actions → Build LocalGboard APK → Run workflow** 中手动触发（可选勾选 `include_ext_dict` 打包扩展大词库）。
