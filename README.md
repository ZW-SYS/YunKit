# 云匣 YunKit

简体中文 | [English](README.en.md)

> 宗旨：为人民服务。

开源的 Android 文件管理器 + APK 逆向工具箱。界面支持简体中文、繁體中文和 English（设置 → 外观 → 语言，默认跟随系统），采用 Miuix（HyperOS 风格）组件，跟随系统浅色 / 深色模式；文件按类型显示彩色图标。

- 维护者：**张云安（ZW-SYS）**
- 联系邮箱：cranecloud@hotmail.com
- 许可证：**GPL-3.0**（见 [LICENSE](LICENSE)）
- 包名：`io.github.zwsys.yunkit` · 版本 1.5.1（versionCode 14）· Android 8.0（API 26）及以上

云匣是一个从零编写的「同类工具」：功能方向参考了 MT 管理器这类工具，1.1.0 起又参照开源的 [OpenManager](https://github.com/uamo11/OpenManager)（GPL-3.0，基于 Hai Zhang 的 Material Files）补齐 APK 功能；云匣的界面与代码是自己写的，没有使用 MT 管理器的任何代码，也没有拷贝 OpenManager 的源文件（致谢见 [NOTICE](NOTICE)）；繁重的逆向工作交给成熟的开源库完成（见下方致谢）。云匣只提供通用的文件与逆向工具，**不包含任何针对特定应用的破解脚本**，请只在你有权处理的文件上使用。

## 下载与安装

发布形式：**维护者签名的 APK，下载即可安装；自行编译的可自签。**

本仓库的构建脚本只产出 **未签名、已 zipalign** 的 APK（`out/YunKit-1.5.1-arm64-unsigned-aligned.apk`），校验值见 `out/SHA256.txt`。自行编译后用你自己的密钥签名即可安装，例如：

```bash
apksigner sign --ks 你的密钥库.jks --out YunKit-1.5.1.apk out/YunKit-1.5.1-arm64-unsigned-aligned.apk
```

首次打开时请授予「所有文件访问权限」（Android 11+），否则只能浏览应用自己的目录。1.2.0 起申请网络权限，只用于你手动打开的「远程连接 / 浏览器访问 / FTP 服务」，云匣本身不联网、不统计；1.0.1 起声明 `QUERY_ALL_PACKAGES`，仅用于「工具 → 已安装应用」列出本机应用。1.0.2 起可选用 Shizuku / Root 提权查看受限目录，只在你手动授权后使用。

更新记录见 [CHANGELOG.md](CHANGELOG.md)。

## 1.5.0 新增

回收站、多标签页、最近访问、桌面快捷方式（自定义图标）、文件哈希、文件夹同步、打印、清理垃圾、图片归类；应用锁、文件加密（AES-256）、保险库；安装 APKS / XAPK、应用备份（无 Root / Shizuku / Root 分别写清楚备份了什么）、跟踪器扫描、应用详情（组件 / 权限 / AppOps / 冻结）、Logcat、SharedPreferences 编辑、预装应用卸载、Intent 拦截器；网盘（内置 rclone）、定时同步、下载管理；视频画中画、后台播放、字幕；MT VIP 对照：AXml 全量编辑与搜索、生成签名密钥、Arsc 查询与对比、Dex 修复 / 混淆对抗 / 重新划分 / 流程图、设置备份、快捷栏导入导出。详见 CHANGELOG.md。

构建网盘功能要先跑 `scripts/build-rclone.sh`（需要 Go 1.26+），把 rclone 编译成 `app/src/main/jniLibs/<abi>/librclone.so`（二进制太大，不放进仓库）。

## 1.4.1 新增
- 界面多语言：简体中文 / 繁體中文 / English，默认跟随系统。
- 国内加速：插件商店、检查更新、下载新版连不上 GitHub 时自动改走 jsDelivr 和加速线路，设置里可换线路或填自己的地址。
- 视频连播：同一文件夹的视频按文件列表顺序自动播放下一个，播放列表、接着上次进度播、播完后的五种模式，解不了的自动跳过。
- 「保存到云匣」存完定位并高亮新文件；关于页加「喜欢就到 GitHub 点个 Star」。

## 1.4.0 新增
- 侧边栏显示图标和名称，☀ / ☾ 切换深浅色，8 种主题色，工具带彩色图标、可隐藏。
- 连接 GitHub 检查更新，一键下载安装。
- 插件与商店：已安装 / 商店 / 仓库，一键下载 MT 插件，有新版本提示更新；编辑器拼图按钮、⚡ 快捷功能、选中文字的浮动菜单、文件菜单直接对文件运行插件。
- 打开方式面板、.txt 默认文本编辑器、图片 / 视频缩略图、「..」返回上级、⌂ 主页键、下拉菜单、通配 / 正则搜索和文件内替换、排序应用到子文件夹、导出文件列表。
- LocalSend 局域网互传、接收系统分享「保存到云匣」、复制双进度条、多选属性、相似照片 / 视频查重、磁盘分析、7z 加密文件名、SMB 提速。
- 彩蛋：连点三下侧边栏的云匣图标。

## 1.3.1 新增
- 支持 MT 管理器插件（.mtp）v2 / v3：翻译引擎、文本编辑器快捷功能与菜单、插件设置
- 双栏默认左右并排，字体调大；修复 ⇄ 切换窗格闪退；解码器检测增加系统软件解码器

## 1.3.0 新增
- 解码器检测：逐项标出视频哪里不被本机解码器支持；视频解码方式可切换（含强制硬解）
- MT 式排版：单窗格露边滑动、顶栏路径统计、底栏 ‹ › + ⇄ ↑、左侧抽屉、普通列表设置页
- 资源表（ARSC）编辑、RES 混淆、Dex 对比、SMB、提权写入、脚本插件

## 1.2.0 新增
- 内置图片查看器（滑动切换、缩放、动图、EXIF）、视频播放器（倍速、全屏、记住进度）、后台音乐播放器
- 批量重命名、文件比较、十六进制编辑、chmod、符号链接、分割 / 合并、查找重复文件
- 7z / tar / gz / bz2 / xz 解压，压缩为 tar.gz；SQLite 数据库编辑
- 远程连接 SFTP / FTP / WebDAV、浏览器访问、FTP 服务
- 终端、运行中的进程、应用管理（停用、卸载预装应用等，需 Shizuku / Root）
- MT 式 APK 弹窗

详见 [CHANGELOG.md](CHANGELOG.md)。

## 1.1.0 新增：APK 功能菜单（参照 OpenManager）
点一个 APK（或在「已安装应用」里选「APK 功能…」）：
- **快速编辑**：应用名（资源字符串会把所有语言一起改）、包名、版本号 / 版本名、最低 / 目标 SDK、可调试、extractNativeLibs —— 不用反编译，直接改二进制清单和资源表
- **克隆 APK**：换包名生成分身（自动补全相对类名，改 provider authorities、自定义权限、taskAffinity），可和原应用同时安装
- **查看组件**：Activity / 服务 / 广播接收器 / 内容提供器 / 别名 / 权限，标出是否导出、是否禁用、启动入口和 intent action
- **AndroidManifest.xml**：解码时把资源 ID 还原成 `@string/app_name` 这样的名字；可以直接编辑，保存时重新编码进一个新 APK（XML 写错会报错、不写文件）
- **翻译模式**：resources.arsc 里的字符串逐条显示「原文 / 译文」，可选已有语言或新增语言，只看未翻译、用原文填充，写入后得到新 APK
- **AntiSplit**：把 `.apks / .xapk / .apkm` 或一个装着拆分 APK 的文件夹合并成一个可直接安装的 APK
- **Apktool 反编译 / 回编译**：资源转 XML、代码转 smali 输出到 `*_src` 文件夹；改完后对文件夹用「更多 → Apktool 回编译」
- **注入 Toast**：启动 Activity 打开时弹一条你写的提示（smali 注入一个小类 + 一行调用），也能移除
- 反编译为 Java、签名 / 校验签名、Zipalign、安装
- 所有修改都另存为 **新的未签名 APK**（原文件不动），完成后可一键「用默认密钥签名」或「定位」

## 功能清单（1.0.2）

### 文件管理
- 双窗格浏览：**任何宽度（含手机竖屏）都左右并排显示两个窗格**（类似 MT 管理器），点哪个窗格里的条目就直接在那个窗格操作，无需切换；复制、移动的目标就是另一个窗格
- **顶部单一路径栏**（1.0.2）：显示当前窗格的路径、`文件夹:N 文件:M`、存储 `已用/总容量`，带「上级」按钮，随当前窗格切换而更新
- 「新建」：文件夹 / 文本文件（直接进编辑器，默认保存到当前目录）/ 空文件
- **Shizuku / Root 提权查看**（1.0.2）：授权后可列出 `/data`、`/data/data` 等受限目录（只读视图），打开只读副本、复制到另一窗格；不会自动请求 Root
- 按类型显示不同的彩色图标（文件夹、图片、视频、音频、压缩包、APK、Dex、文本、代码、HTML、PDF、字体、so 库、密钥库…）；**APK 文件直接显示它自己的应用图标**（后台解析并缓存）
- 复制 / 移动 / 重命名 / 删除 / 新建文件和文件夹 / 压缩为 ZIP
- 批量多选：长按进入；全选、反选、按类型（扩展名）选择
- 当前目录名称过滤（支持正则）；递归搜索（文件名关键字或正则，可同时搜索文本内容）
- 书签：内部存储、下载、根目录 + 自定义书签
- 把 **ZIP / JAR / APK 当作文件夹浏览**，并在里面添加（从另一窗格复制进去）、解压（复制到另一窗格）、删除、重命名、新建；未改动的条目原样拷贝（不重新压缩），STORED 条目保持对齐
- 文件属性：大小、时间、权限、MD5 / SHA-1 / SHA-256；压缩包内条目显示压缩方式与 CRC32
- 排序（名称 / 时间 / 大小 / 类型）、显示隐藏文件

### 查看与编辑
- **新建文档**（1.0.2）：工具 → 文本编辑器打开空白文档，保存时填写文件名并选择文件夹
- 语法高亮文本编辑器：Smali、Java/Kotlin/C 类、XML/HTML、JSON、脚本/配置文件；行号、自动换行、撤销/重做、查找/替换（正则、忽略大小写）、跳转到行；自动识别 UTF-8 / UTF-16（BOM）/ GBK 并按原编码保存
- 大文件：60 万字符以上自动切换「大文件模式」（按行懒加载渲染，点行编辑，支持查找和全部替换），最大 32 MB
- 压缩包内的文本可以直接编辑，保存时写回压缩包
- 二进制 XML（APK 里的 AndroidManifest.xml、res/*.xml）只读解码显示
- 图片查看器：按屏幕采样解码、双指缩放、拖动
- APK 信息：应用名、图标、包名、版本、最低/目标 SDK、权限列表、Dex 数量、原生库 ABI、签名状态与证书（主体、有效期、MD5/SHA-1/SHA-256、公钥指纹）

### APK 逆向
- **APK 签名**：云匣默认密钥（首次使用时在本机生成的 RSA-2048 自签名证书）或导入自己的 **JKS / PKCS12 / BKS** 密钥库；可选 V1 / V2 / V3；签名后自动用 apksig 校验
- **Zipalign**：4 字节对齐，`lib/*.so` 按 4096 页对齐；可先检查是否已对齐
- **Dex 编辑器**：打开 APK（单个或全部 classesN.dex）或 .dex 文件；按包浏览类、按类名过滤、Smali 全文搜索（正则）；编辑 Smali 后即时汇编校验（语法错误给出行列号），删除类；「编译并保存」重新生成 dex 并写回（原文件自动备份为 `.bak`），写回 APK 后可直接跳转签名
- **Smali → Java**：用 jadx 反编译单个类（含内部类），只读查看

### 工具页
「工具」按 HyperOS 风格分卡片：**可用**（APK 签名、APK 优化 / Zipalign、APK 信息、签名校验、Dex 编辑器、Smali 转 Java、已安装应用、文本编辑器、打开文件编辑、搜索、书签）、**权限**（Shizuku / Root 授权）、**开发中**（灰色禁用）。
- **已安装应用**（1.0.1 新增）：列出本机应用（可显示系统应用、按名称 / 包名过滤），带应用图标；查看 APK 信息、提取 base.apk（1.0.2 起可选择保存文件夹，默认 `内部存储/YunKit/apks/`，提取后可「定位」到文件管理）、复制包名
- **Shizuku / Root 授权**（1.0.2 新增）：查看状态、手动授权、快速打开 /data 等目录

### 本版未提供（功能开发中）
Arsc++ / AXML 深度编辑、XML 翻译 / 翻译模式、RES 资源混淆、DEX 对抗 / 反混淆 / 字符串解密、Dex 对比、十六进制编辑保存、网络存储（SFTP / SMB / WebDAV）、流程图、提权写入（受限目录内删除 / 重命名 / 写回）、插件。

## 编译

```bash
./scripts/build.sh            # 一键构建：out/YunKit-1.5.1-arm64-unsigned-aligned.apk + out/SHA256.txt
./scripts/test-engines.sh     # 在电脑上测试 ZIP/对齐、smali 往返、jadx、apksig 签名、AXML 解码
```

需要 JDK 17、Android SDK（compileSdk 37，build-tools 35.0.0）。Gradle 9.8.2，AGP 9.3.0，Kotlin Compose 插件 2.4.10，Jetpack Compose + Miuix 0.9.4。详细说明见 [notes/NOTES.md](notes/NOTES.md)。

## 开源库致谢

| 库 | 用途 | 许可证 |
|---|---|---|
| [smali / baksmali / dexlib2](https://github.com/google/smali)（Google 维护，原作者 JesusFreke） | dex ⇄ smali 反汇编与汇编、dex 写出 | BSD-3-Clause |
| [jadx-core / jadx-dex-input](https://github.com/skylot/jadx)（skylot） | Smali → Java 只读反编译 | Apache-2.0 |
| [apksig](https://android.googlesource.com/platform/tools/apksig/)（AOSP） | APK 签名（V1–V3）与校验 | Apache-2.0 |
| ANTLR 3 runtime | smali 语法解析 | BSD |
| Guava | smali / jadx 依赖 | Apache-2.0 |
| [Miuix](https://github.com/compose-miuix-ui/miuix)（compose-miuix-ui，`top.yukonga.miuix.kmp`：miuix-ui / miuix-preference / miuix-icons 0.9.4） | HyperOS 风格界面组件、主题与深色模式 | Apache-2.0 |
| [Shizuku API / provider](https://github.com/RikkaApps/Shizuku-API)（RikkaApps，13.1.5） | 用户授权后的提权 shell（查看受限目录） | Apache-2.0 |
| Jetpack Compose、Material 3、AndroidX | 界面基础 | Apache-2.0 |
| Kotlin、kotlinx.coroutines | 语言与异步 | Apache-2.0 |
| desugar_jdk_libs_nio | 在 API 26 上提供 java.nio.file 等 Java 11 API | GPL-2.0 with Classpath Exception |

感谢以上项目的作者与维护者。

## 许可证

Copyright (C) 2026 张云安（ZW-SYS）

本程序是自由软件：你可以依据自由软件基金会发布的 GNU 通用公共许可证第 3 版（GPL-3.0）重新发布和修改它。本程序不提供任何担保。完整条款见 [LICENSE](LICENSE)。
