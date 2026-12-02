package dev.dfd.fractal.agent

import android.app.ActivityManager
import android.net.Uri
import android.os.Environment
import dev.dfd.fractal.BuildConfig
import dev.dfd.fractal.common.android.context.internalFolder
import dev.dfd.fractal.common.customdrivers.DriverCaches
import dev.dfd.fractal.common.customdrivers.DriverInstallResult
import dev.dfd.fractal.common.customdrivers.installDriverZip
import dev.dfd.fractal.common.customdrivers.parseInstalledDrivers
import dev.dfd.fractal.common.settings.AppSettings
import dev.dfd.fractal.common.settings.AppSettingsStore
import dev.dfd.fractal.emulation.AgentGameHost
import dev.dfd.fractal.graphicpacks.GraphicPacksDownloadStatus
import dev.dfd.fractal.graphicpacks.GraphicPacksDownloader
import dev.dfd.fractal.nativeinterface.NativeActiveSettings
import dev.dfd.fractal.nativeinterface.NativeGameTitles
import dev.dfd.fractal.nativeinterface.NativeGraphicPacks
import dev.dfd.fractal.nativeinterface.NativeSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 命令通道里管应用本身的那一半，在应用的主进程里运行。命令见 docs/saveblock/AGENT_CONTROL.md。 */
class AgentAppProvider : AgentProvider() {
    override fun handle(command: String, uri: Uri): Reply = when (command) {
        "status" -> ok {
            put("version", BuildConfig.VERSION_NAME)
            put("gameRunning", isGameRunning())
        }

        "log" -> {
            val lines = uri.getQueryParameter("lines")?.toInt() ?: 200
            val log = File(userData, "log.txt")
            if (!log.isFile) refused("there is no log.txt yet")
            else ok { put("lines", log.readLines().takeLast(lines).joinToString("\n")) }
        }

        "games" -> ok { put("games", games()) }
        "games-path-add" -> gamesPath(uri, add = true)
        "games-path-remove" -> gamesPath(uri, add = false)

        "settings" -> ok {
            put("app", JSONObject(appJson.encodeToString(AppSettings.serializer(), appSettings())))
            put("emulator", JSONObject().apply { for ((key, setting) in emulatorSettings) put(key, setting.getter.invoke(null)) })
        }

        "set" -> when (uri.getQueryParameter("scope")) {
            "app" -> setApp(param(uri, "json"))
            "emulator" -> setEmulator(param(uri, "key"), param(uri, "value"))
            else -> refused("scope must be app or emulator")
        }

        "setup" -> ok {
            val gui = appSettings().guiSettings
            put("onboardingCompleted", gui.onboardingCompleted)
            put("language", gui.language ?: JSONObject.NULL)
            put("gamesPaths", JSONArray(NativeSettings.getGamesPaths().toList()))
            put("keys", File(userData, "keys.txt").isFile)
            put("permissions", JSONArray().put(JSONObject().apply {
                // 只有把模拟器数据放到 Android/data 以外时才需要
                put("name", "MANAGE_EXTERNAL_STORAGE")
                put("granted", Environment.isExternalStorageManager())
                put("grant", "adb shell appops set --uid ${BuildConfig.APPLICATION_ID} MANAGE_EXTERNAL_STORAGE allow")
            }))
        }

        "setup-done" -> {
            runBlocking { AppSettingsStore.dataStore.updateData { it.copy(guiSettings = it.guiSettings.copy(onboardingCompleted = true)) } }
            ok()
        }

        "files" -> {
            val dir = dataFile(uri.getQueryParameter("path") ?: "")
            if (!dir.isDirectory) refused("${dir.path} is not a folder")
            else ok {
                put("files", JSONArray().apply {
                    dir.listFiles().orEmpty().sortedBy { it.name }.forEach {
                        put(JSONObject().put("name", it.name).put("folder", it.isDirectory).put("bytes", it.length()))
                    }
                })
            }
        }

        "file-export" -> {
            val file = dataFile(param(uri, "path"))
            if (!file.isFile) refused("${file.path} is not a file") else Reply.Data(file.readBytes())
        }

        "file-import" -> {
            val target = dataFile(param(uri, "path"))
            target.parentFile?.mkdirs()
            val upload = uri.uploadedFile()
            upload.copyTo(target, overwrite = true)
            upload.delete()
            ok { put("bytes", target.length()) }
        }

        "packs" -> ok { put("packs", packs()) }
        "pack" -> pack(uri.longParam("id"))
        "pack-set" -> {
            NativeGraphicPacks.setGraphicPackActive(uri.longParam("id"), param(uri, "active").toBooleanStrict())
            NativeSettings.saveSettings()
            pack(uri.longParam("id"))
        }

        "pack-preset" -> {
            val id = uri.longParam("id")
            // 没有分类的预设用空字符串表示
            val category = uri.getQueryParameter("category")?.takeIf { it.isNotEmpty() }
            val preset = NativeGraphicPacks.getGraphicPackPresets(id).firstOrNull { it.category == category }
            if (preset == null) refused("pack $id has no preset category $category")
            else {
                preset.activePreset = param(uri, "preset")
                NativeSettings.saveSettings()
                pack(id)
            }
        }

        "packs-download" -> {
            val status = runBlocking { GraphicPacksDownloader().download(requireNotNull(context).internalFolder()).last() }
            if (status == GraphicPacksDownloadStatus.ERROR) refused("the graphic pack download failed")
            else {
                NativeGraphicPacks.refreshGraphicPacks()
                ok { put("status", status.name) }
            }
        }

        "drivers" -> ok {
            put("selected", NativeSettings.getCustomDriverPath() ?: JSONObject.NULL)
            put("installed", JSONArray().apply {
                runBlocking { parseInstalledDrivers() }.forEach {
                    put(JSONObject().put("path", it.path).put("name", it.metadata.name).put("version", it.metadata.driverVersion))
                }
            })
        }

        "driver-install" -> {
            val upload = uri.uploadedFile()
            val result = runBlocking { upload.inputStream().use { installDriverZip(it) } }
            upload.delete()
            when (result) {
                is DriverInstallResult.Installed -> ok { put("path", result.driver.path) }
                is DriverInstallResult.AlreadyInstalled -> ok { put("path", result.driver.path).put("alreadyInstalled", true) }
                DriverInstallResult.Invalid -> refused("not a valid driver package for this device")
            }
        }

        "driver-select" -> {
            // 不带 path 就回到系统驱动
            val path = uri.getQueryParameter("path")
            runBlocking { DriverCaches.setGlobalDriver(path) }
            ok { put("selected", path ?: JSONObject.NULL) }
        }

        else -> refused("unknown command $command")
    }

    private val userData: File get() = File(NativeActiveSettings.getUserDataPath())

    /** 模拟器数据目录里的文件；路径不能跑到目录外面。 */
    private fun dataFile(relative: String): File {
        val root = userData.canonicalFile
        val file = File(root, relative).canonicalFile
        require(file == root || file.path.startsWith(root.path + File.separator)) { "$relative is outside the emulator data folder" }
        return file
    }

    private fun param(uri: Uri, name: String) = requireNotNull(uri.getQueryParameter(name)) { "parameter $name is missing" }

    private fun Uri.longParam(name: String) = param(this, name).toLong()

    private fun appSettings(): AppSettings = runBlocking { AppSettingsStore.dataStore.data.first() }

    /** 把 [json] 里的字段合并进应用设置；只写出的字段被改，没写的保持原样。 */
    private fun setApp(json: String): Reply {
        val current = appJson.encodeToJsonElement(AppSettings.serializer(), appSettings())
        val merged = merge(current, appJson.parseToJsonElement(json))
        val settings = appJson.decodeFromJsonElement(AppSettings.serializer(), merged)
        runBlocking { AppSettingsStore.dataStore.updateData { settings } }
        return ok()
    }

    private fun merge(base: JsonElement, patch: JsonElement): JsonElement =
        if (base is JsonObject && patch is JsonObject) {
            JsonObject(base + patch.mapValues { (key, value) -> base[key]?.let { merge(it, value) } ?: value })
        } else patch

    private fun setEmulator(key: String, value: String): Reply {
        val setting = emulatorSettings[key] ?: return refused("unknown emulator setting $key")
        val converted: Any = when (setting.setter.parameterTypes[0]) {
            Boolean::class.javaPrimitiveType -> value.toBooleanStrict()
            Int::class.javaPrimitiveType -> value.toInt()
            Float::class.javaPrimitiveType -> value.toFloat()
            else -> value
        }
        setting.setter.invoke(null, converted)
        NativeSettings.saveSettings()
        return ok { put(key, setting.getter.invoke(null)) }
    }

    private class EmulatorSetting(val getter: Method, val setter: Method)

    /**
     * 模拟器设置（settings.xml）：NativeSettings 里每一对不带参数的 getX/isX 和只带一个同类型参数的 setX。
     * 名字是去掉前缀、首字母小写的 X，比如 asyncShaderCompile。
     */
    private val emulatorSettings: Map<String, EmulatorSetting> by lazy {
        val methods = NativeSettings::class.java.declaredMethods.filter { Modifier.isStatic(it.modifiers) }
        val valueTypes = setOf(Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType, Float::class.javaPrimitiveType, String::class.java)
        methods.filter { it.parameterCount == 0 && it.returnType in valueTypes }.mapNotNull { getter ->
            val name = getter.name.removePrefix("get").removePrefix("is")
            if (name == getter.name) return@mapNotNull null
            val setter = methods.firstOrNull { it.name == "set$name" && it.parameterCount == 1 && it.parameterTypes[0] == getter.returnType }
                ?: return@mapNotNull null
            name.replaceFirstChar { it.lowercaseChar() } to EmulatorSetting(getter, setter)
        }.toMap(sortedMapOf())
    }

    private fun gamesPath(uri: Uri, add: Boolean): Reply {
        val path = param(uri, "path")
        if (add) NativeSettings.addGamesPath(path) else NativeSettings.removeGamesPath(path)
        NativeSettings.saveSettings()
        NativeGameTitles.reloadGameTitles()
        return ok { put("gamesPaths", JSONArray(NativeSettings.getGamesPaths().toList())) }
    }

    private fun games(): JSONArray = JSONArray().apply {
        // 同一个游戏可能被列出不止一次（比如游戏本体和更新各算一次）
        for (titleId in NativeGameTitles.getInstalledGamesTitleIds().distinct()) {
            val game = NativeGameTitles.getGame(titleId) ?: continue
            put(JSONObject().apply {
                put("titleId", "%016x".format(game.titleId))
                put("name", game.name ?: JSONObject.NULL)
                put("path", game.path)
                put("version", game.version.toInt())
                put("minutesPlayed", game.minutesPlayed)
            })
        }
    }

    private fun packs(): JSONArray = JSONArray().apply {
        for (info in NativeGraphicPacks.getGraphicPackBasicInfos()) {
            put(JSONObject().apply {
                put("id", info.id)
                put("path", info.virtualPath)
                put("enabled", info.enabled)
                put("titleIds", JSONArray(info.titleIds.map { "%016x".format(it) }))
            })
        }
    }

    private fun pack(id: Long): Reply {
        val pack = NativeGraphicPacks.getGraphicPack(id) ?: return refused("there is no graphic pack $id")
        return ok {
            put("id", pack.id)
            put("name", pack.name)
            put("description", pack.description)
            put("active", pack.isActive())
            put("presets", JSONArray().apply {
                for (preset in pack.presets) {
                    put(JSONObject().put("category", preset.category ?: JSONObject.NULL).put("presets", JSONArray(preset.presets.toList()))
                        .put("active", preset.activePreset))
                }
            })
        }
    }

    /**
     * 正式版的游戏在自己的进程（:EmulationProcess）里运行，调试版在主进程里，这时看 [AgentGameHost]。
     * 电脑上的脚本先问这里，有游戏在运行才调用游戏那一半，免得凭空拉起游戏进程。
     */
    private fun isGameRunning(): Boolean {
        val processes = requireNotNull(context).getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
        return processes.any { it.processName.endsWith(":EmulationProcess") } || AgentGameHost.current != null
    }

    private companion object {
        // 默认值也输出，agent 才看得到每一项；读入时不认识的字段直接报错，写错的名字不会被悄悄忽略
        val appJson = Json { encodeDefaults = true }
    }
}
