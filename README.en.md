# YunKit (云匣)

[简体中文](README.md) | English

> Motto: Serve the people.

An open-source Android file manager and APK reverse-engineering toolbox. The UI is available in Simplified Chinese, Traditional Chinese and English (Settings → Appearance → Language; follows the system by default).

- Maintainer: **Zhang Yun'an (ZW-SYS)**
- Contact: cranecloud@hotmail.com
- Licence: **GPL-3.0** (see [LICENSE](LICENSE))
- Package: `io.github.zwsys.yunkit` · version 1.5.1 (versionCode 14) · Android 8.0 (API 26) and later

YunKit is written from scratch. Its feature set takes MT Manager-style tools as a reference, and since 1.1.0 also the open-source [OpenManager](https://github.com/uamo11/OpenManager) (GPL-3.0, based on Hai Zhang's Material Files). YunKit's UI and code are its own: it uses no MT Manager code and copies no OpenManager source files (credits in [NOTICE](NOTICE)). The heavy reverse-engineering work is done by mature open-source libraries. YunKit only provides general file and reverse-engineering tools and **contains no cracking scripts for any specific app**; only use it on files you have the right to handle.

## Download

Get the signed APK from [Releases](https://github.com/ZW-SYS/YunKit/releases) and install it. YunKit checks GitHub for new versions itself (with jsDelivr / mirror fallback where GitHub is unreachable).

Building from source (`scripts/build.sh`) produces an **unsigned, zipaligned** APK; sign it with your own key:

```bash
apksigner sign --ks your.jks --out YunKit-1.5.1.apk out/YunKit-1.5.1-arm64-unsigned-aligned.apk
```

On first launch, grant "All files access" (Android 11+). Network access is only used by features you open yourself (plugin store, update check, remote connections, browser access, FTP server, LocalSend). No analytics, no ads, no donations.

## Highlights

- **File manager**: two panes side by side, back / forward history, bookmarks, smart sort (storage root by name, folders by time), wildcard / regex search with in-file replace, thumbnails, batch rename, compare, hex editor, chmod, symlinks, split / join, duplicate & similar-media finder, disk usage, properties for multiple files.
- **Archives**: ZIP browse / edit in place, 7z (incl. encrypted file names), tar.
- **Viewers**: images, video (folder playlist with auto-next, resume, decoder modes), music with background playback, PDF, Word, PowerPoint, Excel, EPUB / TXT novel reader, HTML, Markdown, SQLite.
- **APK tools**: info, quick edit (name / package / version / SDK), clone, components, manifest editor, ARSC translation mode & resource table editor, RES obfuscation, AntiSplit, Apktool-style decompile / rebuild, Dex / Smali editor, jadx Java view, Dex compare, Toast injection, signing (V1–V3) and verification, zipalign.
- **MT Manager plugins** (.mtp v2 / v3): translation engines, editor quick actions / tool menu / floating menu, plugin settings, and a plugin store listing plugins their authors publish on GitHub.
- **Network**: SFTP / FTP / WebDAV / SMB client, browser access, FTP server, LocalSend-compatible transfer (not an official LocalSend product).
- **System**: installed apps, processes, terminal, Shizuku / Root elevated access (only after you authorise it).

See [CHANGELOG.md](CHANGELOG.md) (Chinese) for the full history.

## Thanks

OpenManager (uamo11), Material Files (Hai Zhang), REAndroid APKEditor / ARSCLib, smali / baksmali, jadx, apksig, AndroidX Media3, Miuix, OkHttp, and the other libraries listed in [NOTICE](NOTICE).
