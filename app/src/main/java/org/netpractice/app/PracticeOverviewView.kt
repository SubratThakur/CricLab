package org.netpractice.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

internal data class PracticeDetails(
    val types: PracticeShotTypes,
    val metrics: List<PracticeMetricGroup> = types.reviews.practiceMetrics()
)

/** Content of the practice screen. Only the wheel and its replay lists follow the score filter. */
internal class PracticeOverviewView(
    activity: Activity,
    private val stats: PracticeOverview,
    initialFilter: WheelGroup?,
    private val onFilter: (WheelGroup?) -> Unit,
    private val onReplay: (PracticeDelivery) -> Unit
) : LinearLayout(activity) {
    private val white = Color.rgb(244, 249, 245)
    private val muted = Color.rgb(171, 194, 194)
    private val lime = Color.rgb(197, 250, 103)
    private val panel = Color.rgb(19, 40, 45)
    private val total = stats.total
    private val ranking = column()
    private val directions = column()
    private val technique = column()
    private var picker: AlertDialog? = null

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }
    private fun row() = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun weight() = LayoutParams(0, -2, 1f)
    private fun space(top: Int = 0, sides: Int = 0) = LayoutParams(-1, -2).apply {
        setMargins(dp(sides), dp(top), dp(sides), 0)
    }
    private fun label(value: String, size: Int = 14, color: Int = muted, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun heading(value: String) = label(value, 20, white, true).apply {
        if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }

    private fun card() = column().apply {
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(panel)
        }
    }

    private fun View.action(description: String, run: () -> Unit) {
        contentDescription = description
        isFocusable = true
        minimumHeight = dp(48)
        val style = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        if (background == null) background = style.getDrawable(0)
        style.recycle()
        setOnClickListener { run() }
    }

    private fun balls(count: Int) = if (count == 1) "1 ball" else "$count balls"
    private fun runs(count: Int) = if (count == 1) "1 run" else "$count runs"
    private fun decimal(value: Double?) = value?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "—"

    init {
        orientation = VERTICAL
        setPadding(0, dp(4), 0, dp(32))
        addView(scorecard(), space(sides = 16))
        addWheel(initialFilter)
        addView(heading("Most played shots"), space(18, 18))
        addView(ranking, space(8, 16))
        if (total.totalBalls == 0) {
            ranking.addView(label("Shot counts appear after you label a shot or the app recognises one."))
        } else {
            ranking.addView(label("Reading shot labels…"))
            if (stats.shots.any { it.region != null }) {
                addView(heading("Shot direction"), space(24, 18))
                addView(directions, space(8, 16))
            }
            addBattingSummary()
            addView(technique, space(16, 16))
            addView(label("Totals exclude guest, match and field test sessions. Six legal balls make an over. " +
                "Strike rate uses bat runs per 100 known bat results. Average uses runs per dismissal.", 13),
                space(16, 18))
        }
    }

    private fun scorecard() = card().apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            Color.rgb(23, 63, 59), panel)).apply { cornerRadius = dp(22).toFloat() }
        fun metrics(vararg values: Pair<String, Any>) = row().apply {
            for ((name, value) in values) {
                addView(column().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    contentDescription = "$name, $value"
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
                    val color = if (name.endsWith("runs", ignoreCase = true)) lime else white
                    addView(label(value.toString(), 26, color, true).apply {
                        gravity = Gravity.CENTER
                        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                    })
                    addView(label(name).apply {
                        gravity = Gravity.CENTER
                        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                    })
                }, weight())
            }
        }
        addView(metrics("Runs" to (if (total.scoredBalls == 0) "—" else total.runs),
            "Overs" to total.overs, "Balls" to total.totalBalls))
        addView(View(context).apply { setBackgroundColor(0x334fc9ac) },
            LayoutParams(-1, dp(1)).apply { topMargin = dp(10) })
        addView(metrics("Fours" to total.fours, "Sixes" to total.sixes, "Outs" to total.wickets), space(10))
        val sessions = if (stats.sessions.size == 1) "1 session" else "${stats.sessions.size} sessions"
        addView(label("$sessions   ·   ${total.scoredBalls} scores   ·   ${stats.estimatedBalls} estimated", 13)
            .apply { gravity = Gravity.CENTER }, space(12))
    }

    private fun addWheel(initial: WheelGroup?) {
        val title = row()
        title.addView(heading("Wagon wheel"), weight())
        val all = label("", 15, lime, true).apply { gravity = Gravity.CENTER }
        if (stats.shots.isNotEmpty()) title.addView(all)
        addView(title, space(10, 18))
        val results = stats.shots.map { it.result }
        val wheel = WagonWheelView(context).apply {
            battingHand = stats.displayHand
            contentDescription = "Wagon wheel. ${wheelDirectionDescription(stats.displayHand)}"
            filter = initial.takeIf { results.isNotEmpty() }
            boundaryLabel = "BOUNDARY"
            showSectorShares = true
            fieldMeters = stats.sessions.map { it.boundaryMeters ?: DEFAULT_BOUNDARY_METERS }.distinct().singleOrNull()
            bind(100, emptyList(), stats.shots.map { it.shot }, results)
            if (stats.shots.any { it.region != null }) onShot = { angle, _ ->
                val name = cricketRegion(wheelAngle(angle, stats.displayHand))
                showShots(name, stats.wheelShots(filter, name))
            }
        }
        addView(wheel, LayoutParams(-1, dp(560)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        // A run correction alone has no angle. Keep every unresolved delivery
        // reachable here, even when the entire wheel has no drawable paths.
        val unplaced = stats.sessions.flatMap { session ->
            session.clips.indices.filter { i ->
                session.call(i) != BallCall.WIDE && session.shot(i) == null &&
                    session.scoring.edits[session.clips[i].name]?.name != "No shot"
            }.map { PracticeDelivery(session, it) }
        }
        if (unplaced.isNotEmpty()) addView(label(
            "Review ${balls(unplaced.size)} without a path  ›", 15, lime, true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            background = GradientDrawable().apply {
                setColor(Color.rgb(32,62,66))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.rgb(62,98,98))
            }
            action("Review ${balls(unplaced.size)} without a path") {
                chooseBall("Without a shot path", unplaced)
            }
        }, space(8, 16))
        if (results.isEmpty()) {
            val message = if (total.totalBalls == 0)
                "Record a nets session to see where you hit the ball. Guest, match and field test sessions stay separate."
            else "No shots plotted yet. Open a ball in replay to set its direction and distance."
            addView(label(message).apply { gravity = Gravity.CENTER }, space(8, 18))
            return
        }
        addView(wheelLegend(context, wheel, results) { group ->
            onFilter(group)
            val selected = stats.wheelShots(group)
            val name = group?.spoken ?: "All shots"
            all.text = if (selected.isEmpty()) "0 balls" else "${balls(selected.size)}  ›"
            all.action("Review ${balls(selected.size)}, $name") { showShots(name, selected) }
            all.isEnabled = selected.isNotEmpty()
            if (selected.isEmpty()) all.contentDescription = "$name, 0 balls"
            wheel.contentDescription = "$name, ${balls(selected.size)}, ${selected.count { it.region != null }} plotted. ${wheelDirectionDescription(stats.displayHand)} " +
                "Use Shot direction below to review each region."
            showDirections(selected, name)
        }, space(sides = 16))
    }

    private fun showDirections(shots: List<PracticeWheelShot>, filter: String) {
        directions.removeAllViews()
        val grouped = shots.groupBy { it.region ?: "No direction" }
        val hint = if (stats.mixedHands) " Both hands are aligned by off and leg side." else ""
        directions.addView(label("$filter · Tap a region or the wheel for replays. " +
            "The ring marks each session’s boundary.$hint", 13), space(sides = 2))
        val rows = card()
        val regions = if ("No direction" in grouped) cricketRegions + "No direction" else cricketRegions
        for (region in regions) {
            val entries = grouped[region].orEmpty()
            val active = entries.isNotEmpty()
            val count = balls(entries.size)
            val score = runs(entries.sumOf { it.result.toIntOrNull() ?: 0 })
            rows.addView(row().apply {
                addView(label(region, 15, if (active) white else muted, active), weight())
                addView(label(if (active) "$count   ·   $score   ›" else count, 14, if (active) lime else muted))
                if (active) action("$region, $count, $score. Review balls") { showShots(region, entries) }
                else minimumHeight = dp(34)
            }, space())
        }
        directions.addView(rows, space(10))
    }

    private fun showShots(title: String, shots: List<PracticeWheelShot>) {
        if (shots.isEmpty()) {
            Toast.makeText(context, "No shots in $title for this filter", Toast.LENGTH_SHORT).show()
            return
        }
        chooseBall(title, shots.map { PracticeDelivery(it.session, it.index) })
    }

    private fun chooseBall(title: String, entries: List<PracticeDelivery>) {
        // Only resolve video availability for the visible rows, even for an entire career.
        val adapter = object : ArrayAdapter<PracticeDelivery>(context, android.R.layout.simple_list_item_1, entries) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val (session, index) = entries[position]
                val result = session.displayResult(index) ?: "Unscored"
                val status = if (session.clips[index].isFile) "" else " · Video removed"
                val item = convertView as? LinearLayout ?: row().apply {
                    minimumHeight = dp(64)
                    setPadding(dp(18), dp(8), dp(18), dp(8))
                    addView(label("", 15, white, true), weight())
                    addView(label("", 15, lime, true).apply {
                        minWidth = dp(54)
                        gravity = Gravity.CENTER
                        setPadding(dp(8), dp(6), dp(8), dp(6))
                        background = GradientDrawable().apply {
                            setColor(Color.rgb(32, 62, 66))
                            cornerRadius = dp(10).toFloat()
                        }
                    }, LayoutParams(-2, -2).apply { marginStart = dp(8) })
                    addView(label("  ›", 18, muted, true))
                }
                (item.getChildAt(0) as TextView).text = "Ball ${index + 1}$status\n${session.title}"
                (item.getChildAt(1) as TextView).text = result
                item.contentDescription = "Ball ${index + 1}, $result$status, ${session.title}. Review ball"
                return item
            }
        }
        picker = AlertDialog.Builder(context).setTitle("$title · ${balls(entries.size)}")
            .setAdapter(adapter) { _, position -> onReplay(entries[position]) }
            .setNegativeButton("Back", null).show()
    }

    override fun onDetachedFromWindow() {
        picker?.dismiss()
        picker = null
        super.onDetachedFromWindow()
    }

    fun bindDetails(details: PracticeDetails?) {
        ranking.removeAllViews()
        technique.removeAllViews()
        if (details == null) {
            ranking.addView(label("Shot details are unavailable. Reopen the overview to try again."))
            return
        }
        val types = details.types
        val rows = card()
        val largest = types.families.firstOrNull()?.count ?: 0
        if (largest == 0) {
            rows.addView(label("Label your shots in Review balls to see which ones you play most."))
        }
        for (family in types.families) {
            val count = if (family.count == 1) "1 shot" else "${family.count} shots"
            val title = row().apply {
                addView(label(family.name, 16, white, true), weight())
                addView(label("$count  ›", 15, lime, true))
            }
            val track = row().apply {
                setBackgroundColor(Color.rgb(38, 66, 68))
                weightSum = largest.toFloat()
                addView(View(context).apply { setBackgroundColor(lime) }, LayoutParams(0, dp(5), family.count.toFloat()))
            }
            rows.addView(column().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(title, space())
                addView(track, space(6))
                action("${family.name}, $count. ${family.confirmed} confirmed, ${family.estimated} estimated. Review balls") {
                    chooseBall(family.name, family.deliveries)
                }
            }, space())
        }
        rows.addView(label("${types.confirmed} confirmed   ·   ${types.estimated} estimated   ·   ${types.unclassified} unclassified", 13),
            space(10))
        ranking.addView(rows)
        technique.addView(TechniqueCards(context, details.metrics))
    }

    private fun addBattingSummary() {
        val results = stats.shots.map { it.result }
        val dots = results.count { it == "0" }
        addView(card().apply {
            addView(heading("Scoring shots"))
            addView(AnalysisBars(context, listOf("Dots" to dots, "1–3" to results.count { it in WheelGroup.RUNS.results },
                "Fours" to total.fours, "Sixes" to total.sixes, "Outs" to total.wickets)), space(10))
        }, space(16, 16))
        addView(card().apply {
            addView(heading("Batting summary"))
            fun stat(name: String, value: String) {
                addView(row().apply {
                    addView(label(name), weight())
                    addView(label(value, 15, white, true))
                }, space(10))
            }
            val boundaries = 4 * total.fours + 6 * total.sixes
            val aerial = stats.shots.count { it.shot.aerial }
            stat("Strike rate", decimal(stats.strikeRate))
            stat("Average", if (total.wickets == 0) "—" else decimal(total.runs.toDouble() / total.wickets))
            stat("Runs from boundaries", if (total.runs == 0) "—" else "${decimal(100.0 * boundaries / total.runs)}%")
            stat("Grounded / aerial", "${results.size - aerial} / $aerial")
            stat("Unscored balls", (total.totalBalls - total.scoredBalls).toString())
            if (total.extras > 0) addView(label(total.extraSummary, 14, white), space(10))
            addView(heading("Batting hand"), space(20))
            stats.sessions.groupBy { it.hand }.forEach { (hand, sessions) ->
                val score = practiceTotals(sessions)
                stat(hand?.label ?: "Earlier sessions", "${score.runs}/${score.wickets}   ·   ${score.overs} overs")
            }
        }, space(16, 16))
    }
}

internal fun practiceTechniqueCards(context: Context, reviews: List<ShotReview>): LinearLayout =
    TechniqueCards(context, reviews.practiceMetrics())

private class TechniqueCards(context: Context, groups: List<PracticeMetricGroup>) : LinearLayout(context) {
    private fun dp(size: Int) = (size * resources.displayMetrics.density + .5f).toInt()
    private val white = Color.rgb(244, 249, 245)
    private val muted = Color.rgb(171, 194, 194)
    private val lime = Color.rgb(197, 250, 103)

    private fun box(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun label(value: String, size: Int, color: Int) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (color != muted) setTypeface(typeface, Typeface.BOLD)
    }

    init {
        orientation = VERTICAL
        background = box(Color.rgb(19, 40, 45), 18)
        setPadding(dp(12), dp(14), dp(12), dp(14))
        addView(label("Timing, flight and power", 20, white).apply {
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        })
        for (group in groups) {
            addView(label(group.title, 15, white).apply {
                setPadding(0, dp(14), 0, dp(6))
                if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            })
            val row = MetricRow(context)
            for (metric in group.metrics) {
                val sample = metric.sampleSize?.let { if (it == 1) "1 ball" else "$it balls" }
                val reading = if (sample == null) metric.value.toString() else "${metric.value} out of 100, $sample"
                row.addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                    background = box(Color.rgb(32, 62, 66), 12)
                    contentDescription = "${group.title}, ${metric.label}, $reading"
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
                    fun line(value: String, size: Int, color: Int) {
                        addView(label(value, size, color).apply {
                            gravity = Gravity.CENTER
                            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                        })
                    }
                    line(metric.value.toString(), 23, lime)
                    line(metric.label, 14, white)
                    if (sample != null) line(sample, 13, muted)
                }, LayoutParams(0, -2, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            }
            addView(row, LayoutParams(-1, -2))
        }
        val note = if (groups.isEmpty()) "No timing, flight or power readings yet."
            else "Includes estimates and edits. Missing readings are excluded."
        addView(label(note, 13, muted).apply { setPadding(0, dp(12), 0, 0) })
    }

    // Use actual text widths so a narrow dialog or large system font never splits a label.
    private class MetricRow(context: Context) : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val natural = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            var widest = 0
            for (i in 0 until childCount) {
                val tile = getChildAt(i)
                tile.measure(natural, natural)
                val params = tile.layoutParams as LayoutParams
                widest = maxOf(widest, tile.measuredWidth + params.leftMargin + params.rightMargin)
            }
            val stack = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED &&
                widest * childCount > MeasureSpec.getSize(widthMeasureSpec)
            orientation = if (stack) VERTICAL else HORIZONTAL
            for (i in 0 until childCount) {
                val params = getChildAt(i).layoutParams as LayoutParams
                params.width = if (stack) LayoutParams.MATCH_PARENT else 0
                params.weight = if (stack) 0f else 1f
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
}
