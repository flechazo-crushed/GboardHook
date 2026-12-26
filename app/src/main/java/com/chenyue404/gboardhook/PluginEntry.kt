package com.chenyue404.gboardhook

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.net.Uri
import android.util.Log
import androidx.core.content.edit
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PluginEntry : XposedModule() {
    companion object {
        const val SP_FILE_NAME = "GboardinHook"
        const val SP_KEY = "key"
        const val SP_KEY_LOG = "key_log"
        const val TAG = "xposed-Gboard-hook"
        const val PACKAGE_NAME = "com.google.android.inputmethod.latin"
        const val DAY: Long = 1000L * 60 * 60 * 24
        const val DEFAULT_NUM = 10
        const val DEFAULT_TIME = DAY * 3

        @Volatile
        private var dexKitLoaded = false

        private fun ensureDexKitLoaded() {
            if (!dexKitLoaded) {
                synchronized(this) {
                    if (!dexKitLoaded) {
                        System.loadLibrary("dexkit")
                        dexKitLoaded = true
                    }
                }
            }
        }
    }

    @Volatile
    private var clipboardTextSize: Int = DEFAULT_NUM

    @Volatile
    private var clipboardTextTime: Long = DEFAULT_TIME

    @Volatile
    private var ignorePackageLimit: Boolean = false

    @Volatile
    private var logSwitch: Boolean = false

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ ->
        reloadConfig(prefs)
    }

    private fun initRemotePrefs(): SharedPreferences? {
        return try {
            getRemotePreferences(SP_FILE_NAME).also { prefs ->
                reloadConfig(prefs)
                prefs.registerOnSharedPreferenceChangeListener(prefListener)
            }
        } catch (e: Throwable) {
            log(Log.WARN, TAG, "getRemotePreferences failed", e)
            null
        }
    }

    private fun reloadConfig(prefs: SharedPreferences) {
        val parts = prefs.getString(SP_KEY, null)?.split(",")
        clipboardTextSize = parts?.getOrNull(0)?.toIntOrNull() ?: DEFAULT_NUM
        clipboardTextTime = parts?.getOrNull(1)?.toLongOrNull() ?: DEFAULT_TIME
        ignorePackageLimit = parts?.getOrNull(2)?.equals("true", true) ?: false
        logSwitch = prefs.getBoolean(SP_KEY_LOG, false)
    }

    private fun logDebug(str: String) {
        if (logSwitch) {
            log(Log.INFO, TAG, str)
        }
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return

        val packageName = param.packageName
        val classLoader = param.classLoader

        initRemotePrefs()

        if (packageName != PACKAGE_NAME && !ignorePackageLimit) {
            return
        }

        tryHook("Application#attach") {
            val attachMethod = findMethod(Application::class.java, "attach", Context::class.java)
            hook(attachMethod).intercept { chain ->
                val result = chain.proceed()
                val context = chain.getArg(0) as Context
                setupDexKitHooks(context, classLoader)
                result
            }
        }

        tryHook("com.google.android.apps.inputmethod.libs.clipboard.ClipboardContentProvider#query") { name ->
            val providerClass = Class.forName(
                "com.google.android.apps.inputmethod.libs.clipboard.ClipboardContentProvider",
                false,
                classLoader
            )
            val queryMethod = findMethod(
                providerClass,
                "query",
                Uri::class.java,
                Array<String>::class.java,
                String::class.java,
                Array<String>::class.java,
                String::class.java
            )
            hook(queryMethod).intercept { chain ->
                logDebug(name)
                val args = chain.args.toTypedArray()
                val arg0 = args[0] as? Uri
                val arg1 = args[1] as? Array<*>
                val arg2 = args[2]?.toString() ?: ""
                val arg3 = args[3] as? Array<String>
                val arg4 = args[4]
                logDebug("query, arg0=$arg0, arg1=${arg1?.joinToString()}, arg2=$arg2, arg3=${arg3?.joinToString()}, arg4=$arg4")

                var argsModified = false
                val indexOf = arg2.indexOf("timestamp >= ?")
                if (indexOf != -1) {
                    var indexOfWen = 0
                    for (i in 0 until indexOf) {
                        if (arg2[i] == '?') {
                            indexOfWen++
                        }
                    }

                    val afterTimeStamp = System.currentTimeMillis() - clipboardTextTime
                    arg3?.let {
                        if (indexOfWen in it.indices) {
                            it[indexOfWen] = afterTimeStamp.toString()
                            args[3] = it
                            argsModified = true
                        }
                    }
                    logDebug(
                        "修改时间限制, ${
                            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
                                .format(Date(afterTimeStamp))
                        }"
                    )
                }
                if (arg4 == "timestamp DESC limit 5") {
                    args[4] = "timestamp DESC limit $clipboardTextSize"
                    argsModified = true
                    logDebug("修改大小限制, $clipboardTextSize")
                }

                val result = if (argsModified) chain.proceed(args) else chain.proceed()
                logDebug("query end, ${(result as? Cursor)?.count}")
                result
            }
        }

        tryHook("HashSet#size") {
            val sizeMethod = findMethod(HashSet::class.java, "size")
            val mapField = findField(HashSet::class.java, "map")
            hook(sizeMethod).intercept { chain ->
                val set = chain.thisObject as? HashSet<*>
                if (set != null && mapField != null) {
                    val map = mapField.get(set) as? HashMap<*, *>
                    if (map != null && map.isNotEmpty()) {
                        val firstKey = map.keys.firstOrNull()
                        if (firstKey?.javaClass?.name == "j\$.time.Instant" &&
                            map.size <= clipboardTextSize
                        ) {
                            return@intercept 5
                        }
                    }
                }
                chain.proceed()
            }
        }
    }

    private fun setupDexKitHooks(context: Context, classLoader: ClassLoader) {
        val sp = context.getSharedPreferences("gboard_hook", Context.MODE_PRIVATE)
        val spKeyMethodReadConfig = "SP_KEY_METHOD_READ_CONFIG"
        val spKeyVersion = "SP_KEY_VERSION"
        val spKeyMethodRetentionTimeConfig = "SP_KEY_METHOD_RETENTION_TIME"

        @Suppress("DEPRECATION")
        val versionCode = context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        val gboardVersion = sp.getInt(spKeyVersion, -1)
        val isSameVersion = versionCode == gboardVersion

        var dexBridge: DexKitBridge? = null
        fun getBridge(): DexKitBridge {
            return dexBridge ?: run {
                ensureDexKitLoaded()
                DexKitBridge.create(classLoader, true).also { dexBridge = it }
            }
        }

        try {
            val dexMethodReadConfig = sp.getString(spKeyMethodReadConfig, null)?.let {
                try {
                    DexMethod(it)
                } catch (e: Exception) {
                    logDebug("dexMethodReadConfig-$it")
                    log(Log.ERROR, TAG, "parse dexMethodReadConfig failed", e)
                    null
                }
            }
            (if (isSameVersion && dexMethodReadConfig != null) {
                dexMethodReadConfig
            } else {
                findReadConfigMethod(getBridge())?.also { method ->
                    sp.edit {
                        putInt(spKeyVersion, versionCode)
                        putString(spKeyMethodReadConfig, method.serialize())
                    }
                }
            })?.let {
                hookReadConfig(it, classLoader)
            }

            val dexMethodRetentionTimeConfig =
                sp.getString(spKeyMethodRetentionTimeConfig, null)?.let {
                    try {
                        DexMethod(it)
                    } catch (e: Exception) {
                        logDebug("dexMethodRetentionTime-$it")
                        log(Log.ERROR, TAG, "parse dexMethodRetentionTime failed", e)
                        null
                    }
                }
            (if (isSameVersion && dexMethodRetentionTimeConfig != null) {
                dexMethodRetentionTimeConfig
            } else {
                findRetentionTimeMethod(getBridge())?.also { method ->
                    sp.edit {
                        putInt(spKeyVersion, versionCode)
                        putString(spKeyMethodRetentionTimeConfig, method.serialize())
                    }
                }
            })?.let {
                hookRetentionTime(it, classLoader)
            }
        } finally {
            dexBridge?.close()
        }
    }

    private fun tryHook(logStr: String, unit: (name: String) -> Unit) {
        try {
            unit(logStr)
        } catch (e: NoSuchMethodException) {
            logDebug("NoSuchMethodException--$logStr")
        } catch (e: NoSuchMethodError) {
            logDebug("NoSuchMethodError--$logStr")
        } catch (e: ClassNotFoundException) {
            logDebug("ClassNotFoundException--$logStr")
        } catch (e: NoClassDefFoundError) {
            logDebug("NoClassDefFoundError--$logStr")
        } catch (e: Throwable) {
            log(Log.ERROR, TAG, "Hook failed: $logStr", e)
        }
    }

    private fun findMethod(clazz: Class<*>, name: String, vararg paramTypes: Class<*>): Method {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredMethod(name, *paramTypes).apply {
                    isAccessible = true
                }
            } catch (_: NoSuchMethodException) {
                current = current.superclass
            }
        }
        throw NoSuchMethodException("${clazz.name}#$name")
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredField(name).apply {
                    isAccessible = true
                }
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }

    private fun findReadConfigMethod(bridge: DexKitBridge): DexMethod? {
        val methodData = bridge.findMethod {
            matcher {
                usingStrings("Invalid flag: ")
                returnType("java.lang.Object")
            }
        }.singleOrNull()
        if (methodData == null) {
            logDebug("Can't find ReadConfig")
            return null
        }
        return methodData.toDexMethod()
    }

    private fun findRetentionTimeMethod(bridge: DexKitBridge): DexMethod? {
        val methodData = bridge.findMethod {
            matcher {
                usingStrings("Failed to parse retention hours")
            }
        }.singleOrNull()
        if (methodData == null) {
            logDebug("Can't find RetentionTimeMethod")
            return null
        } else {
            logDebug("findRetentionTimeMethod success: $methodData")
        }
        return methodData.toDexMethod()
    }

    /**
     * 写死enable_clipboard_entity_extraction的值，不然limit永远是100，查出来就只有5个
     */
    private fun hookReadConfig(dexMethod: DexMethod, classLoader: ClassLoader) {
        val tag = "${dexMethod.className}#${dexMethod.name}"
        logDebug(tag)
        tryHook(tag) {
            val method = dexMethod.getMethodInstance(classLoader)
            val fieldA = findField(method.declaringClass, "a")
            hook(method).intercept { chain ->
                val thisObj = chain.thisObject
                if (thisObj != null && fieldA != null) {
                    val name = fieldA.get(thisObj)?.toString()
                    if (name == "enable_clipboard_entity_extraction"
                        || name == "enable_clipboard_query_refactoring"
                    ) {
                        return@intercept false
                    }
                }
                chain.proceed()
            }
        }
    }

    private fun hookRetentionTime(dexMethod: DexMethod, classLoader: ClassLoader) {
        val tag = "${dexMethod.className}#${dexMethod.name}"
        logDebug(tag)
        tryHook(tag) {
            val method = dexMethod.getMethodInstance(classLoader)
            hook(method).intercept { chain ->
                chain.proceed()
                clipboardTextTime
            }
        }
    }
}
