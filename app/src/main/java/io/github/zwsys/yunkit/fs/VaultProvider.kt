package io.github.zwsys.yunkit.fs

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException

/**
 * 把保险库挂进系统的文件选择器（「云匣保险库」）：别的应用选图片、附件时可以直接从保险库里拿，
 * 改完存回来也会重新加密。只有在云匣里解锁保险库之后才看得到内容，锁上后列表是空的。
 */
class VaultProvider : DocumentsProvider() {
    private val rootCols = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_FLAGS, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_ICON)
    private val docCols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS)

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: rootCols).apply {
        newRow().add(Root.COLUMN_ROOT_ID, "vault")
            .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_IS_CHILD)
            .add(Root.COLUMN_TITLE, "云匣保险库")
            .add(Root.COLUMN_SUMMARY, if (Vault.unlocked) "已解锁" else "已锁定 · 请先在云匣里解锁")
            .add(Root.COLUMN_DOCUMENT_ID, "/")
            .add(Root.COLUMN_ICON, io.github.zwsys.yunkit.R.mipmap.ic_launcher)
    }

    private fun folderOf(docId: String) = if (docId == "/") "/" else Vault.find(docId)?.takeIf { it.isDir }?.path ?: throw FileNotFoundException(docId)

    private fun mime(name: String) = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(FileTypes.ext(name)) ?: "application/octet-stream"

    private fun row(c: MatrixCursor, e: Vault.Entry) {
        c.newRow().add(Document.COLUMN_DOCUMENT_ID, e.id).add(Document.COLUMN_DISPLAY_NAME, e.name)
            .add(Document.COLUMN_MIME_TYPE, if (e.isDir) Document.MIME_TYPE_DIR else mime(e.name))
            .add(Document.COLUMN_SIZE, e.size).add(Document.COLUMN_LAST_MODIFIED, e.time)
            .add(Document.COLUMN_FLAGS, (if (e.isDir) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE) or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME)
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor = MatrixCursor(projection ?: docCols).also { c ->
        if (documentId == "/") c.newRow().add(Document.COLUMN_DOCUMENT_ID, "/").add(Document.COLUMN_DISPLAY_NAME, "云匣保险库")
            .add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR).add(Document.COLUMN_FLAGS, if (Vault.unlocked) Document.FLAG_DIR_SUPPORTS_CREATE else 0)
        else row(c, Vault.find(documentId) ?: throw FileNotFoundException(documentId))
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor =
        MatrixCursor(projection ?: docCols).also { c -> if (Vault.unlocked) Vault.list(folderOf(parentDocumentId)).forEach { row(c, it) } }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        if (parentDocumentId == "/") return true
        val p = Vault.find(parentDocumentId)?.path ?: return false
        val e = Vault.find(documentId) ?: return false
        return e.folder == p || e.folder.startsWith("$p/")
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val e = Vault.find(documentId) ?: throw FileNotFoundException(documentId)
        if (!Vault.unlocked) throw FileNotFoundException("保险库已锁定")
        if (mode.contains('w')) {
            // Write: the client writes a private temp file; when it closes we encrypt it back into the vault.
            val tmp = File(FileOps.cacheDir("vault-write"), documentId)
            if (mode.contains('t') || !mode.contains('r')) tmp.writeBytes(ByteArray(0)) else tmp.outputStream().use { Vault.export(e, it) }
            return ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.parseMode(mode), Handler(Looper.getMainLooper())) {
                Thread { try { tmp.inputStream().use { Vault.replace(documentId, it) } } catch (_: Throwable) {} finally { tmp.delete() } }.start()
            }
        }
        val pipe = ParcelFileDescriptor.createReliablePipe()
        Thread {
            val out = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
            try { out.use { Vault.export(e, it) } } catch (t: Throwable) { try { pipe[1].closeWithError(t.message ?: "error") } catch (_: Throwable) {} }
        }.start()
        return pipe[0]
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val folder = folderOf(parentDocumentId)
        return if (mimeType == Document.MIME_TYPE_DIR) Vault.mkdir(folder, displayName).id
        else Vault.add(folder, displayName, ByteArray(0).inputStream()).id
    }

    override fun deleteDocument(documentId: String) { Vault.find(documentId)?.let { Vault.delete(it) } }

    override fun renameDocument(documentId: String, displayName: String): String? { Vault.find(documentId)?.let { Vault.rename(it, displayName) }; return null }
}
