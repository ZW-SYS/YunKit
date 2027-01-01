package io.github.zwsys.yunkit

import android.app.Application

class YunKitApp : Application() {
    override fun onCreate() {
        super.onCreate(); app = this
        try { io.github.zwsys.yunkit.ui.L.init() } catch (_: Throwable) {}
        io.github.zwsys.yunkit.apk.ApkEdit.XmlParsers.factory = { android.util.Xml.newPullParser() }
    }
    companion object { lateinit var app: YunKitApp; private set }
}
