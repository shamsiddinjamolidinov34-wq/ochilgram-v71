package uz.ochilgram.app.calls

import android.content.Context
import android.os.Build
import dalvik.system.DexFile
import java.io.File
import java.lang.reflect.Modifier

object NTgCallsInspector {
    @Suppress("DEPRECATION")
    fun inspect(context: Context): String {
        val sb = StringBuilder()
        sb.append("NTgCalls API Report (v1.0.71)\n")
        sb.append("ABI: ").append(Build.SUPPORTED_ABIS.joinToString(", ")).append("\n")

        // Check native .so libraries
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val soFiles = nativeDir.listFiles()?.map { it.name }?.sorted().orEmpty()
        val callSos = soFiles.filter {
            val l = it.lowercase()
            l.contains("ntgcalls") || l.contains("tgcalls") || l.contains("webrtc")
        }
        sb.append("Native .so: ").append(if (callSos.isEmpty()) "topilmadi" else callSos.joinToString(", ")).append("\n")
        if (NTgCallsEngine.lastLog.isNotBlank()) {
            sb.append("\n--- OXIRGI QO‘NG‘IROQ LOGI ---\n").append(NTgCallsEngine.lastLog).append("\n---\n")
        }

        val matchedClasses = linkedSetOf<String>()
        val apkPaths = mutableListOf<String>()
        context.applicationInfo.sourceDir?.let { apkPaths.add(it) }
        context.applicationInfo.splitSourceDirs?.forEach { apkPaths.add(it) }

        for (apk in apkPaths) {
            try {
                val dex = DexFile(apk)
                val entries = dex.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement()
                    val lower = name.lowercase()
                    if (
                        (lower.contains("pytgcalls") || lower.contains("ntgcalls")) &&
                        !name.startsWith("uz.ochilgram.")
                    ) {
                        matchedClasses.add(name)
                    }
                }
                dex.close()
            } catch (t: Throwable) {
                sb.append("Dex scan error (").append(File(apk).name).append("): ").append(t.message).append("\n")
            }
        }

        // Also check common candidate class names directly
        val directCandidates = listOf(
            "io.github.pytgcalls.ntgcalls.NTgCalls",
            "io.github.pytgcalls.NTgCalls",
            "org.ntgcalls.NTgCalls"
        )
        for (cName in directCandidates) {
            try {
                Class.forName(cName)
                matchedClasses.add(cName)
            } catch (_: Throwable) {
            }
        }

        sb.append("Topilgan klasslar: ").append(matchedClasses.size).append("\n")
        if (matchedClasses.isEmpty()) {
            sb.append("Eslatma: pytgcalls/ntgcalls klasslari topilmadi.\n")
            return sb.toString()
        }

        val sorted = matchedClasses.sorted()
        for (className in sorted.drop(40)) {
            sb.append("\nCLASS ").append(className).append("\n")
            try {
                val cls = Class.forName(className, false, context.classLoader)
                cls.superclass?.let {
                    if (it.name != "java.lang.Object") sb.append("  extends ").append(it.name).append("\n")
                }
                val ifaces = cls.interfaces.map { it.simpleName }
                if (ifaces.isNotEmpty()) {
                    sb.append("  impl ").append(ifaces.joinToString(", ")).append("\n")
                }
                cls.declaredConstructors.filter { Modifier.isPublic(it.modifiers) }.forEach { ctor ->
                    val params = ctor.parameterTypes.joinToString(", ") { it.simpleName }
                    sb.append("  <init>(").append(params).append(")\n")
                }
                cls.declaredMethods
                    .filter { Modifier.isPublic(it.modifiers) }
                    .sortedBy { it.name }
                    .take(45)
                    .forEach { m ->
                        val mod = if (Modifier.isStatic(m.modifiers)) "static " else ""
                        val params = m.parameterTypes.joinToString(", ") { it.simpleName }
                        sb.append("  ").append(mod).append(m.name).append("(").append(params).append("): ").append(m.returnType.simpleName).append("\n")
                    }
            } catch (t: Throwable) {
                sb.append("  reflect error: ").append(t.javaClass.simpleName).append(": ").append(t.message).append("\n")
            }
        }
        sb.append("\n(Yuqorida oxirgi ").append(maxOf(0, sorted.size - 40)).append(" ta klass ko‘rsatildi)\n")
        return sb.toString()
    }
}
