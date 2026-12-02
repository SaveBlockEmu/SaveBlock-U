package dev.dfd.fractal.agent

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/**
 * 命令通道的公共部分（说明见 docs/saveblock/AGENT_CONTROL.md）。
 *
 * 每条命令是一个地址 content://<authority>/<命令>?<参数>，电脑上用 `adb shell content read --uri ...` 调用：
 * [openFile] 执行命令，把结果写进一个管道交给 adb 打印出来。只接受 adb shell 和 root 的调用。
 */
abstract class AgentProvider : ContentProvider() {
    /** 命令的结果：JSON，或者原样输出的数据（截图）。 */
    sealed interface Reply {
        class Json(val json: JSONObject) : Reply
        class Data(val bytes: ByteArray) : Reply
    }

    /** 命令照规则完成。 */
    protected fun ok(fill: JSONObject.() -> Unit = {}) = Reply.Json(JSONObject().put("ok", true).apply(fill))

    /** 命令照规则被拒绝，[error] 说明原因。程序本身出错不走这里，直接抛出异常。 */
    protected fun refused(error: String) = Reply.Json(JSONObject().put("ok", false).put("error", error))

    protected abstract fun handle(command: String, uri: Uri): Reply

    protected fun Uri.intParam(name: String): Int =
        requireNotNull(getQueryParameter(name)) { "parameter $name is missing" }.toInt()

    /** `content write` 传进来的文件放在这里，之后的命令用 upload=<名字> 引用它。 */
    protected val uploadDir: File get() = File(requireNotNull(context).cacheDir, "agent-uploads")

    /** 参数 upload 指向的、之前传进来的文件。 */
    protected fun Uri.uploadedFile(): File {
        val file = File(uploadDir, requireNotNull(getQueryParameter("upload")) { "parameter upload is missing" })
        // content write 一返回，下一条命令就可能到了，而接收的线程也许还在写：等它写完改名
        val deadline = SystemClock.uptimeMillis() + UPLOAD_WAIT_MS
        while (!file.isFile && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(UPLOAD_POLL_MS)
        require(file.isFile) { "nothing was uploaded as ${file.name}" }
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val caller = Binder.getCallingUid()
        if (caller != SHELL_UID && caller != ROOT_UID) throw SecurityException("the agent channel only takes calls from adb shell, not uid $caller")
        val command = requireNotNull(uri.lastPathSegment) { "no command in $uri" }
        if (mode == "w") return receiveUpload(command, uri)
        require(mode == "r") { "unsupported mode $mode" }
        val bytes = when (val reply = handle(command, uri)) {
            is Reply.Json -> (reply.json.toString() + "\n").toByteArray()
            is Reply.Data -> reply.bytes
        }
        val (read, write) = ParcelFileDescriptor.createPipe()
        // 管道容量有限，大于它的结果（截图）要边写边被 adb 读走，所以在另一个线程里写
        thread(name = "agent-reply") {
            ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(bytes) }
        }
        return read
    }

    /**
     * `adb shell content write --uri content://<authority>/upload?name=<名字> < 文件`：把文件存进 [uploadDir]。
     * content write 不打印结果，传完以后由引用它的命令检查。
     */
    private fun receiveUpload(command: String, uri: Uri): ParcelFileDescriptor {
        require(command == "upload") { "only upload takes content write, not $command" }
        val name = requireNotNull(uri.getQueryParameter("name")) { "parameter name is missing" }
        require(UPLOAD_NAME.matches(name)) { "upload name $name may only use letters, digits, . _ -" }
        uploadDir.mkdirs()
        val target = File(uploadDir, name)
        target.delete()
        val partial = File(uploadDir, "$name.part")
        val (read, write) = ParcelFileDescriptor.createPipe()
        thread(name = "agent-upload") {
            ParcelFileDescriptor.AutoCloseInputStream(read).use { input -> partial.outputStream().use { input.copyTo(it) } }
            check(partial.renameTo(target)) { "could not move the upload to $target" }
        }
        return write
    }

    override fun onCreate() = true

    override fun getType(uri: Uri): String? = null

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor =
        throw UnsupportedOperationException("use content read")

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException("use content read")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int =
        throw UnsupportedOperationException("use content read")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int =
        throw UnsupportedOperationException("use content read")

    private companion object {
        const val ROOT_UID = 0
        const val SHELL_UID = 2000
        val UPLOAD_NAME = Regex("""[A-Za-z0-9._-]+""")
        const val UPLOAD_WAIT_MS = 30_000L
        const val UPLOAD_POLL_MS = 50L
    }
}
