# YunKit（云匣）维护笔记

维护者：张云安（ZW-SYS）<cranecloud@hotmail.com> · GPL-3.0

## 构建

```bash
./scripts/build.sh          # → out/YunKit-1.0.1-unsigned-aligned.apk + out/SHA256.txt
./scripts/test-engines.sh   # 主机侧引擎测试（JUnit），并用 SDK 的 apksigner / zipalign 交叉校验
```

环境（与 YunHub 完全相同的已知可用组合）：
- `source /workspace/work/tools/env.sh` → JDK 17、`ANDROID_SDK_ROOT=/workspace/work/tools/sdk`
- Gradle 9.8.2（`scripts/build.sh` 会在 `/tmp/gradle-9.8.2` 不存在时自动下载）、AGP 9.3.0、Kotlin Compose 插件 2.4.10
- compileSdk 37 / minSdk 26 / targetSdk 35，Java 17，Compose BOM 2026.06.01 + Material 3
- `GRADLE_USER_HOME=/tmp/gh-yunkit`；有 `HTTPS_PROXY` 时脚本会把代理（含认证）写进其 `gradle.properties`
- aarch64 主机：Maven 上的 aapt2 只有 x86，脚本加 `-Pandroid.aapt2FromMavenOverride=$SDK/build-tools/35.0.0/aapt2`
- 内存：`org.gradle.jvmargs=-Xmx3400m`，`workers.max=2`（沙箱约 7 GB 内存、2 核）
- 一次完整构建约 3–4 分钟；沙箱单条命令有 120 s 限制，所以用 `setsid nohup … &` 后台跑再轮询日志

`build.sh` 的检查项：构建产物必须存在；去掉任何 `META-INF/*.SF|RSA|EC|MANIFEST.MF`；`zipalign -p 4` 后 `zipalign -c` 校验；`apksigner verify` 必须**失败**（即未签名）；`aapt2 dump badging` 必须是 `io.github.zwsys.yunkit` / versionCode 2 / versionName 1.0.1（脚本顶部 `VER` / `VCODE`，改版本时与 app/build.gradle.kts 一起改）、有 `MANAGE_EXTERNAL_STORAGE`、**没有** `INTERNET`、启动 Activity 为 `io.github.zwsys.yunkit.MainActivity`、minSdk 26、targetSdk 35、不可调试；最后写 `out/SHA256.txt`（sha256 + 字节数）。脚本从不读写任何密钥库。

### 为什么关闭了 R8 / 开启 multidex
jadx-core、smali（ANTLR）、Guava 体量大且大量依赖反射 / ServiceLoader（jadx 插件、`clst/core.jcst` 资源）。R8 在 3.4 GB 堆里跑这么多库风险高，规则也难保证正确，所以 release 关闭 `isMinifyEnabled` / `isShrinkResources`，`multiDexEnabled = true`（方法数远超 64K，产物是 classes.dex…classes5.dex）。APK 约 11 MB。

### 依赖处理
- `coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")`：jadx / smali 用到 `java.nio.file`、`List.of` 等 Java 11 API，minSdk 26 上靠脱糖库提供。
- smali 3.0.9 在 POM 里把 **ANTLR 工具**（org.antlr:antlr、ST4、antlr 2.7.7）和 jcommander 声明成运行时依赖，设备上用不到，在 `configurations.configureEach` 里排除；`org.antlr:antlr-runtime:3.5.2` 显式声明（它原本是经 antlr 工具传递进来的）。
- 版本：smali/baksmali/dexlib2 用 **3.0.9**（任务书写 3.0.3；3.0.9 是 jadx-dex-input 1.5.6 所依赖的同一系列，避免同一库两个版本冲突，API 相同）；jadx-core / jadx-dex-input 1.5.6；apksig 9.5.1。

## 架构

单模块 `:app`，包名 `io.github.zwsys.yunkit`，Kotlin + Compose，无 DI、无 ViewModel，自写回退栈（沿用 YunHub 的做法）。

```
YunKitApp / MainActivity   根导航、BackHandler、全局对话框与进度遮罩；存储授权、安装、外部打开（FileProvider）
ui/
  Theme        白底 + 单一蓝色 #1677FF，大标题字号；SyntaxColors
  Icons (Ic)   手绘 24×24 单色线性图标（不引入 icons-extended），每种文件类型一个字形
  FileIcons    FileIcons（类型 → 字形 + 强调色）、ApkIcons（APK 启动图标：PackageManager 解析，IO 线程、并发 2、按路径+mtime+大小 LRU 200 缓存、≤96px、失败也缓存）、FileIcon 组件
  Nav / Ui     Screen 基类与回退栈；Ui.task(后台任务+进度+取消)、confirm/input/choose/message；bigStack(256 MB 栈线程)
  Widgets      TopBar、ListRow、KV、按钮、对话框、BottomAction、Chip、ComingSoon
  Highlight    单遍扫描的语法高亮（Smali / Java 类 / XML / JSON / 脚本），按行工作，供大文件懒渲染
fs/
  Zip          自写 ZIP 读取 + 重写器：未修改条目按原始字节拷贝（不重压缩），可在重写时对齐（zipalign），不支持 ZIP64
  Vfs          本地目录 / 压缩包内路径（Loc.Local / Loc.InZip）统一列举；压缩包内 添加/解压/删除/重命名/新建；zip-slip 防护
  Files        类型识别、复制/移动/删除/重命名、哈希；Prefs（书签、排序、隐藏文件、上次路径）
apk/
  Apk          apksig 签名（V1–V4 可选）与校验
  Keys         默认密钥（首次生成 RSA-2048 + 手写 DER 的自签名 X.509）、JKS 读取器（Android 没有 JKS provider，自己解析 + Sun 私钥保护算法解密）、PKCS12 / BKS 走系统 KeyStore
  Axml         二进制 XML → 文本（只读）
dex/
  DexEngine    Smali.disassemble(baksmali) / assemble(smali → 单类内存 dex → ClassDef) / writeDex(DexPool)；DexUnit 记录修改；DexProject 写回 .dex 或 APK
  Decompiler   jadx：只把目标类及其内部类打成内存 dex，用 DexInputPlugin.loadDex(bytes) 交给 jadx，不走文件和 jadx-zip
screens/
  FileManager  双窗格（任何宽度都左右并排，无 600dp 门槛、无标签切换）、多选、过滤、书签、属性、新建、压缩；Opener 按类型分发
  TextEditor   编辑器（≤60 万字符可编辑：撤销/重做、查找替换、跳转；更大：大文件模式按行懒加载、点行编辑）
  ApkScreens   APK 信息、签名页、ApkTools(zipalign / 校验)
  DexScreens   类包树、类名过滤、Smali 编辑、Java 查看、全文搜索、编译保存
  MiscScreens  图片查看、递归搜索、文件选择器、工具页（可用 / 开发中分组）、已安装应用、关于
```

### 关键设计
- **压缩包编辑**：所有压缩包修改都是「读原包 → 写新临时包 → 原子替换」，未改动条目原样拷贝，STORED 条目在重写时就对齐，所以压缩包内操作不会破坏 resources.arsc / .so 的对齐。APK 签名块（V2/V3）在重写时自然丢失，压缩包内修改 APK 后需要重新签名。
- **Dex 编辑**：打开时整份 dex 用 dexlib2 加载；某个类保存时立即用 smali 汇编（语法错误当场报出，不会污染已有修改）；「编译并保存」用 DexPool 把所有类（未改动的直接 intern DexBacked 类）写成新 dex，再替换进 APK（同时删掉旧 V1 签名文件，原文件备份为 `.bak`）。
- **深递归**：ANTLR 与 jadx 在大方法上递归很深，统一在 256 MB 栈的独立线程里跑（`bigStack`）。
- **签名**：apksig 写出时自动重新对齐（4 / .so 4096），所以「签名」即包含 zipalign。默认密钥只在本应用私有目录，卸载即丢失。
- 不申请 INTERNET 权限。

## 测试（scripts/test-engines.sh，主机 JUnit，全部通过）
输入：YunHub 1.0.1 的 APK（R8 混淆过的真实 Compose 应用）+ keytool 生成的 JKS（RSA）与 PKCS12（EC P-256）。
1. `zipRewriteAndAlign`：插入 3 字节 STORED 条目打乱对齐 → 对齐 → `checkAlign` 为空；删掉后与原包逐条 CRC 一致；SDK `zipalign -c -p 4` 通过
2. `vfsAddRenameDelete`：往压缩包添加文件夹（中文内容）、重命名目录、删除、解压
3. `manifestDecode`：AXML 解出 package / MAIN action
4. `smaliRoundTripAndSave`：反汇编 MainActivity → 加字段 → 汇编 → 写回 APK → 重新打开可见、类数量不变；语法错误报告且不覆盖已有修改；全文搜索命中；随机 200 个类 baksmali→smali 往返类型一致
5. `jadxDecompile`：MainActivity 反编译出 `class MainActivity`
6. `signWithAllKeys`：默认密钥 / JKS / PKCS12(EC) 三种签名，apksig 校验通过（V2+V3；输入 APK minSdk 26，所以 V1 虽写入但校验器不检查），SDK `apksigner verify` 与 `zipalign -c` 均通过；错误密码给出「密码」提示

## 已知限制
- **没有在真机 / 模拟器上运行过**（沙箱是 aarch64 无模拟器）。界面代码只经过编译；引擎经过主机测试。首次真机测试重点：存储授权流程、Dex 编辑器在大 APK 上的内存、jadx 在设备上的表现。
- 对 dex 做了 API 级扫描：
  - jadx 在 API 33 以下会用到不存在的 `InputStream.readAllBytes` 等方法，但只在读文件 / ZIP 输入、写文件时；云匣走内存加载路径避开了这些。若个别类在旧系统上反编译失败，界面会显示错误而不会崩溃（Throwable 被捕获）。
  - **apksig 的 `Asn1BerParser` 用到 `Type.getTypeName()`（API 28）**：在 Android 8.0/8.1（API 26/27）上，涉及 ASN.1 SET OF 解析的签名校验 / V1 证书读取可能失败。Android 9+ 无此问题。
  - kotlinx-coroutines 的 `ClassValue`（API 34）由协程库自身做了运行时判断。
- 文本编辑器：60 万字符以上进入大文件模式（按行编辑，不支持跨行选择 / 撤销）；32 MB 以上拒绝打开。可编辑模式在 30 万字符以上关闭高亮以保证流畅。
- ZIP：不支持 ZIP64（>4 GB 或 >65535 条目）与加密 ZIP；非 UTF-8 文件名按 GBK 尝试解码。
- 二进制 XML 只读，资源引用显示为 `@0x7f…`（不查 resources.arsc）。
- JCEKS 密钥库不支持（提示用 keytool 转 PKCS12）。
- 搜索结果最多 2000 条；Dex 全文搜索最多 500 处。
- 在压缩包中「移动」到另一压缩包 = 解压到临时目录再添加。

## 1.0.1 改动（versionCode 2）
- **双窗格默认并排**：去掉 `maxWidth >= 600.dp` 门槛和 PaneTabs，手机竖屏也左右两栏；每栏行更紧凑（名称 13sp、副标题 10sp、图标 24dp）。当前窗格白底 + 路径栏 BlueSoft 高亮，非当前窗格 `PaneInactive`(#F7F8FA)。点行 = `active = index` + 打开；选择与过滤仍按窗格独立。底栏「另一窗格」保留为便捷操作。
- **彩色类型图标**：Kind 新增 Html / Video / Audio / Pdf / Font / Lib；扩展名集合扩充（7z/rar/tar 等只识别图标，ZIP 读取器仍只浏览 zip 类：`FileTypes.isBrowsableArchive`）。颜色只着色图标，不改行背景。
- **APK 真实图标**：`getPackageArchiveInfo(path, 0)` → 设 `sourceDir/publicSourceDir` → `loadIcon`；未声明图标（icon == 0）或任何异常都回落到通用 APK 字形。仅磁盘上的 .apk；压缩包内的 .apk 条目仍用字形。
- **工具页分组**：「可用」在上，「开发中」灰色在下；新增「已安装应用」（需要 `QUERY_ALL_PACKAGES` 才能在 Android 11+ 看到全部应用；未加 INTERNET）。
- 同样未在真机上运行，只经过编译与 build.sh 检查。

## 本版未做（界面上标为「开发中」）
Arsc++ / AXML 深度编辑、XML 翻译、RES 混淆、DEX 对抗、十六进制编辑保存、翻译模式、网络存储（SFTP / SMB / WebDAV）、Dex 对比 / 反混淆 / 字符串解密、流程图、Root 操作、插件。也不包含任何针对特定应用的破解脚本。

## 下一步建议
1. 真机冒烟测试（Android 9、13、15 各一台），尤其 Dex 编辑器打开 30 MB 级 APK 的内存。
2. 文本编辑器换成按行模型的自绘编辑器，统一大小文件体验。
3. 资源表解析（resources.arsc）后让 AXML 显示资源名。
4. 考虑在 Android 8.x 上隐藏依赖 `Type.getTypeName` 的校验路径或提示。
