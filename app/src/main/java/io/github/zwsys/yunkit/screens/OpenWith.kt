package io.github.zwsys.yunkit.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.fs.Kind
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.DialogButtons
import io.github.zwsys.yunkit.ui.FileIcons
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.MxDialog
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import java.io.File

/**
 * 「打开方式…」: every built-in viewer / editor as a grid (OpenManager-style), plus 其他应用.
 * Lets the user open any file with any tool regardless of its extension.
 */
object OpenWith {
    class Tool(val label: String, val icon: ImageVector, val color: Color, val run: () -> Unit)

    fun show(f: File, name: String = f.name, putBack: (suspend (File) -> Unit)? = null, browse: ((File) -> Unit)? = null) {
        val O = Opener
        val k = { kind: Kind -> FileIcons.color(kind) }
        val tools = listOf(
            Tool("文本编辑器", FileIcons.icon(Kind.Text), Color(0xFF3482FF)) { O.text(f, name, putBack) },
            Tool("小说阅读器", FileIcons.icon(Kind.Ebook), k(Kind.Ebook)) { O.reader(f, name, putBack) },
            Tool("压缩包查看", FileIcons.icon(Kind.Archive), k(Kind.Archive)) {
                if (browse != null && (FileTypes.isBrowsableArchive(name) || name.endsWith(".mtp", true) || name.endsWith(".jar", true) || name.endsWith(".zip", true))) browse(f)
                else if (io.github.zwsys.yunkit.fs.Archives.supported(name)) O.archive(f, name)
                else if (browse != null) browse(f) else Ui.toast("请在文件管理中打开")
            },
            Tool("图片查看器", FileIcons.icon(Kind.Image), k(Kind.Image)) { Nav.push(ImageScreen(f, name)) },
            Tool("十六进制编辑", Ic.Code, Color(0xFF646A73)) { Nav.push(HexScreen(f, name, putBack)) },
            Tool("音乐播放器", FileIcons.icon(Kind.Audio), k(Kind.Audio)) { Nav.push(AudioScreen(f, name)) },
            Tool("视频播放器", FileIcons.icon(Kind.Video), k(Kind.Video)) { Nav.push(VideoScreen(f, name)) },
            Tool("PDF 阅读", FileIcons.icon(Kind.Pdf), k(Kind.Pdf)) { Nav.push(PdfScreen(f, name)) },
            Tool("Word 阅读", FileIcons.icon(Kind.Doc), k(Kind.Doc)) { O.office(f, if (FileTypes.kind(name) == Kind.Doc) name else "$name.docx", putBack) },
            Tool("表格查看", FileIcons.icon(Kind.Sheet), k(Kind.Sheet)) { Nav.push(SheetScreen(f, name) { listOf(io.github.zwsys.yunkit.docs.Sheets.csv(TextIO.load(f).text)) }) },
            Tool("网页 / HTML", FileIcons.icon(Kind.Html), k(Kind.Html)) { Nav.push(HtmlScreen(name, f, onSource = { O.text(f, name, putBack) })) },
            Tool("Markdown", Ic.FileText, Color(0xFF0B7285)) {
                Ui.task("正在读取…") { val t = io { TextIO.load(f).text }; Nav.push(HtmlScreen.markdown(f, t) { O.text(f, name, putBack) }) }
            },
            Tool("XML 解码", Ic.FileCode, Color(0xFFE8590C)) { O.text(f, name, putBack) },
            Tool("DEX 编辑", FileIcons.icon(Kind.Dex), k(Kind.Dex)) { Nav.push(DexClassesScreen(f)) },
            Tool("ARSC 编辑", Ic.Grid, Color(0xFFF08C00)) { Nav.push(ArscEditScreen(f)) },
            Tool("APK 功能", FileIcons.icon(Kind.Apk), k(Kind.Apk)) { ApkActions.menu(f, browse) },
            Tool("APK 信息", Ic.Info, Color(0xFF2B8A3E)) { Nav.push(ApkInfoScreen(f)) },
            Tool("SQLite 数据库", Ic.List, Color(0xFF1864AB)) { Nav.push(SqliteScreen(f, name, putBack)) },
            Tool("脚本执行", Ic.Terminal, Color(0xFF212529)) { Nav.push(TerminalScreen(f.parentFile, runFirst = "sh " + io.github.zwsys.yunkit.priv.Elevated.q(f.path))) },
            Tool("MT 插件安装", Ic.Puzzle, Color(0xFF12B886)) { io.github.zwsys.yunkit.mtp.MtPluginsScreen.installFile(f) },
            Tool("解码器检测", Ic.Cpu, Color(0xFF5F3DC4)) { Nav.push(CodecCheckScreen(f)) },
            Tool("其他应用", Ic.Open, Color(0xFF868E96)) { io.github.zwsys.yunkit.MainActivity.openExternal(f) },
        )
        Ui.dialog.value = { Grid(name, tools) }
    }

    @Composable
    private fun Grid(title: String, tools: List<Tool>) {
        MxDialog("打开方式…", title) {
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxWidth().heightIn(max = 470.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(tools) { t ->
                    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable { Ui.dismiss(); t.run() }.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(44.dp).background(t.color, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                            Icon(t.icon, null, tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(t.label, fontSize = 11.sp, color = C.Text2, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 13.sp)
                    }
                }
            }
            DialogButtons(null)
        }
    }
}
