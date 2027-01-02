package io.github.zwsys.yunkit.apps

import java.io.File
import java.util.zip.ZipFile

/**
 * 跟踪器与库扫描（1.5.0，思路来自 App Manager / LibChecker / Exodus）。
 * 读 APK 里每个 dex 的类名，按包名前缀匹配已知的广告 / 统计 / 推送 / 崩溃上报 SDK；
 * 再看 .so 和 assets 判断开发框架和加固。规则是云匣自己整理的，只看类名，不运行 App。
 */
object Trackers {
    enum class Cat(val label: String) { Ads("广告"), Analytics("统计分析"), Crash("崩溃上报"), Push("推送"), Social("登录 / 分享 / 支付"), Location("定位"), Other("其他跟踪") }
    class Sig(val name: String, val cat: Cat, val prefixes: List<String>)
    class Hit(val sig: Sig, val classes: Int, val sample: String)
    class Report(val trackers: List<Hit>, val frameworks: List<String>, val packers: List<String>, val nativeLibs: List<String>, val abis: List<String>, val classCount: Int)

    private fun s(name: String, cat: Cat, vararg p: String) = Sig(name, cat, p.toList())

    val SIGS = listOf(
        // ---- 广告
        s("Google AdMob", Cat.Ads, "com.google.android.gms.ads.", "com.google.ads."),
        s("Facebook Audience Network", Cat.Ads, "com.facebook.ads."),
        s("穿山甲（字节跳动）", Cat.Ads, "com.bytedance.sdk.openadsdk.", "com.pgl.sys.", "com.bytedance.pangle."),
        s("优量汇（腾讯广告）", Cat.Ads, "com.qq.e.", "com.tencent.gdt."),
        s("快手联盟", Cat.Ads, "com.kwad.", "com.kwai.ad."),
        s("百度联盟", Cat.Ads, "com.baidu.mobads.", "com.baidu.mobad."),
        s("Sigmob", Cat.Ads, "com.sigmob."),
        s("Mintegral", Cat.Ads, "com.mbridge.", "com.mintegral."),
        s("AppLovin", Cat.Ads, "com.applovin."),
        s("Unity Ads", Cat.Ads, "com.unity3d.ads.", "com.unity3d.services."),
        s("ironSource", Cat.Ads, "com.ironsource."),
        s("Vungle / Liftoff", Cat.Ads, "com.vungle."),
        s("Chartboost", Cat.Ads, "com.chartboost."),
        s("InMobi", Cat.Ads, "com.inmobi."),
        s("Tapjoy", Cat.Ads, "com.tapjoy."),
        s("Start.io", Cat.Ads, "com.startapp."),
        s("Yandex Ads", Cat.Ads, "com.yandex.mobile.ads."),
        s("小米广告", Cat.Ads, "com.miui.zeus.", "com.xiaomi.ad."),
        s("华为广告", Cat.Ads, "com.huawei.hms.ads."),
        s("OPPO 广告", Cat.Ads, "com.heytap.msp.mobad.", "com.opos."),
        s("vivo 广告", Cat.Ads, "com.vivo.mobilead.", "com.vivo.ad."),
        s("倍孜 / 章鱼 / 聚合广告", Cat.Ads, "com.beizi.", "com.octopus.ad.", "com.windmill.", "com.anythink.", "com.tradplus."),
        // ---- 统计分析
        s("Google Firebase Analytics", Cat.Analytics, "com.google.firebase.analytics.", "com.google.android.gms.measurement."),
        s("Google Analytics", Cat.Analytics, "com.google.android.gms.analytics.", "com.google.analytics."),
        s("友盟（Umeng）", Cat.Analytics, "com.umeng."),
        s("百度统计", Cat.Analytics, "com.baidu.mobstat."),
        s("腾讯移动分析 MTA", Cat.Analytics, "com.tencent.stat.", "com.tencent.wxop.stat."),
        s("TalkingData", Cat.Analytics, "com.tendcloud.", "com.talkingdata."),
        s("GrowingIO", Cat.Analytics, "com.growingio."),
        s("神策数据", Cat.Analytics, "com.sensorsdata."),
        s("听云", Cat.Analytics, "com.networkbench."),
        s("热云 / 诸葛 / 易观", Cat.Analytics, "com.reyun.", "com.zhuge.", "com.analysys."),
        s("字节火山引擎 / AppLog", Cat.Analytics, "com.bytedance.applog.", "com.ss.android.common.applog."),
        s("AppsFlyer", Cat.Analytics, "com.appsflyer."),
        s("Adjust", Cat.Analytics, "com.adjust.sdk."),
        s("Branch", Cat.Analytics, "io.branch."),
        s("Mixpanel", Cat.Analytics, "com.mixpanel."),
        s("Amplitude", Cat.Analytics, "com.amplitude."),
        s("Flurry", Cat.Analytics, "com.flurry."),
        s("Segment", Cat.Analytics, "com.segment.analytics."),
        s("Yandex AppMetrica", Cat.Analytics, "com.yandex.metrica.", "io.appmetrica."),
        s("Facebook Analytics", Cat.Analytics, "com.facebook.appevents."),
        s("Microsoft App Center", Cat.Analytics, "com.microsoft.appcenter."),
        s("New Relic", Cat.Analytics, "com.newrelic."),
        s("Braze", Cat.Analytics, "com.braze.", "com.appboy."),
        s("Kochava", Cat.Analytics, "com.kochava."),
        // ---- 崩溃上报
        s("Firebase Crashlytics", Cat.Crash, "com.google.firebase.crashlytics.", "com.crashlytics."),
        s("腾讯 Bugly", Cat.Crash, "com.tencent.bugly."),
        s("Sentry", Cat.Crash, "io.sentry."),
        s("Bugsnag", Cat.Crash, "com.bugsnag."),
        s("Instabug", Cat.Crash, "com.instabug."),
        s("ACRA", Cat.Crash, "org.acra."),
        // ---- 推送
        s("Firebase Cloud Messaging", Cat.Push, "com.google.firebase.messaging."),
        s("极光推送", Cat.Push, "cn.jpush.", "cn.jiguang."),
        s("个推", Cat.Push, "com.igexin.", "com.getui."),
        s("小米推送", Cat.Push, "com.xiaomi.mipush."),
        s("华为推送", Cat.Push, "com.huawei.hms.push."),
        s("OPPO 推送", Cat.Push, "com.heytap.msp.push.", "com.coloros.mcssdk."),
        s("vivo 推送", Cat.Push, "com.vivo.push."),
        s("魅族推送", Cat.Push, "com.meizu.cloud.pushsdk."),
        s("阿里云推送", Cat.Push, "com.alibaba.sdk.android.push."),
        s("腾讯信鸽 TPNS", Cat.Push, "com.tencent.android.tpush."),
        s("OneSignal", Cat.Push, "com.onesignal."),
        // ---- 登录 / 分享 / 支付
        s("微信 SDK", Cat.Social, "com.tencent.mm.opensdk."),
        s("QQ 互联", Cat.Social, "com.tencent.connect.", "com.tencent.tauth."),
        s("微博 SDK", Cat.Social, "com.sina.weibo.sdk."),
        s("支付宝 SDK", Cat.Social, "com.alipay.sdk.", "com.alipay.android."),
        s("Facebook Login", Cat.Social, "com.facebook.login.", "com.facebook.share."),
        s("ShareSDK（MobTech）", Cat.Social, "cn.sharesdk.", "com.mob."),
        s("友盟分享", Cat.Social, "com.umeng.socialize."),
        s("中国移动 / 联通 / 电信一键登录", Cat.Social, "com.cmic.sso.", "com.cmic.gen.", "com.unicom.xiaowo.", "cn.com.chinatelecom."),
        // ---- 定位
        s("高德定位", Cat.Location, "com.amap.api.location."),
        s("百度定位", Cat.Location, "com.baidu.location."),
        s("腾讯定位", Cat.Location, "com.tencent.map.geolocation."),
        // ---- 其他
        s("数美设备指纹", Cat.Other, "com.ishumei."),
        s("同盾", Cat.Other, "cn.tongdun."),
        s("移动安全联盟 OAID", Cat.Other, "com.bun.miitmdid.", "com.bun.supplier."),
    )

    private val FRAMEWORKS = listOf(
        "Flutter" to listOf("libflutter.so", "libapp.so"), "React Native" to listOf("libreactnativejni.so", "libhermes.so", "libjsc.so"),
        "Unity" to listOf("libunity.so", "libil2cpp.so"), "Xamarin / .NET" to listOf("libmonodroid.so", "libmonosgen-2.0.so"),
        "Cocos" to listOf("libcocos2djs.so", "libcocos2dcpp.so", "libcocos.so"), "Unreal Engine" to listOf("libUE4.so", "libUnreal.so"),
        "Godot" to listOf("libgodot_android.so"), "Qt" to listOf("libQt5Core_arm64-v8a.so", "libQt6Core_arm64-v8a.so"),
        "TensorFlow Lite" to listOf("libtensorflowlite_jni.so"), "ijkplayer" to listOf("libijkplayer.so"), "腾讯 X5 / TBS" to listOf("libmttwebview.so"),
        "腾讯云播放器" to listOf("libliteavsdk.so", "libtxffmpeg.so"), "FFmpeg" to listOf("libavcodec.so", "libffmpeg.so"),
        "Weex" to listOf("libweexcore.so"),
    )
    private val PACKERS = listOf(
        "360 加固" to listOf("libjiagu.so", "libjiagu_a64.so", "libprotectClass.so"), "腾讯乐固" to listOf("libshell.so", "libshella", "libtup.so", "liblegudb.so"),
        "梆梆加固" to listOf("libsecexe.so", "libsecmain.so", "libDexHelper.so"), "爱加密" to listOf("libexec.so", "libexecmain.so", "ijiami.dat"),
        "百度加固" to listOf("libbaiduprotect.so"), "阿里聚安全" to listOf("libmobisec.so", "libsgmain.so"), "网易易盾" to listOf("libnesec.so"),
        "顶象" to listOf("libx3g.so"), "娜迦" to listOf("libchaosvmp.so", "libddog.so"), "几维安全" to listOf("libkwscmm.so"),
        "APKProtect" to listOf("libAPKProtect.so"), "DexGuard" to listOf("libdexguard.so"),
    )

    fun scan(apks: List<File>, progress: (String) -> Unit = {}): Report {
        val counts = HashMap<Sig, Int>(); val samples = HashMap<Sig, String>()
        val libs = sortedSetOf<String>(); val abis = sortedSetOf<String>(); val assets = HashSet<String>()
        var classCount = 0
        var kotlin = false; var compose = false
        for (apk in apks) ZipFile(apk).use { z ->
            for (e in z.entries()) {
                val n = e.name
                if (n.startsWith("lib/") && n.endsWith(".so")) { libs += n.substringAfterLast('/'); abis += n.split('/').getOrElse(1) { "" } }
                if (n.startsWith("assets/")) assets += n
                if (n.startsWith("kotlin/")) kotlin = true
                if (n.matches(Regex("classes\\d*\\.dex"))) {
                    progress("${apk.name} · $n")
                    val bytes = z.getInputStream(e).use { it.readBytes() }
                    val dex = com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile(com.android.tools.smali.dexlib2.Opcodes.getDefault(), bytes)
                    for (c in dex.classes) {
                        classCount++
                        val t = c.type // Lcom/foo/Bar;
                        if (t.length < 3) continue
                        val cn = t.substring(1, t.length - 1).replace('/', '.')
                        if (!compose && cn.startsWith("androidx.compose.")) compose = true
                        for (sig in SIGS) if (sig.prefixes.any { cn.startsWith(it) }) { counts[sig] = (counts[sig] ?: 0) + 1; samples.putIfAbsent(sig, cn); break }
                    }
                }
            }
        }
        val fw = FRAMEWORKS.filter { (_, l) -> l.any { it in libs } }.map { it.first }.toMutableList()
        if (assets.any { it.startsWith("assets/www/cordova") }) fw += "Cordova / Ionic"
        if (assets.any { it.startsWith("assets/apps/__UNI__") || it.startsWith("assets/data/dcloud") }) fw += "uni-app（DCloud）"
        if (assets.any { it.startsWith("assets/flutter_assets/") } && "Flutter" !in fw) fw += "Flutter"
        if (compose) fw += "Jetpack Compose"
        if (kotlin) fw += "Kotlin"
        val pk = PACKERS.filter { (_, l) -> l.any { p -> libs.any { it.startsWith(p.removeSuffix(".so")) && (p.endsWith(".so").not() || it == p) } || assets.any { a -> a.endsWith("/$p") } } }.map { it.first }
        return Report(counts.map { (k, v) -> Hit(k, v, samples[k] ?: "") }.sortedWith(compareBy<Hit> { it.sig.cat.ordinal }.thenByDescending { it.classes }),
            fw, pk, libs.toList(), abis.toList(), classCount)
    }
}
