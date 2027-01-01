package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.FileIcon
import io.github.zwsys.yunkit.ui.Line
import io.github.zwsys.yunkit.ui.ListRow
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.TopBar
import io.github.zwsys.yunkit.ui.io
import java.io.File

/** 磁盘分析: what takes the space in a folder, biggest first; tap a folder to go deeper. */
class DiskUsageScreen(private val start: File) : Screen() {
    class Entry(val f: File, val bytes: Long, val files: Int)
    private var dir by mutableStateOf(start)
    private var rows by mutableStateOf<List<Entry>?>(null)
    private var progress by mutableStateOf("")
    private val cache = HashMap<String, List<Entry>>()

    override fun onBack(): Boolean {
        if (dir.path == start.path) return false
        dir = dir.parentFile ?: return false; return true
    }

    @Composable
    override fun Content() {
        LaunchedEffect(dir) {
            rows = cache[dir.path]
            if (rows != null) return@LaunchedEffect
            val d = dir
            val r = io {
                (d.listFiles() ?: emptyArray()).map { f ->
                    progress = f.name
                    val (n, b) = FileOps.count(listOf(f))
                    Entry(f, b, n)
                }.sortedByDescending { it.bytes }
            }
            cache[d.path] = r
            if (d == dir) rows = r
        }
        val total = rows?.sumOf { it.bytes } ?: 0L
        val (used, all) = try { val st = android.os.StatFs(dir.path); val t = st.blockCountLong * st.blockSizeLong; (t - st.availableBlocksLong * st.blockSizeLong) to t } catch (_: Throwable) { 0L to 0L }
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            TopBar("磁盘分析", dir.path)
            Column(Modifier.fillMaxWidth().background(C.Card).padding(16.dp)) {
                Text("这个文件夹：${FileOps.size(total)}", fontSize = 16.sp, color = C.Text)
                if (all > 0) Text("所在分区已用 ${FileOps.size(used)} / ${FileOps.size(all)}，剩余 ${FileOps.size(all - used)}", fontSize = 12.sp, color = C.Text3)
            }
            Line()
            val r = rows
            if (r == null) Loading("正在统计… $progress") else LazyColumn(Modifier.fillMaxSize()) {
                items(r, key = { it.f.path }) { e ->
                    val frac = if (total > 0) e.bytes.toFloat() / total else 0f
                    Column {
                        ListRow(e.f.name, "${FileOps.size(e.bytes)} · ${"%.1f".format(frac * 100)}%" + if (e.f.isDirectory) " · ${e.files} 个文件" else "",
                            leading = { FileIcon(FileTypes.kind(e.f.name, e.f.isDirectory), e.f, 26.dp) },
                            onLongClick = { FileManagerScreen.locate(e.f) }) {
                            if (e.f.isDirectory) dir = e.f else Opener.open(e.f)
                        }
                        Box(Modifier.padding(start = 56.dp, end = 16.dp, bottom = 6.dp).fillMaxWidth().height(4.dp).background(C.Fill, RoundedCornerShape(2.dp))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(frac.coerceIn(0.005f, 1f)).background(C.Blue, RoundedCornerShape(2.dp)))
                        }
                    }
                }
            }
        }
    }
}
