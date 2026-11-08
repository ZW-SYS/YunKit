package io.github.zwsys.yunkit

import android.app.Application

class YunKitApp : Application() {
    override fun onCreate() { super.onCreate(); app = this }
    companion object { lateinit var app: YunKitApp; private set }
}
