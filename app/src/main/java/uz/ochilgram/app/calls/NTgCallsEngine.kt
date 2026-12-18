package uz.ochilgram.app.calls

import io.github.pytgcalls.ConnectionChangeCallback
import io.github.pytgcalls.NTgCalls
import io.github.pytgcalls.NetworkInfo
import io.github.pytgcalls.SignalingDataCallback
import java.lang.reflect.Modifier
import java.util.concurrent.Executors

class NTgCallsEngine(
    private val onSendSignaling: (Int, ByteArray) -> Unit,
    private val onStatusText: (Int, String) -> Unit
) {
    companion object {
        @Volatile
        var lastLog: String = ""
    }

    private val executor = Executors.newSingleThreadExecutor()
    private var ntg: NTgCalls? = null
    private var activeCallId: Int = 0
    private val logBuf = StringBuilder()

    private fun log(msg: String) {
        logBuf.append(msg).append('\n')
        if (logBuf.length > 4000) logBuf.delete(0, logBuf.length - 3000)
        lastLog = logBuf.toString()
    }

    private fun ensureInstance(): NTgCalls? {
        ntg?.let { return it }
        return try {
            val inst = NTgCalls()
            inst.setSignalingDataCallback(SignalingDataCallback { chatId, data ->
                val cid = if (chatId != 0L) chatId.toInt() else activeCallId
                if (cid != 0 && data != null && data.isNotEmpty()) {
                    onSendSignaling(cid, data)
                }
            })
            inst.setConnectionChangeCallback(ConnectionChangeCallback { chatId, info: NetworkInfo? ->
                val cid = if (chatId != 0L) chatId.toInt() else activeCallId
                val stateStr = runCatching {
                    val f = info?.javaClass?.declaredFields?.firstOrNull { it.type.isEnum && it.type.simpleName == "State" }
                    f?.isAccessible = true
                    f?.get(info)?.toString()
                }.getOrNull() ?: info?.toString().orEmpty()
                log("ConnChange($cid): $stateStr")
                if (stateStr.contains("CONNECTED", ignoreCase = true)) {
                    onStatusText(cid, "Qo‘ng‘iroq ulandi (ovoz oqimi faol)")
                } else if (stateStr.contains("FAILED", ignoreCase = true)) {
                    onStatusText(cid, "Ovozli ulanishda xatolik")
                } else if (stateStr.contains("CLOSED", ignoreCase = true)) {
                    onStatusText(cid, "Qo‘ng‘iroq yakunlandi")
                }
            })
            ntg = inst
            log("NTgCalls initialized OK")
            inst
        } catch (t: Throwable) {
            log("NTgCalls init error: ${t.javaClass.simpleName}: ${t.message}")
            null
        }
    }

    fun startP2PCall(
        callId: Int,
        isOutgoing: Boolean,
        encryptionKey: ByteArray,
        servers: Array<*>?,
        protocolObj: Any?,
        allowP2p: Boolean
    ) {
        executor.execute {
            if (activeCallId == callId && activeCallId != 0) return@execute
            logBuf.setLength(0)
            log("startP2PCall id=$callId out=$isOutgoing keyLen=${encryptionKey.size} srv=${servers?.size ?: 0}")
            val inst = ensureInstance() ?: run {
                onStatusText(callId, "NTgCalls ishga tushmadi (Sozlamalarda tekshiring)")
                return@execute
            }
            activeCallId = callId
            val cidLong = callId.toLong()
            try {
                inst.createP2PCall(cidLong)
                log("createP2PCall OK")
            } catch (t: Throwable) {
                log("createP2PCall err: ${t.javaClass.simpleName}: ${t.message}")
            }

            try {
                inst.skipExchange(cidLong, encryptionKey, isOutgoing)
                log("skipExchange OK")
            } catch (t: Throwable) {
                log("skipExchange err: ${t.javaClass.simpleName}: ${t.message}")
                onStatusText(callId, "Shifrlash kalitini ulashda xato")
                return@execute
            }

            // Configure microphone capture stream via reflection
            try {
                configureMicStream(inst, cidLong)
            } catch (t: Throwable) {
                log("configureMicStream err: ${t.javaClass.simpleName}: ${t.message}")
            }

            // Build RTCServer list and libraryVersions
            val rtcServers = buildRtcServers(servers)
            val versions = extractLibraryVersions(protocolObj)
            log("rtcServers=${rtcServers.size} versions=$versions")

            try {
                val connectMethod = inst.javaClass.methods.firstOrNull { it.name == "connectP2P" && it.parameterCount == 4 }
                    ?: throw NoSuchMethodException("connectP2P not found")
                connectMethod.invoke(inst, cidLong, rtcServers, versions, !allowP2p)
                log("connectP2P OK")
                onStatusText(callId, "Qo‘ng‘iroq ulandi (ovoz oqimi faol)")
            } catch (t: Throwable) {
                log("connectP2P err: ${t.javaClass.simpleName}: ${t.message}")
                onStatusText(callId, "Ovozli ulanishda xato (Sozlamalarda log bor)")
            }
        }
    }

    fun onIncomingSignalingData(callId: Int, data: ByteArray) {
        executor.execute {
            val inst = ntg ?: return@execute
            try {
                inst.sendSignalingData(callId.toLong(), data)
            } catch (t: Throwable) {
                log("sendSignalingData err: ${t.message}")
            }
        }
    }

    fun setMuted(callId: Int, muted: Boolean) {
        executor.execute {
            val inst = ntg ?: return@execute
            try {
                if (muted) inst.mute(callId.toLong()) else inst.unmute(callId.toLong())
            } catch (t: Throwable) {
                log("mute/unmute err: ${t.message}")
            }
        }
    }

    fun stopCall(callId: Int) {
        executor.execute {
            val inst = ntg ?: return@execute
            val target = if (callId != 0) callId else activeCallId
            if (target == 0) return@execute
            try {
                inst.stop(target.toLong())
                log("stop($target) OK")
            } catch (t: Throwable) {
                log("stop err: ${t.message}")
            }
            if (activeCallId == target) activeCallId = 0
        }
    }

    private fun findClass(vararg candidates: String): Class<*>? {
        for (name in candidates) {
            try {
                return Class.forName(name)
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun readField(obj: Any?, name: String): Any? {
        if (obj == null) return null
        var c: Class<*>? = obj.javaClass
        while (c != null) {
            try {
                val f = c.getDeclaredField(name)
                f.isAccessible = true
                return f.get(obj)
            } catch (_: Throwable) {
                c = c.superclass
            }
        }
        return null
    }

    private fun extractLibraryVersions(protocolObj: Any?): List<String> {
        val raw = readField(protocolObj, "libraryVersions")
        val list = when (raw) {
            is Array<*> -> raw.filterIsInstance<String>()
            is List<*> -> raw.filterIsInstance<String>()
            else -> emptyList()
        }
        if (list.isNotEmpty()) return list
        return try {
            val p = NTgCalls.getProtocol()
            val pv = readField(p, "libraryVersions")
            when (pv) {
                is Array<*> -> pv.filterIsInstance<String>()
                is List<*> -> pv.filterIsInstance<String>()
                else -> listOf("8.0.0")
            }
        } catch (_: Throwable) {
            listOf("8.0.0")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun configureMicStream(inst: NTgCalls, cidLong: Long) {
        val streamModeCls = findClass(
            "io.github.pytgcalls.StreamMode",
            "io.github.pytgcalls.models.StreamMode"
        ) ?: return
        val captureMode = streamModeCls.enumConstants?.firstOrNull {
            it.toString().equals("CAPTURE", ignoreCase = true)
        } ?: return

        val mediaDevices = NTgCalls.getMediaDevices()
        val micList = readField(mediaDevices, "microphone") as? List<*>
        val micObj = micList?.firstOrNull()
        val micMeta = readField(micObj, "metadata") as? String ?: ""
        log("mic device meta=$micMeta (count=${micList?.size ?: 0})")

        val audioDescCls = findClass(
            "io.github.pytgcalls.AudioDescription",
            "io.github.pytgcalls.media.AudioDescription",
            "io.github.pytgcalls.models.AudioDescription"
        )
        val mediaDescCls = findClass(
            "io.github.pytgcalls.MediaDescription",
            "io.github.pytgcalls.media.MediaDescription",
            "io.github.pytgcalls.models.MediaDescription"
        ) ?: return

        val audioDesc = audioDescCls?.let { cls ->
            val inputModeCls = findClass(
                "io.github.pytgcalls.InputMode",
                "io.github.pytgcalls.media.InputMode",
                "io.github.pytgcalls.models.InputMode"
            )
            val shellOrCapture = inputModeCls?.enumConstants?.firstOrNull {
                it.toString().equals("CAPTURE_DEVICE", ignoreCase = true) ||
                it.toString().equals("SHELL", ignoreCase = true)
            }
            val ctors = cls.declaredConstructors.filter { Modifier.isPublic(it.modifiers) }
            var created: Any? = null
            for (ctor in ctors.sortedBy { it.parameterCount }) {
                try {
                    val args = ctor.parameterTypes.mapIndexed { idx, pt ->
                        when {
                            pt.isEnum && inputModeCls != null && pt == inputModeCls -> shellOrCapture ?: pt.enumConstants.firstOrNull()
                            pt == String::class.java -> micMeta
                            pt == Int::class.javaPrimitiveType || pt == Int::class.java -> if (idx == 2) 48000 else 1
                            pt == Boolean::class.javaPrimitiveType || pt == Boolean::class.java -> false
                            else -> null
                        }
                    }.toTypedArray()
                    created = ctor.newInstance(*args)
                    break
                } catch (_: Throwable) {
                }
            }
            created
        }

        val mediaDesc = run {
            val ctors = mediaDescCls.declaredConstructors.filter { Modifier.isPublic(it.modifiers) }
            var created: Any? = null
            for (ctor in ctors.sortedBy { it.parameterCount }) {
                try {
                    val args = ctor.parameterTypes.map { pt ->
                        when {
                            audioDesc != null && pt.isAssignableFrom(audioDesc.javaClass) -> audioDesc
                            else -> null
                        }
                    }.toTypedArray()
                    created = ctor.newInstance(*args)
                    break
                } catch (_: Throwable) {
                }
            }
            created
        } ?: return

        val m = inst.javaClass.methods.firstOrNull {
            it.name == "setStreamSources" && it.parameterCount == 3
        } ?: return
        m.invoke(inst, cidLong, captureMode, mediaDesc)
        log("setStreamSources(CAPTURE) OK")
    }

    private fun buildRtcServers(servers: Array<*>?): List<Any> {
        if (servers.isNullOrEmpty()) return emptyList()
        val rtcCls = findClass(
            "io.github.pytgcalls.RTCServer",
            "io.github.pytgcalls.models.RTCServer",
            "io.github.pytgcalls.p2p.RTCServer"
        ) ?: run {
            log("RTCServer class not found!")
            return emptyList()
        }
        val ctor = rtcCls.declaredConstructors
            .filter { Modifier.isPublic(it.modifiers) }
            .maxByOrNull { it.parameterCount } ?: return emptyList()
        log("RTCServer ctor params=${ctor.parameterTypes.joinToString { it.simpleName }}")

        val out = mutableListOf<Any>()
        for (srv in servers) {
            if (srv == null) continue
            val id = (readField(srv, "id") as? Long) ?: 0L
            val ip = (readField(srv, "ipAddress") as? String).orEmpty()
            val ipv6 = (readField(srv, "ipv6Address") as? String).orEmpty()
            val port = (readField(srv, "port") as? Int) ?: 0
            val typeObj = readField(srv, "type")
            val typeName = typeObj?.javaClass?.simpleName.orEmpty()
            val isReflector = typeName.contains("TelegramReflector", ignoreCase = true)
            val peerTag = (readField(typeObj, "peerTag") as? ByteArray)
            val isTcp = (readField(typeObj, "isTcp") as? Boolean) ?: false
            val username = (readField(typeObj, "username") as? String)
            val password = (readField(typeObj, "password") as? String)
            val supportsTurn = (readField(typeObj, "supportsTurn") as? Boolean) ?: false
            val supportsStun = (readField(typeObj, "supportsStun") as? Boolean) ?: false

            try {
                val pTypes = ctor.parameterTypes
                val args = arrayOfNulls<Any>(pTypes.size)
                var strIdx = 0
                var boolIdx = 0
                for (i in pTypes.indices) {
                    val pt = pTypes[i]
                    args[i] = when {
                        pt == Long::class.javaPrimitiveType || pt == Long::class.java -> id
                        pt == Int::class.javaPrimitiveType || pt == Int::class.java -> port
                        pt == ByteArray::class.java -> peerTag
                        pt == String::class.java -> {
                            val v = when (strIdx) {
                                0 -> ip
                                1 -> ipv6
                                2 -> username
                                3 -> password
                                else -> null
                            }
                            strIdx++
                            v
                        }
                        pt == Boolean::class.javaPrimitiveType || pt == Boolean::class.java -> {
                            val v = if (isReflector) {
                                when (boolIdx) {
                                    0 -> true   // isTurn
                                    1 -> false  // isStun
                                    2 -> isTcp
                                    else -> false
                                }
                            } else {
                                when (boolIdx) {
                                    0 -> supportsTurn
                                    1 -> supportsStun
                                    2 -> isTcp
                                    else -> false
                                }
                            }
                            boolIdx++
                            v
                        }
                        else -> null
                    }
                }
                out.add(ctor.newInstance(*args))
            } catch (t: Throwable) {
                log("RTCServer build err: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        return out
    }
}
