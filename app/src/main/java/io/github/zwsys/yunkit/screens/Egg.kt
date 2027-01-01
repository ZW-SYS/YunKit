package io.github.zwsys.yunkit.screens

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.MainActivity
import io.github.zwsys.yunkit.net.Http
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.PrimaryButton
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.SecondaryButton
import io.github.zwsys.yunkit.ui.TopBar
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import org.json.JSONObject

/**
 * 彩蛋（三击侧边栏 / 关于页的云匣图标）：寻找失踪的孩子。
 * 信息实时读取自公益网站「宝贝回家寻子网」首页的最新登记（家寻宝贝 / 宝贝寻家），读不到时用开放数据
 * antiburn-missing-kids（同样来自宝贝回家）。云匣不打包、不保存、不修改任何寻亲信息，点开即原文登记页。
 */
class MissingChildrenScreen : Screen() {
    class Kid(val id: String, val name: String, val date: String, val category: String, val photo: String?, val url: String, val extra: String? = null)

    private var kids by mutableStateOf<List<Kid>?>(null)
    private var err by mutableStateOf<String?>(null)
    private var source by mutableStateOf("")

    companion object {
        const val SITE = "https://baobeihuijia.com/bbhj/"
        private val photos = LruCache<String, ImageBitmap>(80)

        fun parseHome(html: String): List<Kid> {
            val out = ArrayList<Kid>()
            val blocks = html.split("person-image").drop(1)
            for (b0 in blocks) {
                val b = b0.take(1500)
                val href = Regex("href=\"(/bbhj/contents/(\\d+)/\\d+\\.html)\"").find(b) ?: continue
                if (href.groupValues[2] != "3" && href.groupValues[2] != "4") continue   // 家寻宝贝 / 宝贝寻家 only
                val img = Regex("<img[^>]*src=\"([^\"]+)\"").find(b)?.groupValues?.get(1)
                val title = Regex("\\[(\\d+)\\]([^<]*)</a>").find(b)
                val date = Regex("注册日期：([0-9-]+)").find(b)?.groupValues?.get(1) ?: ""
                val cat = Regex("badge[^>]*>([^<]+)<").find(b)?.groupValues?.get(1)?.trim()
                    ?: if (href.groupValues[2] == "3") "家寻宝贝" else "宝贝寻家"
                out += Kid(title?.groupValues?.get(1) ?: "", title?.groupValues?.get(2)?.trim()?.ifEmpty { "（未留姓名）" } ?: "（未留姓名）",
                    date, cat, img?.let { if (it.startsWith("http")) it else "https://baobeihuijia.com$it" },
                    "https://baobeihuijia.com" + href.groupValues[1])
            }
            return out.distinctBy { it.url }
        }

        fun parseJson(t: String): List<Kid> {
            val j = JSONObject(t)
            val out = ArrayList<Kid>()
            for (k in j.keys()) {
                if (!k.startsWith("items") && k != "kids") continue
                val a = j.optJSONArray(k) ?: continue
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    val place = o.optString("lost_place").replace(",undefined", "").replace(",", " ")
                    out += Kid(o.optString("id"), o.optString("name").ifBlank { "（未留姓名）" }, o.optString("lost_time").ifBlank { o.optString("reg_date") },
                        o.optString("category", "寻亲"), o.optString("photo").ifBlank { null }, o.optString("url"),
                        listOf(o.optString("gender"), place).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null })
                }
            }
            return out.distinctBy { it.url }
        }
    }

    private suspend fun load() {
        err = null
        try {
            val r = io {
                try { parseHome(Http.get(SITE)).takeIf { it.isNotEmpty() }?.let { it to "宝贝回家寻子网 · 最新登记" } } catch (_: Throwable) { null }
                    ?: parseJson(Http.getAny(
                        "https://cdn.jsdelivr.net/gh/wumisc/antiburn-missing-kids@main/kids.json",
                        "https://raw.githubusercontent.com/wumisc/antiburn-missing-kids/main/kids.json")) to "宝贝回家寻子网（开放数据镜像）"
            }
            kids = r.first; source = r.second
        } catch (t: Throwable) { err = "暂时连不上寻亲网站（${Ui.errText(t)}）。可以直接打开宝贝回家网站查看。" }
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { load() }
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            TopBar("寻找回家的孩子", "愿每一个孩子都能回家")
            LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(span = { GridItemSpan(3) }) { Intro() }
                val l = kids
                when {
                    err != null -> item(span = { GridItemSpan(3) }) { Text(err!!, fontSize = 13.sp, color = C.Text2, modifier = Modifier.padding(vertical = 20.dp)) }
                    l == null -> item(span = { GridItemSpan(3) }) { io.github.zwsys.yunkit.ui.Loading("正在读取最新寻亲登记…") }
                    else -> items(l, key = { it.url }) { k -> KidTile(k) }
                }
                item(span = { GridItemSpan(3) }) { Footer() }
            }
        }
    }

    @Composable
    private fun Intro() {
        Column(Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(18.dp)).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Heart, null, tint = Color(0xFFE03131), modifier = Modifier.size(22.dp))
                Spacer(Modifier.size(8.dp))
                Text("他们在等一个回家的机会", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.Text)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "每一张照片背后，都有一个等了很多年的家。\n\n" +
                "这些孩子，有的走失在放学的路上，有的还在襁褓里就离开了爸爸妈妈。岁月改变了他们的模样，却没能让家人停下寻找的脚步——很多父母找了十年、二十年，走遍了大半个中国。\n\n" +
                "如果你觉得哪一张脸似曾相识，哪怕只有一点点，请点开看看他的详细信息，把线索告诉警方或宝贝回家志愿者。多看一眼、多转发一次，也许就是一个家庭团圆的开始。\n\n" +
                "云匣的宗旨是「为人民服务」。愿天下无拐，愿每一个孩子都能回家。",
                fontSize = 14.sp, lineHeight = 22.sp, color = C.Text2)
            if (source.isNotEmpty()) Text("信息来源：$source（公益、免费）。点开照片即原文登记页，云匣不保存、不修改任何寻亲信息。",
                fontSize = 11.sp, color = C.Text3, modifier = Modifier.padding(top = 10.dp))
        }
    }

    @Composable
    private fun KidTile(k: Kid) {
        var bmp by remember(k.photo) { mutableStateOf(k.photo?.let { photos.get(it) }) }
        LaunchedEffect(k.photo) {
            val p = k.photo ?: return@LaunchedEffect
            if (bmp == null) bmp = io {
                try {
                    val bytes = Http.client.newCall(okhttp3.Request.Builder().url(p).header("User-Agent", Http.UA).build()).execute().use { it.body!!.bytes() }
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                    var s = 1; while (o.outWidth / (s * 2) >= 240) s *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()?.also { photos.put(p, it) }
                } catch (_: Throwable) { null }
            }
        }
        Column(Modifier.clip(RoundedCornerShape(12.dp)).background(C.Card).clickable { MainActivity.openUrl(k.url) }) {
            Box(Modifier.fillMaxWidth().aspectRatio(0.8f).background(C.Fill), contentAlignment = Alignment.Center) {
                val b = bmp
                if (b != null) Image(b, k.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Ic.Image, null, tint = C.Text3, modifier = Modifier.size(28.dp))
            }
            Column(Modifier.padding(horizontal = 6.dp, vertical = 6.dp)) {
                Text(k.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(k.category + if (k.date.isNotEmpty()) " · ${k.date}" else "", fontSize = 10.sp, color = C.Text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                k.extra?.let { Text(it, fontSize = 10.sp, color = C.Text3, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }

    @Composable
    private fun Footer() {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp).background(C.Card, RoundedCornerShape(18.dp)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("发现线索，请第一时间报警", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.Text)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("拨打 110", Modifier.weight(1f)) { MainActivity.dial("110") }
                SecondaryButton("宝贝回家热线", Modifier.weight(1f)) { MainActivity.dial("0435-3338090") }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("宝贝回家网站", Modifier.weight(1f)) { MainActivity.openUrl(SITE) }
                SecondaryButton("全国救助寻亲网", Modifier.weight(1f)) { MainActivity.openUrl("https://www.mca.gov.cn/lljz/") }
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("公安部儿童失踪信息紧急发布平台", Modifier.fillMaxWidth()) { MainActivity.openUrl("https://app.cctv.com/special/cbox/childrenlist/index.html") }
            Text("宝贝回家的所有寻亲帮助都是免费的，任何收费的都可能是骗局。", fontSize = 11.sp, color = C.Text3, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp))
        }
    }
}
