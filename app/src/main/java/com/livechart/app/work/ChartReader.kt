package com.livechart.app.work

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.content.Context
import com.livechart.app.data.Composition
import com.livechart.app.data.IrctcClient
import com.livechart.app.data.IrctcException
import com.livechart.app.data.Schedule
import com.livechart.app.ui.BerthHit
import com.livechart.app.ui.BerthKind
import com.livechart.app.ui.ChartCache
import com.livechart.app.ui.ChartEngine
import com.livechart.app.ui.ComfortPref
import com.livechart.app.ui.Lang
import com.livechart.app.ui.SavedChart
import com.livechart.app.ui.berthKind
import com.livechart.app.ui.berthLetter
import com.livechart.app.ui.hitsOf
import com.livechart.app.ui.withArgs
import com.livechart.app.domain.classRank
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Chart reading for background work (chart alerts, seat watches, PNR follow-up). It works like the seat screens:
 * a saved chart that is still the newest is used as it is, a saved chart missing some classes gets only those, and
 * a newer chart is read and saved. Opening the journey in the app is then instant.
 */
object ChartReader {

    data class Outcome(
        val schedule: Schedule,
        val boardIdx: Int,
        val destIdx: Int,
        /** Null when the train has none of the classes asked for. */
        val saved: SavedChart?,
        /** Every vacant berth on the stretch in the classes that were read. */
        val hits: List<BerthHit>,
        /** True when IRCTC was read now (not only the saved copy used). */
        val readNow: Boolean,
    )

    /** Chart times and charting station: the same key means the same chart. */
    fun chartKey(c: Composition) = "${c.chartOneDate.orEmpty()}|${c.chartTwoDate.orEmpty()}|${c.remote.uppercase()}"

    /**
     * `want` = classes to read (null = every class). `known` = the composition already fetched, which saves a request.
     * Throws [IrctcException] when the chart is not out or could not be read.
     */
    suspend fun ensure(
        ctx: Context, irctc: IrctcClient, trainNo: String, date: LocalDate, from: String, to: String,
        want: Set<String>?, known: Composition? = null,
    ): Outcome {
        val s = irctc.schedule(trainNo)
        val b = s.stations.indexOfFirst { it.code == from }
        val d = s.stations.indexOfFirst { it.code == to }
        if (b < 0 || d <= b) throw IrctcException("Stations not on this train's route")
        val comp = known ?: irctc.composition(trainNo, date.toString(), from)
        val stretch = Triple(ChartEngine.stationIndex(s), b, d)
        val trainClasses = comp.coaches.map { it.cls }.toSet()
        val asked = want?.map { it.uppercase() }?.toSet()?.intersect(trainClasses)
        if (asked != null && asked.isEmpty()) return Outcome(s, b, d, null, emptyList(), readNow = false)
        val now = System.currentTimeMillis()
        val saved = ChartCache.get(ctx, trainNo, date, from)
        var readNow = true
        val sv: SavedChart = if (saved != null && ChartCache.sameChart(comp, saved.comp)) {
            if (saved.covers(asked)) {
                readNow = false
                ChartCache.touch(ctx, saved)
            } else {
                // Same chart, but some classes asked for now were not read before: read only those and add them.
                val missing = saved.missing(asked)
                val more = ChartEngine.read(irctc, trainNo, date, from, saved.read.chartType, missing, saved.comp, stretch = stretch)
                val merged = ChartEngine.merge(saved.read, more, missing)
                val classes = saved.classes?.plus(missing)?.takeIf { !it.containsAll(saved.trainClasses) }
                saved.copy(read = merged, classes = classes, checkedAt = now).also { ChartCache.put(ctx, it) }
            }
        } else {
            var read = ChartEngine.read(irctc, trainNo, date, from, 0, asked, comp, stretch = stretch)
            if (saved != null) read = ChartCache.fillGaps(read, saved.read)
            if (ChartEngine.empty(read, asked)) throw IrctcException("IRCTC did not return vacancy data.")
            val classes = asked?.takeIf { !it.containsAll(trainClasses) }
            SavedChart(trainNo, date.toString(), from, read, classes, now, now).also { ChartCache.put(ctx, it) }
        }
        val hits = withContext(Dispatchers.Default) { hitsOf(sv.read, s, b, d) }
        // Keep a snapshot like the seat screen does, so "What changed" can compare charts read in the background.
        if (readNow) safely {
            val (vac, _) = ChartEngine.vacancies(sv.read, s)
            com.livechart.app.data.HistoryStore(ctx).add(
                trainNo, sv.comp.trainStartDate, from,
                com.livechart.app.data.Snapshot(sv.scannedAt, sv.read.chartType, sv.comp.remote,
                    vac.map { "${it.cls}|${it.coach}|${it.berthNo}|${s.stations[it.fromIdx].code}|${s.stations[it.toIdx].code}" }.toSet()),
            )
        }
        return Outcome(s, b, d, sv, hits, readNow)
    }

    /** Berths free now that were not before (first), and berths free before that are taken now (second). */
    fun diff(old: List<BerthHit>, new: List<BerthHit>): Pair<List<BerthHit>, List<BerthHit>> {
        fun k(h: BerthHit) = "${h.cls}|${h.coach}|${h.no}"
        val o = old.map { k(it) }.toSet()
        val n = new.map { k(it) }.toSet()
        return new.filter { k(it) !in o } to old.filter { k(it) !in n }
    }

    /** Berths that suit the comfort choice. */
    fun matching(hits: List<BerthHit>, c: ComfortPref) = hits.filter { c.allowsClass(it.cls) && c.allowsBerth(it.code) && (!c.wholeOnly || it.whole) }

    fun isLower(code: String) = berthKind(code).let { it == BerthKind.Lower || it == BerthKind.SideLower }

    /** "15 free on your stretch · 9 the whole way · 3 lower · 3A 6, SL 9" for a notification. */
    fun summary(hits: List<BerthHit>, hi: Boolean): String {
        fun t(x: String) = Lang.t(hi, x)
        if (hits.isEmpty()) return t("No berth is free on your stretch in this chart.")
        val whole = hits.count { it.whole }
        val lower = hits.count { isLower(it.code) }
        val byClass = hits.groupBy { it.cls }.entries.sortedBy { classRank(it.key) }.joinToString(", ") { "${it.key} ${it.value.size}" }
        return listOfNotNull(
            t("{0} free on your stretch").withArgs("${hits.size}"),
            if (whole > 0) t("{0} the whole way").withArgs("$whole") else t("none the whole way"),
            if (lower > 0) t("{0} lower").withArgs("$lower") else null,
            byClass,
        ).joinToString(" · ")
    }

    /** "B2 17 L (3A)" lines for the first few berths, whole-way berths first. */
    fun berthLines(hits: List<BerthHit>, max: Int, hi: Boolean): String {
        val list = hits.sortedWith(compareBy({ if (it.whole) 0 else 1 }, { if (isLower(it.code)) 0 else 1 }))
        val lines = list.take(max).map { h ->
            "${h.coach} ${h.no} ${berthLetter(h.code)} (${h.cls})" +
                if (h.whole) " · " + Lang.t(hi, "whole way") else " · " + h.stretches.joinToString(", ") { "${it.first}→${it.second}" }
        }
        val more = list.size - max
        return (lines + if (more > 0) listOf("+$more " + Lang.t(hi, "more")) else emptyList()).joinToString("\n")
    }
}
