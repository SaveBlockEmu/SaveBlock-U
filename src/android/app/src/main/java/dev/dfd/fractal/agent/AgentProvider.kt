package dev.dfd.fractal.agent

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.OsConstants
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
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

    /**
     * 电脑用 `adb push` 把文件放进这里（/sdcard/Android/data/<包名>/files/agent-uploads/），命令用 upload=<文件名> 引用。
     * adb shell 能写这个目录，应用能读自己的外部文件目录；传文件时不需要应用的进程开着。
     */
    private val uploadDir: File get() = requireNotNull(requireNotNull(context).getExternalFilesDir(UPLOAD_DIR))

    /** 参数 upload 指向的、电脑传进来的文件。 */
    protected fun Uri.uploadedFile(): File {
        val name = requireNotNull(getQueryParameter("upload")) { "parameter upload is missing" }
        require(UPLOAD_NAME.matches(name)) { "upload name $name may only use letters, digits, . _ -" }
        val file = File(uploadDir, name)
        require(file.isFile) { "nothing was uploaded as $name" }
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val caller = Binder.getCallingUid()
        if (caller != SHELL_UID && caller != ROOT_UID) throw SecurityException("the agent channel only takes calls from adb shell, not uid $caller")
        val command = requireNotNull(uri.lastPathSegment) { "no command in $uri" }
        require(mode == "r") { "unsupported mode $mode" }
        awaitAppStartup()
        val bytes = when (val reply = handle(command, uri)) {
            is Reply.Json -> (reply.json.toString() + "\n").toByteArray()
            is Reply.Data -> reply.bytes
        }
        val (read, write) = ParcelFileDescriptor.createPipe()
        // 管道容量有限，大于它的结果（截图）要边写边被 adb 读走，所以在另一个线程里写
        thread(name = "agent-reply") {
            ParcelFileDescriptor.AutoCloseOutputStream(write).use { out ->
                try {
                    out.write(bytes)
                } catch (e: IOException) {
                    // adb 断线时读的一方已经关掉管道（EPIPE）：结果没人要了，丢掉，不能让游戏进程崩溃。
                    // 别的写入错误照样抛出
                    if ((e.cause as? ErrnoException)?.errno != OsConstants.EPIPE) throw e
                }
            }
        }
        return read
    }

    // 安卓先发布 provider，再执行 Application.onCreate（应用在那里初始化）。命令把进程拉起时，
    // 它会在 binder 线程上赶在初始化之前到达；主线程跑完启动代码才处理消息，等它处理一条空消息
    private fun awaitAppStartup() {
        val started = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post { started.countDown() }
        started.await()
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
        const val UPLOAD_DIR = "agent-uploads"
    }
}
