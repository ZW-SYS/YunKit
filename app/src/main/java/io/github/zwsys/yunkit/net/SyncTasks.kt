package io.github.zwsys.yunkit.net

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.fs.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 定时同步（1.5.0，来自 Round Sync / FolderSync）：把一个本地文件夹按时间表同步到 网盘 / SMB / WebDAV / SFTP / 另一个本地文件夹。
 * 引擎是内置的 rclone；调度用 WorkManager（系统允许的时候跑，省电，重启手机后也会继续）。
 */
object SyncTasks {
    /** target: "remote:<rclone remote>:<path>" · "conn:<YunKit connection id>:<path>" · "local:<path>" */
    data class Task(val id: String, val name: String, val src: String, val target: String, val mode: String, val hours: Int,
                    val wifiOnly: Boolean, val chargingOnly: Boolean, val enabled: Boolean = true,
                    val lastRun: Long = 0, val lastOk: Boolean = true, val lastMsg: String = "", val resynced: Boolean = false) {
        fun json() = JSONObject().put("id", id).put("name", name).put("src", src).put("target", target).put("mode", mode).put("hours", hours)
            .put("wifi", wifiOnly).put("charging", chargingOnly).put("enabled", enabled).put("lastRun", lastRun).put("lastOk", lastOk).put("lastMsg", lastMsg).put("resynced", resynced)
        val targetLabel: String get() = when {
            target.startsWith("remote:") -> "网盘 " + target.removePrefix("remote:")
            target.startsWith("conn:") -> { val id = target.removePrefix("conn:").substringBefore(':'); (Conn.all.firstOrNull { it.id == id }?.title ?: "已删除的连接") + " " + target.removePrefix("conn:").substringAfter(':') }
            else -> target.removePrefix("local:")
        }
        companion object {
            fun from(o: JSONObject) = Task(o.getString("id"), o.optString("name"), o.getString("src"), o.getString("target"), o.optString("mode", "copy"), o.optInt("hours", 24),
                o.optBoolean("wifi", true), o.optBoolean("charging"), o.optBoolean("enabled", true), o.optLong("lastRun"), o.optBoolean("lastOk", true), o.optString("lastMsg"), o.optBoolean("resynced"))
        }
    }

    val MODES = listOf("copy" to "只上传新增和改过的（不删除）", "sync" to "镜像（目标和本地完全一样，目标多出的会删掉）", "bisync" to "双向同步（两边的改动互相同步）")

    var all: List<Task>
        get() = try { JSONArray(Prefs.getString("sync.tasks") ?: "[]").let { a -> (0 until a.length()).map { Task.from(a.getJSONObject(it)) } } } catch (_: Exception) { emptyList() }
        set(v) = Prefs.putString("sync.tasks", JSONArray().apply { v.forEach { put(it.json()) } }.toString())

    fun save(t: Task) { all = all.filter { it.id != t.id } + t; schedule(t) }
    fun remove(t: Task) { all = all.filter { it.id != t.id }; WorkManager.getInstance(YunKitApp.app).cancelUniqueWork("sync-" + t.id) }

    fun schedule(t: Task) {
        val wm = WorkManager.getInstance(YunKitApp.app)
        if (!t.enabled) { wm.cancelUniqueWork("sync-" + t.id); return }
        val c = Constraints.Builder().setRequiredNetworkType(if (t.target.startsWith("local:")) NetworkType.NOT_REQUIRED else if (t.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(t.chargingOnly).build()
        val req = PeriodicWorkRequestBuilder<Worker>(t.hours.coerceAtLeast(1).toLong(), TimeUnit.HOURS).setConstraints(c).setInputData(workDataOf("id" to t.id)).build()
        wm.enqueueUniquePeriodicWork("sync-" + t.id, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun runNow(t: Task) {
        WorkManager.getInstance(YunKitApp.app).enqueue(OneTimeWorkRequestBuilder<Worker>().setInputData(workDataOf("id" to t.id)).build())
    }

    private fun targetSpec(t: Task): String = when {
        t.target.startsWith("remote:") -> t.target.removePrefix("remote:")
        t.target.startsWith("conn:") -> {
            val rest = t.target.removePrefix("conn:"); val id = rest.substringBefore(':'); val path = rest.substringAfter(':', "")
            val c = Conn.all.firstOrNull { it.id == id } ?: throw java.io.IOException("连接已被删除")
            Rclone.specFor(c.copy(path = if (path.isNotEmpty()) path else c.path))
        }
        else -> t.target.removePrefix("local:")
    }

    /** Runs one task synchronously; returns (ok, message). */
    fun execute(t: Task): Pair<Boolean, String> {
        val dst = targetSpec(t)
        val args = mutableListOf(t.mode, t.src, dst, "--stats-one-line", "-v", "--stats", "0", "--exclude", ".YunKitTrash/**", "--exclude", ".YunKitVault/**")
        if (t.mode == "bisync" && !t.resynced) args += "--resync"
        if (t.mode == "bisync") args += listOf("--resilient", "--recover")
        val r = Rclone.run(*args.toTypedArray(), timeoutSec = 6 * 3600)
        val summary = r.err.lines().filter { it.contains("Transferred:") || it.contains("ERROR") || it.contains("Errors:") }.takeLast(3).joinToString(" · ")
            .ifEmpty { r.err.lines().lastOrNull { it.isNotBlank() } ?: "" }
        return (r.code == 0) to summary.take(300)
    }

    class Worker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
        override suspend fun doWork(): Result {
            val id = inputData.getString("id") ?: return Result.failure()
            val t = all.firstOrNull { it.id == id } ?: return Result.failure()
            val (ok, msg) = try { execute(t) } catch (e: Throwable) { false to (e.message ?: e.javaClass.simpleName) }
            all = all.map { if (it.id == id) it.copy(lastRun = System.currentTimeMillis(), lastOk = ok, lastMsg = msg, resynced = it.resynced || (ok && it.mode == "bisync")) else it }
            return if (ok) Result.success() else Result.retry()
        }
    }
}
