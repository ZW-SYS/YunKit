# YunKit（云匣）维护笔记

维护者：张云安（ZW-SYS）<cranecloud@hotmail.com> · GPL-3.0

## 构建

```bash
./scripts/build.sh          # → out/YunKit-<VER>-unsigned-aligned.apk + out/SHA256.txt
./scripts/test-engines.sh   # 主机侧引擎测试（JUnit），并用 SDK 的 apksigner / zipalign 交叉校验
```

环境（与 YunHub 完全相同的已知可用组合）：
- `source /workspace/work/tools/env.sh` → JDK 17、`ANDROID_SDK_ROOT=/workspace/work/tools/sdk`
- Gradle 9.8.2（`scripts/build.sh` 会在 `/tmp/gradle-9.8.2` 不存在时自动下载）、AGP 9.3.0、Kotlin Compose 插件 2.4.10
- compileSdk 37 / minSdk 26 / targetSdk 35，Java 17，Compose BOM 2026.06.01 + Miuix 0.9.4（Material 3 只作底层兜底）
- `GRADLE_USER_HOME=/tmp/gh-yunkit`；有 `HTTPS_PROXY` 时脚本会把代理（含认证）写进其 `gradle.properties`
- aarch64 主机：Maven 上的 aapt2 只有 x86，脚本加 `-Pandroid.aapt2FromMavenOverride=$SDK/build-tools/35.0.0/aapt2`
- 内存：`org.gradle.jvmargs=-Xmx3400m`，`workers.max=2`（沙箱约 7 GB 内存、2 核）
- 一次完整构建约 3–4 分钟；沙箱单条命令有 120 s 限制，所以用 `setsid nohup … &` 后台跑再轮询日志

`build.sh` 的检查项：构建产物必须存在；去掉任何 `META-INF/*.SF|RSA|EC|MANIFEST.MF`；`zipalign -p 4` 后 `zipalign -c` 校验；`apksigner verify` 必须**失败**（即未签名）；`aapt2 dump badging` 必须是 `io.github.zwsys.yunkit` / 脚本顶部 `VER` / `VCODE` 指定的版本（1.1.0 = versionCode 7；脚本顶部 `VER` / `VCODE`，改版本时与 app/build.gradle.kts 一起改）、有 `MANAGE_EXTERNAL_STORAGE`、**没有** `INTERNET`、启动 Activity 为 `io.github.zwsys.yunkit.MainActivity`、minSdk 26、targetSdk 35、不可调试；最后写 `out/SHA256.txt`（sha256 + 字节数）。脚本从不读写任何密钥库。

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
  Theme        MiuixTheme（跟随系统深色），C.* 全部映射到 MiuixTheme.colorScheme；内嵌 MaterialTheme 颜色由 Miuix 配色推导；SyntaxColors 浅/深两套
  Icons (Ic)   手绘 24×24 单色线性图标（不引入 icons-extended），每种文件类型一个字形
  FileIcons    FileIcons（类型 → 字形 + 强调色）、ApkIcons（APK 启动图标：PackageManager 解析，IO 线程、并发 2、按路径+mtime+大小 LRU 200 缓存、≤96px、失败也缓存）、FileIcon 组件
  Nav / Ui     Screen 基类与回退栈；Ui.task(后台任务+进度+取消)、confirm/input/choose/message；bigStack(256 MB 栈线程)
  Widgets      Miuix 封装：TopBar(SmallTopAppBar/TopAppBar)、Page(Scaffold + 可折叠大标题)、CardGroup(Card+SmallTitle)、ArrowRow(ArrowPreference)、WindowDialog 对话框、TextButton、TextField、Checkbox、BottomBar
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
  MiscScreens  图片查看、递归搜索、文件选择器、工具页（可用 / 权限 / 开发中 卡片）、已安装应用、关于
  PrivScreen   ElevateUi（用户主动的 Shizuku / Root 授权流程）+「Shizuku / Root 授权」页
priv/
  Elevated     Shizuku（反射调用 Shizuku.newProcess）/ su 提权 shell：状态检测、授权、list（find+stat，退回 ls -1Ap）、readToCache（cat）、copyOut（cp -R）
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

## 1.0.2 改动（versionCode 3）
- **Miuix**：依赖 `top.yukonga.miuix.kmp:miuix-ui-android` / `miuix-preference-android` / `miuix-icons-android` **0.9.4**（miuix-core、miuix-squircle 由 miuix-ui 传递引入）。0.9 把旧的单一 `miuix` 构件拆成了 miuix-ui / miuix-core / miuix-preference…，旧 SuperArrow / SuperDialog 在 0.9 叫 `ArrowPreference`（miuix-preference）/ `WindowDialog`（window 包，不依赖 Scaffold 的 popupHost，适合全局对话框槽位）。0.9.4 的 POM 要求 kotlin-stdlib 2.4.20、JetBrains Compose foundation 1.12.0，与 Kotlin Compose 插件 2.4.10 / BOM 2026.06.01 第一次就编译通过。组件 API 全部照 sources jar 写。`C.*` 变成 `@Composable` getter（读 MiuixTheme.colorScheme），所以只能在组合里用；`FileIcons.color()` 的文件夹色改为常量 #3482FF（Miuix 蓝）。`values-night/themes.xml` 让窗口底色在深色下为黑色。Manifest 的 `configChanges` 含 `uiMode`，切深浅色不重建 Activity，Compose 直接重组（SyntaxColors.dark 是状态）。
- **单一路径栏**：`FileManagerScreen.PathBar()` 读 `cur`（当前窗格）：路径、`文件夹:N 文件:M`（由 items 计数）、`StatFs` 的 已用/总；Pane 不再有自己的路径栏，用 2dp 主色细线 + 卡片底色标示当前窗格。底栏去掉「另一窗格」；「交换左右窗格」在「更多」里。
- **新建文本文件**：`TextEditorScreen.newDocument(dir, onSaved)`：saver 为空、`newDocDir` 非空 → 首次保存弹 SaveAsDialog（文件名 + 目录行，点目录行推 `PickFileScreen(pickDir = true)`，选完回到对话框），同名可覆盖 / `FileOps.unique` 自动改名 / 重填；写入后把 saver 绑定到新文件、标题和高亮语言跟着改。
- **定位**：`FileManagerScreen.locate(file)` 弹回栈底的文件管理，当前窗格 `go(dir)` 并设置 `Pane.highlight`（刷新后滚到该行并高亮）。用于提取 APK 完成对话框（`Ui.message(…, "定位")`）、APK 信息页、编辑器「更多」、从受限目录复制完成后。
- **Shizuku / Root**：`dev.rikka.shizuku:api` + `provider` 13.1.5，Manifest 注册 `rikka.shizuku.ShizukuProvider`（authorities `${applicationId}.shizuku`）；provider aar 自带 `moe.shizuku.manager.permission.API_V23` 权限声明，没有 INTERNET。授权只在用户点击时发生（工具 → Shizuku / Root 授权、打开失败页「提权查看」、更多 → 提权查看当前目录）；Shizuku 授权会记住（下次仍由 Shizuku 报告已授权时恢复），Root 每次进程启动都要重新点。Shizuku 13 的 `newProcess` 是 private，这里用反射调用（社区常用做法；完整做法是 UserService，后续可换）。Pane 列目录时普通 `Vfs.list` 失败且已授权 → 改走 `Elevated.list`，`elevatedView = true`，此时删除 / 重命名 / 移动 / 新建被拦下（只读视图），复制只能「复制出来」到另一窗格的本地目录。fs/、apk/、dex/ 引擎代码未改（提权是新包 priv/，不扩展 `Loc`）。
- 同样**未在真机上运行**：Miuix 的视觉效果、深色模式、可折叠标题、Shizuku/su 交互都只经过编译和 build.sh 检查。

## 本版未做（界面上标为「开发中」）
Arsc++ / AXML 深度编辑、XML 翻译、RES 混淆、DEX 对抗、十六进制编辑保存、翻译模式、网络存储（SFTP / SMB / WebDAV）、Dex 对比 / 反混淆 / 字符串解密、流程图、提权写入（受限目录内删除 / 重命名 / 写回，1.0.2 只有只读视图 + 复制出来）、插件。也不包含任何针对特定应用的破解脚本。

## 下一步建议
1. 真机冒烟测试（Android 9、13、15 各一台），尤其 Dex 编辑器打开 30 MB 级 APK 的内存；1.0.2 重点看 Miuix 深色模式、对话框、Shizuku 授权与 /data 列目录。
2. 提权写操作：换成 Shizuku UserService（AIDL）后再做删除 / 重命名 / 写回。
2. 文本编辑器换成按行模型的自绘编辑器，统一大小文件体验。
3. 资源表解析（resources.arsc）后让 AXML 显示资源名。
4. 考虑在 Android 8.x 上隐藏依赖 `Type.getTypeName` 的校验路径或提示。

## 1.0.5 改动（versionCode 6）
- ui/Motion.kt：NavHost（AnimatedContent 页面过渡，Nav.forward 记方向）、DialogHost（自绘对话框槽：遮罩淡入 + 底部弹簧弹起，MxDialog 不再用 Miuix WindowDialog）、pressScale / appearIn / pressedScale。返回键先关对话框。
- ui/Gestures.kt：pinchZoom（Initial 阶段只拦双指）、ZoomBadge、CompactBar（编辑器/查看器单行顶栏）。
- 文件管理：窗格用 pointerInput(Initial) 的 awaitFirstDown 切当前栏（不消费事件，滚动也会切）；Pane.navGen/navDir 驱动列表滑入。
- docs/：Ole（CFB 读取）、Legacy（.doc 片段表文字+表格、.ppt 记录遍历取最后一个 DocumentContainer、RTF、ODT）、Docx、Pptx（占位符位置从 layout/master 取、组变换、表格、主题色）、Sheets（xlsx/csv）、Books（TXT 章节正则、EPUB）。Opener.office 先嗅探文件头（PK/OLE/{\rtf/<）。
- screens/：PdfScreen（PdfRenderer 单线程渲染、LRU 96MB、按 25% 档位重渲）、HtmlScreen（+Markdown 转换）、OfficeScreens（DocScreen/SlidesScreen/SheetScreen）、ReaderScreen（Prefs rd* 存字号/行距/主题/位置）。
- 测试：app/src/test/.../DocsTest.kt 用 /tmp/ds 样例（pandoc 生成 docx/odt/rtf/epub、python-pptx、openpyxl、POI test-data 的 doc/ppt），结果写 /tmp/docs-test.txt；testImplementation kxml2。
- 同样**未在真机上运行**。旧 .xls/.et/.ods、.mobi/.umd、加密 PDF 不支持内置预览（给外部打开 / 文本打开）。

## 1.1.0 改动（versionCode 7）—— 融合 OpenManager 第一阶段
路线图与功能差距清单：notes/ROADMAP.md。参考源码：/workspace/work/OpenManager（v3.8.41）。OpenManager 各源文件头写着 "All Rights Reserved"（与仓库 GPL-3.0 许可矛盾），所以**只参考功能与做法，不拷贝任何源文件**；引擎用和它相同的开源库 REAndroid APKEditor。
- **依赖**：`app/libs/apkeditor-1.4.8-yunkit.jar` = 官方 APKEditor-1.4.8.jar（github.com/REAndroid/APKEditor/releases，sha256 026906af…c20f）删掉 `org/antlr/**`、`antlr/**`、`com/beust/**`（与 antlr-runtime 3.5.2 重复 / 用不到）、`android/**`、`org/xmlpull/**`、`javax/annotation/**`（平台自带，留着会与 android.jar 冲突）。`frameworks/android/android-23…36.apk` 必须**全部保留**：InternalFrameworks 的「最接近版本」查找只剩一个时会找不到（No resource found for version: 0）。jar 自带 org.jf smali 2.5.2，与我们的 com.android.tools.smali 3.0.9 包名不同，不冲突。主机测试需要 `app/testlibs/apkeditor-android-stubs.jar`（被删的 android.* 桩，仅 testImplementation）。APK 体积约 +4.5 MB。
- **apk/ApkEdit.kt**（不依赖 Android，可主机测）：basic / quickEdit（应用名是资源引用时改该资源的所有配置值）/ renamePackage（先 ensureFullClassNames，再改 package、provider authorities、以旧包名开头的自定义 permission 及其引用、taskAffinity）/ clone（APKEditor 自带 Cloner 是「未实现」桩，所以自己写）/ components / manifestXml（先加载资源表 → @string/… 名字）/ saveManifest（`AndroidManifestBlock.setApkFile(module)` + `parse(XmlPullParser)` 重新编码，解析器由 `ApkEdit.XmlParsers.factory` 注入：设备上 `android.util.Xml.newPullParser()`，测试里 kxml2）/ strings · saveStrings（ResourceEntry.getOrCreate(ResConfig.parse(locale)).setValueAsString）/ antiSplit（Merger）/ decompile（Decompiler，type=xml）/ build（Builder）。所有写出都先删 META-INF 签名文件和签名块，写临时文件再改名。APKEditor 的日志通过覆写 CommandExecutor.logMessage/logWarn/logError 转给进度条（不动 System.out）。
- **dex/ToastInject.kt**：在启动 Activity 的 onCreate 里 `invoke-super …onCreate` 之后插一行 `invoke-static/range {p0 .. p0}, Lyunkit/ToastHook;->show(Landroid/content/Context;)V`（/range 形式不受 4 位寄存器限制，也不用新寄存器）；没有 onCreate 就补一个。ToastHook 是一个 `.registers 3` 的小类，消息里非 ASCII 全部转成 \uXXXX。重复注入只保留一处调用，可移除。`DexProject.save` 新增 `backup` 参数（放在 onStep 前面，避免旧调用的尾随 lambda 错绑）。
- **screens/ApkActions.kt**：APK 功能菜单、QuickEditScreen（快速编辑 / 克隆，可「完成后用默认密钥签名」）、ComponentsScreen、TranslateScreen（第二次保存以上次输出为基础，避免丢前面的译文）。输出规则：原文件同目录 `名字_edited/clone/manifest/translated/toast/merged.apk`；目录不可写（/data/app 的 base.apk）时写到 `内部存储/YunKit/out`。
- **转场**：NavHost 改为整屏滑入 + 旧页左移 1/4 并降到 0.6 透明度，返回时 `targetContentZIndex = -1` 让正在关闭的页留在上面；临界阻尼弹簧 stiffness 520 + IntOffset.VisibilityThreshold。
- **bug 修复**：FileOps.copyInto 遇符号链接用 Os.readlink/Os.symlink 重建（失败且是目录则跳过）；dirSize 不跟随链接；rename 只改大小写时经临时名中转；move 禁止移动到自身（dstDir == src）。MessageDialog 支持多个 extra 按钮。
- **测试**：app/src/test/.../ApkEditTest.kt（5 项，全部通过）：快速编辑 + 克隆（签名后 SDK apksigner 通过、aapt2 包名为 .clone）、组件与清单（加 VIBRATE 权限往返、坏 XML 报错不写文件）、翻译模式（ja 写入后可读回）、AntiSplit（只含 base 的 .apks）+ 反编译 / 改一个 smali / 回编译、Toast 注入 / 重复注入 / 移除（d8 能重新读入注入后的 dex）。**未用真实多 split 的 .apks 测过 AntiSplit**。
- 依然**未在真机上运行**；重点看：大 APK 反编译的内存与耗时（APKEditor 在设备上跑 baksmali）、android.util.Xml 解析器对清单编码是否与 kxml2 一致、默认密钥签名后安装。

## 1.4.0 架构笔记
- 外观：ui/Theme.kt `Look`（mode 0 跟随 / 1 浅 / 2 深，accent 下标）→ Prefs.themeMode / accent；Miuix light/darkColorScheme(primary=…)。
- 侧边栏：screens/FileManager.kt `Drawer()`，工具列表 `tools()`（id 用于隐藏，Prefs.hiddenTools；折叠 Prefs.collapsed；添加存储 Prefs.extraStorages）。彩蛋 `TripleTap`（ui/Gestures.kt）→ screens/Egg.kt `MissingChildrenScreen`（解析 baobeihuijia.com/bbhj 首页 person-image 块，仅 contents/3、4；备用 jsDelivr wumisc/antiburn-missing-kids kids.json）。
- 更新：net/Updater.kt（api.github.com releases/latest，备用仓库根目录 update.json 经 jsDelivr）。每次发版要改 update.json。
- 插件商店：mtp/MtScreens.kt `MtStore`（plugins/index.json + 用户添加的仓库；index 由 scripts/update-plugin-index.py 生成，来源 plugins/sources.json）。插件字符串解析 `MtPlugins.res()`。编辑器入口 `MtEditor.run/menu`，TextEditorScreen.afterLoad。
- 打开方式：screens/OpenWith.kt；搜索：screens/Search.kt；磁盘分析：screens/DiskUsage.kt；分享接收：screens/Incoming.kt + Manifest activity-alias SaveToYunKit；LocalSend：net/LocalSend.kt + screens/LocalSendScreen.kt（接收用 HTTP 协议，端口 53317）。
- 缩略图：ui/FileIcons.kt `Thumbs`（Prefs.thumbs）。复制进度：fs `CopyMeter` + Ui.busyBars。SMB：net/Remote.kt PipelinedSmbStream（>4MB 文件 6 路并行 512KB）。

## 1.5.0 架构笔记
- 回收站 fs/Trash.kt（卷根 `.YunKitTrash/<id>/` + `<id>.json`，Prefs trash.on / trash.days，启动时 purgeOld）；删除统一走 screens/Security.kt `Deleter.remove`。
- 多标签 Pane.tabs/tab（FileManager.kt，TabStrip）；最近访问 / 桌面快捷方式 / 打印 / 哈希 / 文件夹同步 / 清理 / 图片归类：screens/FileExtras15.kt（History、Shortcuts.EXTRA 由 MainActivity.handleIntent 处理）。
- 加密 fs/Crypto.kt（.yenc：YKENC1 + salt + iter + 8B 前缀 + 分块 AES-GCM，块 ≤1MiB，AAD=块号+结束标记）；保险库 fs/Vault.kt（.YunKitVault，index.yv 加密目录）+ fs/VaultProvider.kt（DocumentsProvider，authority ${applicationId}.vault）；应用锁 screens/Security.kt AppLock（PIN 哈希 SHA-256×20000 + 盐，framework BiometricPrompt），LockOverlay 在 MainActivity.Root 最上层。
- apps/Installer.kt（PackageInstaller 会话，Receiver 处理 PENDING_USER_ACTION）；apps/Backup.kt（三档 Level，meta.json + 说明.txt）；apps/Trackers.kt（dexlib2 读类名前缀）；apps/Debloat.kt；screens/AppScreens15.kt（AppDetail / ActivityLauncher / BackupScreen / Logcat / PrefsEdit / Debloat）；InterceptActivity + 默认禁用的 activity-alias InterceptAlias。
- 网盘 net/Rclone.kt：rclone 在 lib/<abi>/librclone.so（jniLibs.useLegacyPackaging=true 才能 exec）；环境变量 YUNKIT_DNS（系统 DNS）由 scripts/rclone/yunkit_dns.go 读取；配置用非交互协议 `config create … --non-interactive --all` + `config update --continue --state S --result R`，密码答案要先 `rclone obscure`；浏览 = `serve webdav` 到 127.0.0.1 随机端口再用 WebDavFs。定时同步 net/SyncTasks.kt（WorkManager 周期任务，rclone copy/sync/bisync；YunKit 自己的连接用 `:sftp,host=…:` 连接串）。
- 下载 net/Downloads.kt（Range 分段 + `.ykdl` 临时文件 + 前台服务 dataSync）；screens/DownloadsScreen.kt；Incoming 收到链接时提供下载。
- 视频：VideoScreen.current / onAppStop / onAppUserLeave（MainActivity 调），MainActivity.inPip；BgPlayService；字幕 SubtitleConfiguration（同名自动 + 手动 + screens/MediaExtras15.kt SubtitleSearch：assrt / OpenSubtitles，用户自己的 key 存 Prefs sub.assrt / sub.os）。
- MT VIP：apk/ApkMore.kt（saveXml 用 ResXmlDocument.parse + ByteInputSource 替换；searchXml；resAll/arscDiff；generateKeystore PKCS12）；dex/DexTools.kt（repair：修 file_size / SHA-1 / Adler32 + dexlib2 重写；repartition：DexPool mark/reset/hasOverflowed；deobfuscate：DexRewriter 改类段、全部怪字段、私有 / 静态怪方法，字段 / 方法引用沿父类链解析；flow：smali 文本切基本块）；screens/MtVip15.kt（XmlList/XmlSearch/ArscQuery/ArscDiff/KeyGen/DexToolsUi/FlowScreen/QuickBar/SettingsBackup/ShortcutIcon）。
- 测试：app/src/test/.../V15Test.kt（加密往返含截断 / 错密码、Dex 修复 / 划分 / 混淆对抗、流程图、XML / ARSC、生成密钥、跟踪器）。
- i18n：新字符串英文在 i18n/en_extra.tsv（1.5.0 一次补了 926 条）。
