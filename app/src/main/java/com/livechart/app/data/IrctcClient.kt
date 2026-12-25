package com.livechart.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Client for the public IRCTC "Reservation Charts" endpoints
 * (the same ones used by https://www.irctc.co.in/online-charts/).
 */
class IrctcClient(context: Context) {

    companion object {
        const val BASE = "https://www.irctc.co.in"
        private const val UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private val JSON_TYPE = "application/json".toMediaType()
    }

    private val appContext = context.applicationContext
    private val bridge = WebBridge(appContext)

    /**
     * Until when requests go through the WebView. A firewall refusal (HTTP 403) switches for 30 minutes; a network
     * error only for 2 minutes, so one bad moment does not make every later request slow.
     */
    @Volatile
    private var bridgeUntil = 0L
    private val useBridge get() = System.currentTimeMillis() < bridgeUntil

    /** Frees the WebView, if one was made. Call when a short-lived client (for example in the worker) is done. */
    fun close() = bridge.close()

    // callTimeout caps a whole request, so a server that answers byte by byte cannot hold a scan forever.
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 8 })
        .build()

    private fun isBlocked(r: HttpResult) =
        r.status == 403 || r.status < 0 || r.body.contains("Access Denied", ignoreCase = true)

    /** Called before each retry with (attempt 1..3, reason), so screens can show "Retrying (1 of 3)…". */
    @Volatile
    var onRetry: ((Int, String) -> Unit)? = null

    /**
     * A retry listener for one read only (two trains read at once on the same client each get their own), carried in
     * the coroutine: `withContext(IrctcClient.Retries { n, why -> … }) { … }`.
     */
    class Retries(val f: (Int, String) -> Unit) : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<Retries>
    }

    /**
     * Up to 3 retries (4 attempts) with 1.5 s, 3 s, 6 s waits for network errors,
     * timeouts, empty or non-JSON replies and HTTP 5xx. A 403 from IRCTC's firewall
     * or a real IRCTC message ("Chart not prepared") is not retried.
     */
    private suspend fun send(method: String, path: String, extraHeaders: Map<String, String>, body: String?): String {
        var last: IrctcException? = null
        for (attempt in 0..3) {
            if (attempt > 0) {
                (kotlin.coroutines.coroutineContext[Retries]?.f ?: onRetry)?.invoke(attempt, last?.message ?: "")
                kotlinx.coroutines.delay(1500L shl (attempt - 1))
            }
            try {
                val text = sendOnce(method, path, extraHeaders, body)
                val t = text.trimStart()
                if (t.isEmpty() || (!t.startsWith("{") && !t.startsWith("[") && !t.startsWith("\""))) {
                    last = IrctcException("IRCTC sent an unexpected reply. Try again in a minute.")
                    continue
                }
                return text
            } catch (e: RetryableException) {
                last = IrctcException(e.message ?: "IRCTC is slow to respond.")
            }
        }
        throw last ?: IrctcException("Could not reach IRCTC.")
    }

    private class RetryableException(msg: String) : Exception(msg)

    private suspend fun sendOnce(method: String, path: String, extraHeaders: Map<String, String>, body: String?): String {
        val url = BASE + path
        val headers = buildMap {
            put("Accept", "application/json, text/plain, */*")
            if (body != null) put("Content-Type", "application/json")
            putAll(extraHeaders)
        }
        var result: HttpResult? = null
        if (!useBridge) {
            result = try {
                direct(method, url, headers, body)
            } catch (e: IOException) {
                null
            }
            if (result == null) bridgeUntil = System.currentTimeMillis() + 2 * 60_000L
            else if (isBlocked(result)) bridgeUntil = System.currentTimeMillis() + 30 * 60_000L
        }
        if (useBridge) {
            result = try {
                bridge.fetch(method, url, headers, body)
            } catch (e: Exception) { e.rethrowIfCancelled();
                throw RetryableException("Could not reach IRCTC. Check your internet connection and try again.")
            }
        }
        val r = result!!
        if (r.status >= 500 || r.status < 0) throw RetryableException("IRCTC is slow to respond (HTTP ${r.status}).")
        if (isBlocked(r)) {
            throw IrctcException(
                "IRCTC refused the request (HTTP ${r.status}). IRCTC only allows Indian networks: " +
                    "turn off any VPN and use Indian mobile data or Wi-Fi."
            )
        }
        return r.body
    }

    /**
     * One HTTP request. It is asynchronous, so cancelling the coroutine (Stop, a time limit, leaving the screen)
     * cancels the request at once instead of waiting for a slow server.
     */
    private suspend fun direct(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult =
        kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            val builder = Request.Builder().url(url)
                .header("User-Agent", UA)
                .header("Origin", BASE)
                .header("Referer", "$BASE/online-charts/")
                .header("Accept-Language", "en-IN,en;q=0.9")
            headers.forEach { (k, v) -> builder.header(k, v) }
            if (method == "POST") builder.post((body ?: "{}").toRequestBody(JSON_TYPE)) else builder.get()
            val call = http.newCall(builder.build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) {
                    if (cont.isActive) cont.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    val r = try {
                        response.use { HttpResult(it.code, it.body?.string().orEmpty()) }
                    } catch (e: IOException) {
                        if (cont.isActive) cont.resumeWith(Result.failure(e))
                        return
                    }
                    if (cont.isActive) cont.resumeWith(Result.success(r))
                }
            })
        }

    private fun parseObject(text: String, what: String): JSONObject {
        val obj = try {
            JSONObject(text)
        } catch (e: Exception) { e.rethrowIfCancelled();
            throw IrctcException("IRCTC sent an unexpected reply for $what. Try again in a minute.")
        }
        val err = obj.optString("error").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("errorMessage").takeIf { it.isNotBlank() && it != "null" }
        if (err != null) throw IrctcException(err)
        return obj
    }

    // ---------------------------------------------------------------- train list

    private val trainListFile = File(appContext.filesDir, "train_list.txt")

    /** Train list, refreshed at most every 20 hours so new special trains show up daily. */
    suspend fun trainList(force: Boolean = false): List<TrainListItem> {
        val cached = withContext(Dispatchers.IO) {
            if (!force && trainListFile.exists() && System.currentTimeMillis() - trainListFile.lastModified() < 20L * 3600 * 1000) {
                trainListFile.readText()
            } else null
        }
        val text = cached ?: send("GET", "/eticketing/trainList", emptyMap(), null).also { body ->
            withContext(Dispatchers.IO) { safely { trainListFile.writeText(body) } }
        }
        val out = LinkedHashMap<String, TrainListItem>()
        Regex("""(\d{4,5})\s*-\s*([^",\]\n\r]+)""").findAll(text).forEach { m ->
            val no = m.groupValues[1]
            if (no !in out) out[no] = TrainListItem(no, m.groupValues[2].trim())
        }
        val list = out.values.toList()
        if (cached == null) safely { lastNewSpecials = TrainAlerts.updateSpecials(appContext, list) }
        return list
    }

    /** Special trains that appeared in the latest download. */
    @Volatile
    var lastNewSpecials: List<TrainListItem> = emptyList()
        private set

    // ---------------------------------------------------------------- schedule

    private val scheduleDir = File(appContext.filesDir, "schedules").apply { mkdirs() }

    /**
     * Train route. Cached on the phone for 3 days (routes rarely change), and the
     * cached copy is used if IRCTC fails, so repeated searches are fast.
     */
    suspend fun schedule(trainNo: String, force: Boolean = false): Schedule {
        val f = File(scheduleDir, "$trainNo.json")
        val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < 3L * 24 * 3600 * 1000
        if (!force && fresh) safely { return parseSchedule(trainNo, withContext(Dispatchers.IO) { f.readText() }) }
        // Offline: the saved route at once, instead of four failed attempts and the WebView.
        if (f.exists() && !Net.online(appContext)) safely { return parseSchedule(trainNo, withContext(Dispatchers.IO) { f.readText() }) }
        val text = try {
            send(
                "GET",
                "/eticketing/protected/mapps1/trnscheduleenquiry/$trainNo",
                mapOf("greq" to System.currentTimeMillis().toString(), "bmirak" to "webbm"),
                null,
            )
        } catch (e: IrctcException) {
            if (f.exists()) return parseSchedule(trainNo, withContext(Dispatchers.IO) { f.readText() })
            throw e
        }
        val s = parseSchedule(trainNo, text)
        withContext(Dispatchers.IO) { safely { f.writeText(text) } }
        return s
    }

    private fun parseSchedule(trainNo: String, text: String): Schedule {
        val obj = parseObject(text, "train route")
        val arr = obj.optJSONArray("stationList") ?: JSONArray()
        val stations = (0 until arr.length()).mapNotNull { i ->
            val s = arr.getJSONObject(i)
            val code = s.optString("stationCode").trim()
            if (code.isEmpty()) null else Station(
                code = code,
                name = s.optString("stationName", code).trim(),
                arrival = s.optString("arrivalTime").trim(),
                departure = s.optString("departureTime").trim(),
                day = s.optString("dayCount").trim().toIntOrNull() ?: 1,
                distanceKm = s.optString("distance").trim(),
            )
        }
        if (stations.size < 2) throw IrctcException("No route found for train $trainNo.")
        val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").map { d ->
            obj.optString("trainRunsOn$d").trim().let { it.equals("Y", true) || it == "1" || it.equals("true", true) }
        }
        return Schedule(trainNo, obj.optString("trainName").trim(), stations, days.takeIf { it.any { b -> b } })
    }

    // ---------------------------------------------------------------- chart

    suspend fun composition(trainNo: String, jDate: String, boarding: String): Composition {
        val body = JSONObject().put("trainNo", trainNo).put("jDate", jDate).put("boardingStation", boarding).toString()
        val obj = parseObject(send("POST", "/online-charts/api/trainComposition", emptyMap(), body), "train composition")
        val cdd = obj.optJSONArray("cdd") ?: JSONArray()
        val coaches = (0 until cdd.length()).map { i ->
            val c = cdd.getJSONObject(i)
            Coach(
                name = c.optString("coachName").trim(),
                cls = c.optString("classCode").trim(),
                positionFromEngine = c.optInt("positionFromEngine", 0),
            )
        }.filter { it.name.isNotEmpty() && it.cls.isNotEmpty() }
        if (coaches.isEmpty()) throw IrctcException("Chart not prepared yet for this train, date and boarding station.")
        fun str(k: String) = obj.optString(k).trim().takeIf { it.isNotEmpty() && it != "null" }
        return Composition(
            trainNo = str("trainNo") ?: trainNo,
            trainName = str("trainName") ?: "",
            from = str("from") ?: boarding,
            to = str("to") ?: "",
            trainStartDate = str("trainStartDate")?.take(10) ?: jDate,
            remote = str("remote") ?: boarding,
            nextRemote = str("nextRemote"),
            chartOneDate = str("chartOneDate"),
            chartTwoDate = str("chartTwoDate"),
            coaches = coaches,
        )
    }

    suspend fun vacantBerths(trainNo: String, boarding: String, comp: Composition, cls: String, chartType: Int): List<VacantRow> {
        val body = JSONObject()
            .put("trainNo", trainNo)
            .put("boardingStation", boarding)
            .put("remoteStation", comp.remote)
            .put("trainSourceStation", comp.from)
            .put("jDate", comp.trainStartDate)
            .put("cls", cls)
            .put("chartType", chartType)
            .toString()
        val obj = parseObject(send("POST", "/online-charts/api/vacantBerth", emptyMap(), body), "vacant berths ($cls)")
        val vbd = obj.optJSONArray("vbd") ?: JSONArray()
        return (0 until vbd.length()).mapNotNull { i ->
            val v = vbd.getJSONObject(i)
            val coach = v.optString("coachName").trim()
            val from = v.optString("from").trim()
            val to = v.optString("to").trim()
            if (coach.isEmpty() || from.isEmpty() || to.isEmpty()) null else VacantRow(
                coach = coach,
                cls = cls,
                berthNo = v.optInt("berthNumber", v.optInt("berthNo", 0)),
                berthCode = v.optString("berthCode").trim(),
                cabin = v.optString("cabinCoupe").trim().takeIf { it.isNotEmpty() && it != "null" },
                from = from,
                to = to,
            )
        }
    }

    /** Full chart of one coach: every berth with its booked and free segments. */
    suspend fun coachLayout(trainNo: String, boarding: String, comp: Composition, coach: String, cls: String): List<CoachBerth> {
        val body = JSONObject()
            .put("trainNo", trainNo)
            .put("boardingStation", boarding)
            .put("remoteStation", comp.remote)
            .put("trainSourceStation", comp.from)
            .put("jDate", comp.trainStartDate)
            .put("coach", coach)
            .put("cls", cls)
            .toString()
        val obj = parseObject(send("POST", "/online-charts/api/coachComposition", emptyMap(), body), "coach $coach")
        val bdd = obj.optJSONArray("bdd") ?: JSONArray()
        return (0 until bdd.length()).mapNotNull { i ->
            val b = bdd.optJSONObject(i) ?: return@mapNotNull null
            val bsd = b.optJSONArray("bsd") ?: JSONArray()
            val segs = (0 until bsd.length()).mapNotNull { k ->
                val g = bsd.optJSONObject(k) ?: return@mapNotNull null
                BerthSegment(g.optString("from").trim(), g.optString("to").trim(), g.optString("quota").trim().takeIf { it != "null" }.orEmpty(), g.optBoolean("occupancy", true))
            }
            val no = b.optInt("berthNo", b.optInt("berthNumber", 0))
            if (no <= 0) null else CoachBerth(
                berthNo = no,
                code = b.optString("berthCode").trim(),
                cabin = (b.optString("cabinCoupeNameNo").ifBlank { b.optString("cabinCoupe") }).trim().takeIf { it.isNotEmpty() && it != "null" },
                enabled = b.opt("enable").let { it == null || it == JSONObject.NULL || it == true || it == 1 || it.toString().equals("true", true) || it.toString() == "1" },
                segments = segs,
            )
        }.sortedBy { it.berthNo }
    }

    // ---------------------------------------------------------------- IRCTC train search (website flow, no login)

    private fun webHeaders(referer: String) = mapOf(
        "bmirak" to "webbm",
        "bmiyek" to "B11ED054E77AB69A20F8F2B397EDE8BE",
        "greq" to "${System.currentTimeMillis()}:${java.util.UUID.randomUUID()}",
        "content-language" to "en",
        "Referer" to "$BASE$referer",
    )

    /** Trains between two stations for a date, as the IRCTC website shows them. */
    suspend fun trainsBetween(from: String, to: String, date: java.time.LocalDate): List<IrcTrain> {
        val body = JSONObject()
            .put("concessionBooking", false).put("srcStn", from).put("destStn", to).put("jrnyClass", "")
            .put("jrnyDate", date.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)).put("quotaCode", "GN")
            .put("currentBooking", "false").put("flexiFlag", false).put("handicapFlag", false).put("ticketType", "E")
            .put("loyaltyRedemptionBooking", false).put("ftBooking", false).toString()
        val obj = parseObject(send("POST", "/eticketing/protected/mapps1/altAvlEnq/TC", webHeaders("/nget/train-search"), body), "train search")
        val arr = obj.optJSONArray("trainBtwnStnsList") ?: JSONArray()
        val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        return (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            fun list(k: String) = t.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() } } ?: emptyList()
            IrcTrain(
                number = t.optString("trainNumber").trim(), name = t.optString("trainName").trim(),
                from = t.optString("fromStnCode").trim(), to = t.optString("toStnCode").trim(),
                dep = t.optString("departureTime").trim(), arr = t.optString("arrivalTime").trim(),
                duration = t.optString("duration").trim(), distanceKm = t.optString("distance").trim().toIntOrNull() ?: 0,
                runs = days.map { d -> t.optString("running$d").trim().equals("Y", true) },
                classes = list("avlClasses"), types = list("trainType"),
            )
        }.filter { it.number.isNotEmpty() }
    }

    /** Fare and seat availability for one train and class (IRCTC website flow). */
    suspend fun fare(trainNo: String, date: java.time.LocalDate, from: String, to: String, cls: String, quota: String = "GN"): FareInfo {
        val d = date.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
        val body = JSONObject()
            .put("paymentFlag", "N").put("concessionBooking", false).put("ftBooking", false).put("loyaltyRedemptionBooking", false)
            .put("ticketType", "E").put("quotaCode", quota).put("moreThanOneDay", true).put("returnJourney", false)
            .put("trainNumber", trainNo).put("fromStnCode", from).put("toStnCode", to).put("isLogedinReq", false)
            .put("journeyDate", d).put("classCode", cls).toString()
        val obj = parseObject(
            send("POST", "/eticketing/protected/mapps1/avlFarenquiry/$trainNo/$d/$from/$to/$cls/$quota/N", webHeaders("/nget/booking/train-list"), body),
            "fare",
        )
        val first = obj.optJSONArray("avlDayList")?.optJSONObject(0)
        return FareInfo(
            totalFare = obj.optString("totalFare").trim().takeIf { it.isNotEmpty() && it != "null" && it != "0" } ?: "",
            status = first?.optString("availablityStatus")?.trim().orEmpty(),
            date = first?.optString("availablityDate")?.trim().orEmpty(),
        )
    }
}
