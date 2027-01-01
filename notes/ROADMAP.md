# 云匣 × OpenManager 融合路线图

参照：OpenManager v3.8.41（uamo11/OpenManager，GPL-3.0，基于 Material Files © Hai Zhang），克隆于 /workspace/work/OpenManager（约 29 万行 Kotlin，View 体系）。
云匣：Compose + Miuix，约 8 千行。融合方式：**不拷贝 OpenManager 的界面代码**，按云匣的 Miuix 风格重写功能；引擎层优先用同样的开源库（REAndroid APKEditor/ARSCLib、smali、apksig…）。

## 功能差距清单（✓ 云匣已有 · ◐ 部分 · ✗ 没有）

### 文件
- ✓ 双面板、压缩包内编辑、书签、名称/正则/内容搜索、属性+哈希
- ✗ 批量重命名、文件比较、分割/合并、符号链接创建、chmod 权限编辑、回收站、重复文件查找、图库视图
- ✗ 7z / RAR / TAR / 分卷解压（OpenManager 用 libarchive + Rust）、ZIP 密码与压缩级别、ZIP64、payload.bin 提取
### APK
- ✓ 信息、签名 V1–V4、校验、zipalign、安装 base APK
- ✗ 快速编辑（名称/包名/版本/SDK）、克隆 APK、查看组件、AndroidManifest 编辑、ARSC 翻译模式、AntiSplit（合并拆分）、Apktool 式反编译/回编译、注入 Toast、安装拆分 APK、创建密钥
### DEX / 资源
- ✓ Dex 编辑（smali）、全文搜索、Smali→Java（jadx）
- ◐ 二进制 XML 只读（1.1.0 起有资源名）
- ✗ 多 dex 同时编辑增强、.class/JAR 字节码编辑、JAR↔DEX、ARSC 编辑器、十六进制编辑器、DEX/APK 对比
### 编辑器
- ✓ 高亮、查找替换、大文件模式、缩放
- ✗ 多标签、自动补全、编码识别增强、.bak 备份选项
### 应用
- ◐ 已安装应用（信息、提取 base）
- ✗ 组件/权限管理、预装软件清理（UAD-ng 列表）、应用备份（Root）、跟踪器检测、设置数据库、运行中的应用 / 防火墙 / eBPF 活动
### 网络（需要 INTERNET 权限 —— 云匣至今坚持不申请，需用户拍板）
- ✗ SFTP/FTP/SMB/WebDAV、FTP 服务器、浏览器访问、链接/二维码分享、SSH/Telnet 终端、USB ADB/fastboot
### 其他
- ✗ 终端（含 Root）、插件/主题、视频/音乐播放、SQLite 编辑、保险库、Dead Man 防护、多主题

## 分阶段计划
- **阶段 1 → 1.1.0（本次）**：APK 功能菜单（快速编辑、克隆、查看组件、Manifest 解码带资源名 + 可编辑保存、ARSC 翻译模式、AntiSplit、Apktool 式反编译/回编译、注入 Toast、签名/校验）；已安装应用接入同一菜单；老 bug 修复；页面转场重做。
- **阶段 2 → 1.2.x**：文件增强（批量重命名、比较、分割合并、权限/符号链接、回收站、重复文件）、7z/RAR/TAR/分卷、ZIP64/密码 ZIP、十六进制编辑器、SQLite 编辑器、ARSC 全量编辑器、多 dex 对比。
- **阶段 3 → 1.3.x**：应用管理（组件启停、权限、预装清理、备份、设置数据库）、Shizuku UserService 提权写入、运行中的应用。
- **阶段 4 → 1.4.x**（需同意加网络权限）：SFTP/FTP/SMB/WebDAV、FTP 服务器、浏览器访问、SSH/Telnet、USB ADB/fastboot。
- **阶段 5**：终端、插件扩展、eBPF 应用活动、媒体播放、保险库、防护。

## 原则
- 不内置针对具体 App 的破解脚本；不加打赏/广告入口。
- NOTICE 致谢 OpenManager 与 Material Files（Hai Zhang），以及 REAndroid APKEditor/ARSCLib。
- 一次只跑一个 Gradle 构建。
