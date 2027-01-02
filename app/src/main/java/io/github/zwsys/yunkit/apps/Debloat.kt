package io.github.zwsys.yunkit.apps

/**
 * 预装应用卸载清单（1.5.0，思路来自 Universal Android Debloater / App Manager 的 Debloater）。
 * 云匣自己整理，只列常见的。卸载用 `pm uninstall -k --user 0`（只对当前用户卸载，系统分区里还在，随时能恢复；恢复出厂设置也会回来）。
 * 等级：0 推荐（去掉基本无影响）· 1 谨慎（会少一个功能）· 2 专家（可能影响系统功能）· 3 不要动（会出问题，只是告诉你它是什么）
 */
object Debloat {
    class Item(val pkg: String, val name: String, val brand: String, val level: Int, val note: String)
    val LEVELS = listOf("推荐", "谨慎", "专家", "不要动")

    private fun i(pkg: String, name: String, brand: String, level: Int, note: String) = Item(pkg, name, brand, level, note)

    val LIST = listOf(
        // ---- 小米 / 红米 / HyperOS
        i("com.miui.analytics", "小米统计分析", "小米", 0, "收集使用数据上报"),
        i("com.miui.msa.global", "MSA 广告服务", "小米", 0, "系统应用里的广告来源"),
        i("com.miui.systemAdSolution", "小米广告服务", "小米", 0, "开屏广告、推荐"),
        i("com.xiaomi.mipicks", "应用商店推荐（GetApps）", "小米", 1, "卸载后不能用小米应用商店"),
        i("com.miui.videoplayer", "小米视频", "小米", 1, "系统视频播放器"),
        i("com.miui.player", "小米音乐", "小米", 1, "系统音乐"),
        i("com.mi.health", "小米运动健康", "小米", 1, "手环 / 手表要用"),
        i("com.miui.yellowpage", "黄页", "小米", 0, "号码识别和生活服务"),
        i("com.miui.hybrid", "快应用服务框架", "小米", 1, "快应用、部分小程序"),
        i("com.miui.voiceassist", "小爱同学", "小米", 1, "语音助手"),
        i("com.miui.personalassistant", "智能助理（负一屏）", "小米", 1, "桌面左滑那一页"),
        i("com.xiaomi.gamecenter", "游戏中心", "小米", 0, ""),
        i("com.miui.newhome", "内容中心", "小米", 0, "资讯推荐"),
        i("com.miui.bugreport", "问题反馈", "小米", 0, ""),
        i("com.miui.cleanmaster", "垃圾清理", "小米", 2, "手机管家里的清理"),
        i("com.miui.securitycenter", "手机管家", "小米", 3, "权限管理靠它，卸了会出大问题"),
        i("com.android.thememanager", "主题", "小米", 2, "卸了换不了壁纸主题"),
        i("com.miui.home", "系统桌面", "小米", 3, "没有别的桌面时卸了会黑屏"),
        // ---- 华为 / 荣耀
        i("com.huawei.hifolder", "精品推荐文件夹", "华为", 0, "桌面推荐"),
        i("com.huawei.intelligent", "智慧助手（负一屏）", "华为", 1, ""),
        i("com.huawei.search", "智慧搜索", "华为", 1, ""),
        i("com.huawei.gameassistant", "游戏助手", "华为", 1, ""),
        i("com.huawei.hwireader", "华为阅读", "华为", 0, ""),
        i("com.huawei.himovie", "华为视频", "华为", 0, ""),
        i("com.huawei.music", "华为音乐", "华为", 1, ""),
        i("com.huawei.browser", "华为浏览器", "华为", 1, "装了别的浏览器再卸"),
        i("com.huawei.appmarket", "应用市场", "华为", 2, "会影响系统更新推送和 HMS 升级"),
        i("com.huawei.hwid", "HMS Core", "华为", 3, "华为账号、推送都靠它"),
        i("com.hihonor.search", "荣耀智慧搜索", "荣耀", 1, ""),
        i("com.hihonor.intelligent", "荣耀负一屏", "荣耀", 1, ""),
        // ---- OPPO / 一加 / realme（ColorOS）
        i("com.heytap.browser", "OPPO 浏览器", "OPPO", 1, ""),
        i("com.heytap.music", "OPPO 音乐", "OPPO", 1, ""),
        i("com.heytap.yoli", "OPPO 视频", "OPPO", 0, ""),
        i("com.heytap.reader", "OPPO 阅读", "OPPO", 0, ""),
        i("com.nearme.gamecenter", "游戏中心", "OPPO", 0, ""),
        i("com.coloros.assistantscreen", "负一屏", "OPPO", 1, ""),
        i("com.heytap.pictorial", "乐划锁屏（杂志锁屏）", "OPPO", 0, "锁屏广告图"),
        i("com.oppo.market", "软件商店", "OPPO", 2, ""),
        i("com.coloros.safecenter", "手机管家", "OPPO", 3, "权限管理靠它"),
        // ---- vivo / iQOO
        i("com.vivo.browser", "vivo 浏览器", "vivo", 1, ""),
        i("com.android.bbkmusic", "i 音乐", "vivo", 1, ""),
        i("com.vivo.game", "游戏中心", "vivo", 0, ""),
        i("com.vivo.hiboard", "负一屏", "vivo", 1, ""),
        i("com.vivo.magazine", "乐享锁屏", "vivo", 0, "锁屏广告图"),
        i("com.bbk.appstore", "应用商店", "vivo", 2, ""),
        i("com.iqoo.secure", "i 管家", "vivo", 3, "权限管理靠它"),
        // ---- 三星
        i("com.samsung.android.bixby.agent", "Bixby", "三星", 1, ""),
        i("com.samsung.android.app.spage", "Samsung Free / Bixby 主页", "三星", 0, ""),
        i("com.samsung.android.game.gamehome", "Game Launcher", "三星", 1, ""),
        i("com.sec.android.app.sbrowser", "三星浏览器", "三星", 1, ""),
        i("com.samsung.android.app.tips", "使用技巧", "三星", 0, ""),
        i("com.facebook.appmanager", "Facebook App Manager（预装）", "三星", 0, "Facebook 预装服务"),
        i("com.facebook.services", "Facebook Services（预装）", "三星", 0, ""),
        i("com.facebook.system", "Facebook App Installer（预装）", "三星", 0, ""),
        // ---- 谷歌 / 通用
        i("com.google.android.youtube", "YouTube", "谷歌", 1, ""),
        i("com.google.android.apps.youtube.music", "YouTube Music", "谷歌", 0, ""),
        i("com.google.android.videos", "Google TV", "谷歌", 0, ""),
        i("com.google.android.apps.tachyon", "Google Meet（Duo）", "谷歌", 0, ""),
        i("com.google.android.apps.podcasts", "Google 播客", "谷歌", 0, ""),
        i("com.google.android.feedback", "谷歌反馈", "谷歌", 0, ""),
        i("com.google.android.googlequicksearchbox", "Google 搜索", "谷歌", 2, "Google 助理和桌面搜索"),
        i("com.google.android.gms", "Google Play 服务", "谷歌", 3, "很多应用离不开它"),
        i("com.android.vending", "Google Play 商店", "谷歌", 2, ""),
        i("com.android.printspooler", "打印服务", "通用", 2, "卸了就不能打印了"),
        i("com.android.bips", "默认打印服务", "通用", 1, ""),
        i("com.android.wallpaper.livepicker", "动态壁纸选择器", "通用", 1, ""),
        i("com.android.egg", "彩蛋", "通用", 0, "设置里连点版本号那个"),
        i("com.android.dreams.basic", "屏保（基础）", "通用", 0, ""),
        i("com.android.stk", "SIM 卡工具包", "通用", 2, "部分运营商业务要用"),
        i("com.android.systemui", "系统界面", "通用", 3, "状态栏和导航，卸了开不了机"),
        i("com.android.phone", "电话服务", "通用", 3, "打不了电话"),
        i("com.android.settings", "设置", "通用", 3, ""),
        // ---- 运营商 / 第三方预装
        i("com.chinamobile.mcloud", "中国移动云盘（预装）", "运营商", 0, ""),
        i("com.sohu.inputmethod.sogou.xiaomi", "搜狗输入法小米版", "第三方", 1, "先装好别的输入法"),
        i("com.baidu.input_mi", "百度输入法小米版", "第三方", 1, "先装好别的输入法"),
        i("com.iflytek.inputmethod.miui", "讯飞输入法小米版", "第三方", 1, "先装好别的输入法"),
        i("com.duokan.phone.remotecontroller", "万能遥控", "小米", 0, ""),
        i("com.xiaomi.shop", "小米商城", "小米", 0, ""),
        i("com.mipay.wallet", "小米钱包", "小米", 1, "公交卡 / 门卡要用"),
        i("com.xiaomi.scanner", "扫一扫", "小米", 1, ""),
        i("com.autonavi.minimap", "高德地图（预装）", "第三方", 0, ""),
        i("com.ss.android.article.news", "今日头条（预装）", "第三方", 0, ""),
        i("com.ss.android.ugc.aweme", "抖音（预装）", "第三方", 0, ""),
        i("com.taobao.taobao", "淘宝（预装）", "第三方", 0, ""),
        i("com.jingdong.app.mall", "京东（预装）", "第三方", 0, ""),
        i("com.netease.cloudmusic", "网易云音乐（预装）", "第三方", 0, ""),
        i("com.qiyi.video", "爱奇艺（预装）", "第三方", 0, ""),
        i("com.zhihu.android", "知乎（预装）", "第三方", 0, ""),
    )
}
