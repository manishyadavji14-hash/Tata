package com.livechart.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.Random
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Wire format used by the official NTES Android app (cris.icms.ntes) for
 * https://enquiry.indianrail.gov.in/crisns/AppServAnd. The key, IV and salts are
 * public constants shipped in that app, shared by every install.
 */
object NtesCrypto {
    private const val KEY = "8EA4DB2CC1EB3DC5"
    private const val IV = "7DC5EB3BB4DB6EA8"
    private const val SALT = "645fbc1e56e23365f2f3c204ae0899f6"
    private const val META_SALT = "EA3541BC74345DDA"

    fun md5Upper(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02X".format(it) }

    private fun cipher(mode: Int) = Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
        init(mode, SecretKeySpec(KEY.toByteArray(), "AES"), IvParameterSpec(IV.toByteArray()))
    }

    fun build(query: String): String {
        val q = query.trim()
        val b64 = Base64.getEncoder().encodeToString(cipher(Cipher.ENCRYPT_MODE).doFinal(q.toByteArray()))
        val hex = b64.toByteArray().joinToString("") { "%02X".format(it) }
        return md5Upper(q + SALT) + "#" + hex
    }

    fun decode(payload: String): String {
        val hex = payload.substringAfter('#').trim()
        val b64 = ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        val raw = Base64.getMimeDecoder().decode(b64)
        return String(cipher(Cipher.DECRYPT_MODE).doFinal(raw), Charsets.UTF_8)
    }

    /** Random one-time header the NTES app sends with every request. */
    fun metaHeader(): Pair<String, String> {
        val r = Random()
        val sb = StringBuilder()
        while (sb.length < 16) sb.append(Integer.toHexString(r.nextInt()))
        val meta = sb.toString().uppercase().substring(0, 16)
        return "meta$meta" to md5Upper(meta + META_SALT)
    }
}

// ------------------------------------------------------------------ models

data class NtesTrain(val number: String, val name: String, val nameHi: String, val src: String, val srcName: String, val dst: String, val dstName: String, val type: String)

data class NtesStation(val code: String, val name: String)

data class BoardTrain(
    val number: String,
    val name: String,
    val nameHi: String,
    val source: String,
    val sourceName: String,
    val destination: String,
    val destinationName: String,
    val sta: String,
    val std: String,
    val eta: String,
    val etd: String,
    val delayArr: String,
    val delayDep: String,
    val platform: String,
    val type: String,
    val typeDesc: String,
    val arrived: Boolean,
    val departed: Boolean,
    val cancelled: Boolean,
    val diverted: Boolean,
    val startDate: String,
    val coachPosition: String,
) {
    val isLocal: Boolean
        get() = type.uppercase() in setOf("EMU", "MEMU", "DEMU", "DMU", "PASS", "PSGR", "MMTS", "SUB", "SUBURBAN", "MTRO", "PAS")
}

data class BetweenTrain(
    val number: String,
    val name: String,
    val from: String,
    val to: String,
    val dep: String,
    val arr: String,
    val duration: String,
    val days: String,
    val type: String,
    val classes: String,
)

data class TrainInstance(val startDate: String, val status: Int, val position: String, val exception: String)

data class LiveStop(
    val sr: Int,
    /** Serial in the working timetable, which also counts stations the train passes without stopping. */
    val wttSr: Int,
    val code: String,
    val name: String,
    val nameHi: String,
    val sta: String,
    val std: String,
    val eta: String,
    val etd: String,
    val delayArr: String,
    val delayDep: String,
    val platform: String,
    val distanceKm: Int,
    val arrived: Boolean,
    val departed: Boolean,
    val coachPosition: String,
    val coachClasses: String,
)

data class LiveStatus(
    val trainNo: String,
    val trainName: String,
    val trainNameHi: String,
    val startDate: String,
    val position: String,
    val lastUpdate: String,
    /** Working-timetable serial of the last reported station (may be a passing station). */
    val lastStationSr: Int,
    val lastStation: String,
    val lastStationName: String,
    /** "AR" = arrived, "DP" = departed. */
    val lastEvent: String,
    val nextStation: String,
    val nextStationName: String,
    /** When NTES received the last position report, e.g. "07-Dec-2026 20:26". */
    val reportTime: String,
    val delayMin: String,
    val totalKm: Int,
    val coveredKm: Int,
    val reachedDestination: Boolean,
    val stops: List<LiveStop>,
    /** When this copy was saved on the phone; 0 = just fetched from NTES. */
    val savedAt: Long = 0L,
)

/** A station board, and when it was saved on the phone (0 = just fetched). */
data class StationBoard(val stationName: String, val trains: List<BoardTrain>, val savedAt: Long = 0L)

// ------------------------------------------------------------------ client

class NtesClient {
    companion object {
        internal fun safeValue(v: String) = v.replace("%", "%25").replace("&", "%26").replace("=", "%3D").replace("#", "%23")

        private val NTES_TLS = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
            .tlsVersions(okhttp3.TlsVersion.TLS_1_3, okhttp3.TlsVersion.TLS_1_2)
            .cipherSuites(
                *ConnectionSpec.MODERN_TLS.cipherSuites!!.toTypedArray(),
                okhttp3.CipherSuite.TLS_RSA_WITH_AES_128_GCM_SHA256, okhttp3.CipherSuite.TLS_RSA_WITH_AES_256_GCM_SHA384,
                okhttp3.CipherSuite.TLS_RSA_WITH_AES_128_CBC_SHA, okhttp3.CipherSuite.TLS_RSA_WITH_AES_256_CBC_SHA,
            ).build()
        private const val URL = "https://enquiry.indianrail.gov.in/crisns/AppServAnd"
        private val JSON = "application/json".toMediaType()
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH)
        fun date(d: LocalDate): String = d.format(DATE)

        /** Marker put in a JSON reply that came from the phone instead of NTES: when it was saved (epoch ms). */
        const val SAVED_AT = "_savedAt"
        private const val KEEP_MS = 3 * 24 * 3600_000L
        private const val MAX_FILES = 150

        @Volatile
        private var appContext: android.content.Context? = null

        /** Lets the client keep the last live status and station boards for offline use. */
        fun init(ctx: android.content.Context) {
            appContext = ctx.applicationContext
        }

        private fun dir(): java.io.File? = appContext?.let { java.io.File(it.filesDir, "ntes").apply { mkdirs() } }
    }

    private fun savedFile(query: String): java.io.File? = dir()?.let { java.io.File(it, NtesCrypto.md5Upper(query) + ".json") }

    /** The last reply saved for this query, marked with [SAVED_AT]; null if there is none. */
    private fun saved(query: String): JSONObject? {
        val f = savedFile(query)?.takeIf { it.exists() } ?: return null
        if (System.currentTimeMillis() - f.lastModified() > KEEP_MS) return null
        return safely { JSONObject(f.readText()).put(SAVED_AT, f.lastModified()) }.getOrNull()
    }

    private fun save(query: String, o: JSONObject) {
        safely {
            val d = dir() ?: return
            val f = savedFile(query) ?: return
            writeAtomically(f, o.toString())
            val now = System.currentTimeMillis()
            val files = d.listFiles { x -> x.name.endsWith(".json") }?.toList().orEmpty()
            files.filter { now - it.lastModified() > KEEP_MS }.forEach { it.delete() }
            files.filter { it.exists() }.sortedByDescending { it.lastModified() }.drop(MAX_FILES).forEach { it.delete() }
        }
    }

    /**
     * Like [call], and the answer is also kept on the phone. Without internet, or when NTES cannot be reached,
     * the copy saved last time is returned instead (it carries [SAVED_AT]). The network is checked first, so an
     * offline phone does not wait for four failed attempts.
     */
    suspend fun callKept(query: String): JSONObject = withContext(Dispatchers.IO) {
        val ctx = appContext
        if (ctx != null && !Net.online(ctx)) saved(query)?.let { return@withContext it }
        try {
            call(query).also { save(query, it) }
        } catch (e: NetworkException) {
            saved(query) ?: throw e
        }
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        // indianrail.gov.in only offers static-RSA TLS 1.2 suites: those four are added to the modern set, but not
        // TLS 1.0/1.1 or 3DES (which OkHttp's COMPATIBLE_TLS would also allow).
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, NTES_TLS))
        .build()

    /** Last raw JSON per service, shown in "Raw data" for troubleshooting. */
    @Volatile
    var lastRaw: String = ""
        private set

    /** One request that stops at once when the coroutine is cancelled (leaving a screen, Stop, a time limit). */
    private suspend fun execute(req: Request): Pair<Int, String> = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val c = http.newCall(req)
        cont.invokeOnCancellation { c.cancel() }
        c.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) { if (cont.isActive) cont.resumeWith(Result.failure(e)) }
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                val r = runCatching { response.use { it.code to it.body?.string().orEmpty() } }
                if (cont.isActive) cont.resumeWith(r)
            }
        })
    }

    suspend fun call(query: String): JSONObject = withContext(Dispatchers.IO) {
        var lastErr: Exception? = null
        repeat(4) { attempt ->
            if (attempt > 0) kotlinx.coroutines.delay(1000L shl (attempt - 1))
            try {
                val (mk, mv) = NtesCrypto.metaHeader()
                val body = JSONObject().put("jsonIn", NtesCrypto.build(query)).toString()
                val req = Request.Builder().url(URL)
                    .header("Content-Type", "application/json")
                    .header("charset", "utf-8")
                    .header("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 14)")
                    .header(mk, mv)
                    .post(body.toRequestBody(JSON))
                    .build()
                val (code, text) = execute(req)
                if (code !in 200..299) throw NetworkException("NTES answered HTTP $code. Try again.")
                if (text.isBlank()) throw NetworkException("NTES sent an empty reply. Try again.")
                val outer = JSONObject(text)
                val plain = if (outer.has("jsonIn")) NtesCrypto.decode(outer.getString("jsonIn")) else text
                lastRaw = plain
                val obj = JSONObject(plain)
                val alert = obj.optString("AlertMsg").ifBlank { obj.optString("alertMsg") }
                if (alert.isNotBlank() && alert != "null") {
                    // Some services return data together with an informational alert.
                    val hasData = listOf("STNS", "TrainsAtStation", "Trains", "stations", "vInstanceList").any { k ->
                        (obj.optJSONArray(k)?.length() ?: 0) > 0
                    }
                    if (!hasData) throw IrctcException(alert)
                }
                return@withContext obj
            } catch (e: NetworkException) {
                lastErr = e
            } catch (e: IrctcException) {
                throw e
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { e.rethrowIfCancelled();
                lastErr = e
            }
        }
        throw NetworkException("Could not reach NTES (${lastErr?.javaClass?.simpleName}). Check internet and turn off VPN.")
    }

    /**
     * The query inside the encrypted payload. Values are codes, numbers and dates; characters that would start
     * another parameter (& = # %) are percent-encoded so typed text cannot change the request. Spaces are kept as
     * they are, because the NTES app sends them that way.
     */
    private fun q(sub: String, vararg params: Pair<String, String>): String =
        "service=TrainRunningMob&subService=$sub" + params.joinToString("") { "&${it.first}=${safeValue(it.second)}" }

    suspend fun findTrains(query: String): List<NtesTrain> {
        val o = call(q("FindTrainJson", "trainNo" to query.trim()))
        return o.arr("Trains").objects().map {
            NtesTrain(
                it.s("TrainNumber"), it.s("TrainName"), it.s("TrainHindiName"), it.s("Source"), it.s("SourceName"),
                it.s("Destination"), it.s("DestinationName"), it.s("Type"),
            )
        }.filter { it.number.isNotEmpty() }
    }

    suspend fun findStations(query: String): List<NtesStation> {
        val s = query.trim().uppercase()
        for (type in listOf("1", "N", "C")) {
            val list = safely {
                call(q("FindStationListJson", "stnStr" to s, "searchType" to type)).arr("stations").objects()
                    .map { NtesStation(it.s("C"), it.s("N")) }.filter { it.code.isNotEmpty() }
            }.getOrDefault(emptyList())
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    suspend fun trainsAtStation(station: String, hours: Int, toStation: String?): Pair<String, List<BoardTrain>> =
        board(station, hours, toStation, keep = false).let { it.stationName to it.trains }

    /** Station board; with `keep`, the last one is saved and shown when there is no internet. */
    suspend fun board(station: String, hours: Int, toStation: String?, keep: Boolean): StationBoard {
        val query = q("TrainsAtStationJson", "jStation" to station, "nHr" to hours.toString(), "jToStation" to (toStation ?: ""))
        val o = if (keep) callKept(query) else call(query)
        val list = o.arr("TrainsAtStation").objects().map {
            BoardTrain(
                number = it.s("TrainNumber"), name = it.s("TrainName"), nameHi = it.s("TrainHindiName"),
                source = it.s("Source"), sourceName = it.s("SourceName"),
                destination = it.s("Destination"), destinationName = it.s("DestinationName"),
                sta = it.s("STA"), std = it.s("STD"), eta = it.s("ETA"), etd = it.s("ETD"),
                delayArr = it.s("DelayArr"), delayDep = it.s("DelayDep"), platform = it.s("Platform"),
                type = it.s("TrainType"), typeDesc = it.s("TrainTypeDesc"),
                arrived = it.flag("ArrFlag"), departed = it.flag("DepFlag"),
                cancelled = it.flag("Cancel") || it.flag("ArrCancelFlag") && it.flag("DepCancelFlag"),
                diverted = it.flag("Diverted"), startDate = it.s("StartDate"),
                coachPosition = it.s("departureCoachPosition").ifEmpty { it.s("arrivalCoachPosition") },
            )
        }
        return StationBoard(o.s("StationName"), list, o.optLong(SAVED_AT))
    }

    suspend fun trainsBetween(from: String, to: String): List<BetweenTrain> {
        val o = call(q("TrainBtwStnJson", "stnFrom" to from, "stnTo" to to, "trainType" to "ALL"))
        return o.arr("Trains").objects().map {
            BetweenTrain(
                number = it.first("TrainNumber", "TrainNo", "trainNo"),
                name = it.first("TrainName", "trainName"),
                from = it.first("FromStation", "fromStation", "Source"),
                to = it.first("toStation", "ToStation", "Destination"),
                dep = it.first("DepTimeFrom", "DepTime", "STD", "FromStnDep"),
                arr = it.first("ArrTimeTo", "ArrTime", "STA", "ToStnArr"),
                duration = it.first("TravelTime", "Duration"),
                days = it.first("DayOfRun", "DaysOfRun", "RunsOn"),
                type = it.first("TrainTypeDesc", "TrainType"),
                classes = it.first("ClassOfTravel", "classOfTravel"),
            )
        }.filter { it.number.isNotEmpty() }
    }

    suspend fun instances(trainNo: String, keep: Boolean = false): Pair<String, List<TrainInstance>> {
        val query = q("GetTrainInstance", "trainNo" to trainNo)
        val o = if (keep) callKept(query) else call(query)
        val list = o.arr("vInstanceList").objects().map {
            TrainInstance(it.s("startDate"), it.optInt("trainStatus", 0), it.s("trainPosition"), it.s("excpMsg"))
        }
        return o.s("TrainName") to list
    }

    /** Live running status; with `keep`, the last one is saved and shown when there is no internet. */
    suspend fun liveStatus(trainNo: String, startDate: String, keep: Boolean = false): LiveStatus {
        val query = q("ShowFullRunJson", "trainNo" to trainNo, "jStation" to "", "startDate" to startDate)
        val o = if (keep) callKept(query) else call(query)
        val stops = o.arr("STNS").objects().mapIndexed { i, s ->
            LiveStop(
                sr = s.s("Sr").toIntOrNull() ?: (i + 1),
                wttSr = s.s("SrWTT").toIntOrNull() ?: s.s("Sr").toIntOrNull() ?: (i + 1),
                code = s.s("SC"), name = s.s("SN"), nameHi = s.s("SHN"),
                sta = s.s("STA"), std = s.s("STD"), eta = s.s("ETA"), etd = s.s("ETD"),
                delayArr = s.s("DARR"), delayDep = s.s("DDEP"), platform = s.s("PF"),
                distanceKm = s.s("DIST").toIntOrNull() ?: 0,
                arrived = s.flag("ISA"), departed = s.flag("ISD"),
                coachPosition = s.s("departureCoachPosition").ifEmpty { s.s("arrivalCoachPosition") },
                coachClasses = s.s("departureCoachClass").ifEmpty { s.s("arrivalCoachClass") },
            )
        }
        if (stops.isEmpty()) throw IrctcException(o.s("CPOS").ifEmpty { "No running information for this date yet." })
        return LiveStatus(
            trainNo = o.s("TN").ifEmpty { trainNo }, trainName = o.s("TNM"), trainNameHi = o.s("TNH"),
            startDate = o.s("STD").ifEmpty { startDate },
            position = o.s("CPOS"), lastUpdate = o.s("LUPDFULL").ifEmpty { o.s("LASTUPD") },
            lastStationSr = o.s("LSTNSR").toIntOrNull() ?: 0, lastStation = o.s("LSTN"),
            lastStationName = o.s("LSTNN"), lastEvent = o.s("LEVNT"),
            nextStation = o.s("NSTN"), nextStationName = o.s("NSTNN"),
            reportTime = o.s("LTIME").ifEmpty { o.s("LUPDT") },
            delayMin = o.s("LDEL"), totalKm = o.s("TTLDIST").toIntOrNull() ?: 0,
            coveredKm = o.s("LDSRC").toIntOrNull() ?: 0, reachedDestination = o.flag("isArrDSTN"),
            stops = stops,
            savedAt = o.optLong(SAVED_AT),
        )
    }
}

/**
 * Every station on the route, including ones the train passes without stopping.
 * NTES sends tokens like "12!MZP" or "12!MZP!MIRZAPUR"; returns serial -> (code, name).
 */
suspend fun NtesClient.fullRoute(trainNo: String, startDate: String, keep: Boolean = false): Map<Int, Pair<String, String>> {
    val query = "service=TrainRunningMob&subService=GetFullScheduleJson&trainNo=${NtesClient.safeValue(trainNo)}&startDate=${NtesClient.safeValue(startDate)}"
    val o = if (keep) callKept(query) else call(query)
    val arr = o.arr("stations")
    val out = LinkedHashMap<Int, Pair<String, String>>()
    for (i in 0 until arr.length()) {
        val parts = arr.optString(i).split("!")
        val sr = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: continue
        val code = parts.getOrNull(1)?.trim().orEmpty()
        if (code.isEmpty()) continue
        out[sr] = code to (parts.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() } ?: code)
    }
    return out
}

// ------------------------------------------------------------------ JSON helpers

internal fun JSONObject.s(key: String): String {
    val v = opt(key) ?: return ""
    if (v == JSONObject.NULL) return ""
    return v.toString().trim().let { if (it == "null") "" else it }
}

internal fun JSONObject.first(vararg keys: String): String {
    for (k in keys) s(k).let { if (it.isNotEmpty()) return it }
    return ""
}

internal fun JSONObject.flag(key: String): Boolean = when (val v = opt(key)) {
    is Boolean -> v
    is Number -> v.toInt() != 0
    is String -> v.equals("true", true) || v == "1" || v.equals("Y", true)
    else -> false
}

internal fun JSONObject.arr(key: String): JSONArray = optJSONArray(key) ?: JSONArray()

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
