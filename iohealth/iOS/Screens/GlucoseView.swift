import Charts
import SwiftUI

/// Blood glucose over a period: the averages and the time in range, the readings with other metrics and the workouts
/// beside them, the daily pattern, the time in range per day, and how glucose moves around workouts and meals.
struct GlucoseView: View {
    @EnvironmentObject private var model: HealthModel
    @State private var range = "14"
    @State private var overlays: [String] = []
    @State private var withWorkouts = true

    static let ranges = [("1", "24 hours"), ("3", "3 days"), ("7", "7 days"), ("14", "14 days"), ("30", "30 days"), ("90", "90 days"), ("365", "1 year")]
    /// What can be drawn below the readings.
    static let overlayTypes = ["heart_rate", "step_count", "active_energy_burned", "dietary_carbohydrates", "insulin_delivery", "apple_exercise_time",
                               "heart_rate_variability_sdnn", "respiratory_rate", "body_mass"]

    var body: some View {
        let s = model.settings
        let ask = GlucoseAsk(range: range, low: s.glucoseLow, high: s.glucoseHigh, workouts: s.sectionOn("workouts"))
        Page {
            if !model.ready {
                if model.problem == nil { ProgressView().frame(maxWidth: .infinity, minHeight: 200) }
            } else if !model.has("blood_glucose") {
                Card {
                    EmptyNote("No blood glucose readings yet. Turn on Blood Glucose under Data types on the iPhone that syncs (CGM apps such as Dexcom, Libre or a meter app write it to Health), then sync.")
                }
            } else {
                HStack {
                    Picker("Period", selection: $range) {
                        ForEach(GlucoseView.ranges, id: \.0) { r in Text(r.1).tag(r.0) }
                    }
                    .pickerStyle(.menu)
                    Spacer(minLength: 8)
                    Picker("Unit", selection: unit) {
                        Text("mg/dL").tag("mg/dL")
                        Text("mmol/L").tag("mmol/L")
                    }
                    .pickerStyle(.segmented)
                    .fixedSize()
                }
                Loaded(ask, load: { try await ask.read($0) }) { got in
                    GlucosePage(ask: ask, got: got, overlays: $overlays, withWorkouts: $withWorkouts)
                }
            }
        }
        .navigationTitle("Blood glucose")
    }

    /// The unit shown, kept with the account as Settings › Health keeps it.
    private var unit: Binding<String> {
        Binding(get: { Fmt.gUnit }, set: { v in Task { await model.save(["glucoseUnit": v]) } })
    }
}

struct GlucoseAsk: Hashable {
    var range: String
    var low: Double
    var high: Double
    var workouts: Bool

    var days: Int { Int(range) ?? 14 }
    /// What an overlay is grouped by over this period.
    var bucket: String { days <= 3 ? "raw" : days <= 30 ? "hour" : "day" }

    struct Got {
        var g: GlucoseReply
        var workouts: [Workout]
        /// The period, in seconds.
        var from: Double
        var to: Double
    }

    func read(_ api: HealthAPI) async throws -> Got {
        let now = Date().timeIntervalSince1970
        let first = Fmt.daysAgo(days - 1)
        async let g = api.glucose(from: days == 1 ? String(Int(now - 86400)) : first, to: Fmt.today, low: low, high: high)
        let ws = workouts ? ((try? await api.workouts(from: Fmt.daysAgo(days), to: Fmt.today)) ?? []) : []
        let from = days == 1 ? now - 86400 : (Fmt.day(first)?.timeIntervalSince1970 ?? now - Double(days) * 86400)
        return Got(g: try await g, workouts: ws.filter { $0.end >= from }, from: from, to: now)
    }
}

private struct GlucosePage: View {
    @EnvironmentObject private var model: HealthModel
    var ask: GlucoseAsk
    var got: GlucoseAsk.Got
    @Binding var overlays: [String]
    @Binding var withWorkouts: Bool
    @State private var cursor: Date?

    var body: some View {
        let g = got.g
        if g.stats.readings == 0 {
            Card { EmptyNote("No readings in this period.") }
        } else {
            let cgm = g.stats.perDay > 50
            Group {
                summary(g, cgm)
                readings(g, cgm)
                if ask.days >= 3 {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 320), spacing: 14, alignment: .top)], spacing: 14) {
                        Card("Daily pattern") {
                            if g.agp.count > 3 { DailyPattern(bins: g.agp, target: g.target) } else { EmptyNote("Not enough readings for a daily pattern.") }
                            Text("Every day of the period folded onto one: the median line, and the bands that hold half and nine tenths of the readings, per 15 minutes" + (cgm ? "." : ". With finger-prick readings only, the bands are rough."))
                                .font(.caption).foregroundStyle(.secondary)
                        }
                        Card("Time in range per day") { RangeDays(days: g.days) }
                    }
                }
                if cgm && ask.days >= 3 {
                    GlucoseAround(readings: g.readings, workouts: got.workouts, from: got.from, to: got.to, carbs: model.has("dietary_carbohydrates"))
                }
                if !cgm { latest(g) }
            }
            .onAppear { model.noteGlucoseUnit(g.recordedUnit) }
        }
    }

    private func summary(_ g: GlucoseReply, _ cgm: Bool) -> some View {
        let st = g.stats
        return Card {
            StatGrid {
                Stat("Average", Fmt.g(st.mean), Fmt.gUnit)
                Stat("GMI (est. A1c)", Fmt.num(st.gmi, 1), "%")
                Stat("Time in range", Fmt.pct(st.ranges.inRange))
                Stat("Below range", Fmt.pct(st.ranges.low + st.ranges.veryLow))
                Stat("Above range", Fmt.pct(st.ranges.high + st.ranges.veryHigh))
                Stat("Variability (CV)", Fmt.num(st.cv, 1), "%")
                Stat("Std deviation", Fmt.g(st.sd), Fmt.gUnit)
                Stat("Lows ≥ 15 min", Fmt.num(Double(st.lows)))
                Stat("Lowest / highest", "\(Fmt.g(st.min)) / \(Fmt.g(st.max))")
                Stat("Readings", Fmt.num(Double(st.readings)), cgm && ask.days >= 3 ? "\(Fmt.num(st.perDay))/day" : "")
            }
            RangeBar(ranges: st.ranges)
            RangeLegend(ranges: st.ranges, target: g.target)
            Text("Targets: time in range above 70 %, below range under 4 %, CV at or under 36 %. GMI estimates HbA1c from the average and needs about 14 days of CGM data to mean much. Target range \(Fmt.g(g.target.first ?? 70))–\(Fmt.g(g.target.last ?? 180)) \(Fmt.gUnit) (change it in Settings).")
                .font(.caption).foregroundStyle(.secondary)
        }
    }

    private func readings(_ g: GlucoseReply, _ cgm: Bool) -> some View {
        let domain = Date(timeIntervalSince1970: got.from)...Date(timeIntervalSince1970: max(got.to, got.from + 60))
        let points = [ChartPoint].from(g.readings.map { ($0.t, Fmt.gVal($0.mgdl)) }, gap: 1200).thinned(to: 900)
        let shades: [Shade] = !withWorkouts ? [] : got.workouts.enumerated().map { i, w in
            Shade(id: i, from: Date(timeIntervalSince1970: w.start), to: Date(timeIntervalSince1970: w.end), color: Palette.workout.opacity(0.15))
        }
        let avail = GlucoseView.overlayTypes.filter { model.has($0) }
        let shown = overlays.filter { avail.contains($0) }
        let format: Date.FormatStyle = ask.days == 1 ? .dateTime.hour() : ask.days <= 3 ? .dateTime.weekday(.abbreviated).hour() : .dateTime.month(.abbreviated).day()
        let metricsRange = ask.days <= 7 ? "7d" : ask.days <= 30 ? "30d" : ask.days <= 90 ? "90d" : "1y"
        return Card("Readings") {
            FlowChips {
                ForEach(Array(avail.enumerated()), id: \.element) { i, t in
                    Button {
                        if overlays.contains(t) { overlays.removeAll { $0 == t } } else { overlays.append(t) }
                    } label: {
                        Label(HealthType.label(t), systemImage: overlays.contains(t) ? "checkmark.circle.fill" : "circle")
                    }
                    .tint(Palette.color(i + 1))
                }
                if ask.workouts {
                    Button { withWorkouts.toggle() } label: {
                        Label("Workouts", systemImage: withWorkouts ? "checkmark.circle.fill" : "circle")
                    }
                    .tint(Palette.workout)
                }
            }
            .buttonStyle(.bordered)
            .controlSize(.mini)
            TimeChart(points: points, color: Palette.brand, domain: domain, shades: shades,
                      band: Fmt.gVal(g.target.first ?? 70)...Fmt.gVal(g.target.last ?? 180), dots: !cgm || g.readings.count < 200, height: 300,
                      xFormat: format, value: { Fmt.num($0, Fmt.mmol ? 1 : 0) + " " + Fmt.gUnit }, axis: { Fmt.num($0, Fmt.mmol ? 1 : 0) }, cursor: $cursor)
            ForEach(shown, id: \.self) { t in
                Beside(type: t, color: Palette.color((avail.firstIndex(of: t) ?? 0) + 1), ask: ask, domain: domain, shades: shades, format: format,
                       cumulative: model.types[t]?.cumulative ?? false, cursor: $cursor)
            }
            HStack(alignment: .firstTextBaseline) {
                Text("Green band: target range." + (withWorkouts && ask.workouts ? " Orange: workouts." : "") + " Touch a chart to read a value.")
                    .font(.caption).foregroundStyle(.secondary)
                Spacer(minLength: 8)
                NavigationLink(value: Route.metrics(["blood_glucose"] + shown, range: metricsRange)) { Text("Open in Metrics").font(.caption) }
            }
        }
    }

    /// Readings from a meter, the latest first.
    private func latest(_ g: GlucoseReply) -> some View {
        let recent = Array(g.readings.suffix(60).reversed())
        let lo = g.target.first ?? 70, hi = g.target.last ?? 180
        return Card("Latest readings") {
            ForEach(recent, id: \.self) { r in
                HStack {
                    Text(Fmt.dateTime(r.t)).foregroundStyle(.secondary)
                    if let meal = r.meal, !meal.isEmpty { Text(meal).foregroundStyle(.secondary) }
                    Spacer(minLength: 8)
                    Text(Fmt.g(r.mgdl) + " " + Fmt.gUnit).monospacedDigit().fontWeight(.semibold)
                    Text(r.mgdl < lo ? "low" : r.mgdl > hi ? "high" : "in range")
                        .foregroundStyle(r.mgdl < lo ? Color(hex: 0xef4444) : r.mgdl > hi ? Palette.warn : Palette.ok)
                        .frame(width: 64, alignment: .trailing)
                }
                .font(.subheadline)
            }
        }
    }
}

/// Another metric over the same time, below the readings, moving with their cursor.
private struct Beside: View {
    var type: String
    var color: Color
    var ask: GlucoseAsk
    var domain: ClosedRange<Date>
    var shades: [Shade]
    var format: Date.FormatStyle
    var cumulative: Bool
    @Binding var cursor: Date?

    private struct Key: Hashable {
        var type: String
        var ask: GlucoseAsk
    }

    var body: some View {
        let bucket = cumulative && ask.bucket == "raw" ? "hour" : ask.bucket
        let from = String(Int(domain.lowerBound.timeIntervalSince1970)), to = String(Int(domain.upperBound.timeIntervalSince1970))
        VStack(alignment: .leading, spacing: 4) {
            Text(HealthType.label(type)).font(.caption.weight(.semibold)).foregroundStyle(color)
            Loaded(Key(type: type, ask: ask), load: { [type] api in try await api.series(type, from: from, to: to, bucket: bucket) }) { sr in
                let k = HealthType.scale(sr.unit), dec = HealthType.dec(type, unit: sr.unit), unit = HealthType.unit(sr.unit)
                if sr.points.isEmpty {
                    Text("Nothing in this period.").font(.caption).foregroundStyle(.secondary)
                } else {
                    TimeChart(points: [ChartPoint].from(sr.points.map { ($0.t, $0.v * k) }).thinned(to: 600), color: color, domain: domain,
                              bars: sr.cumulative, barUnit: bucket == "day" ? .day : .hour, shades: shades, height: 110, xFormat: format,
                              value: { (Fmt.num($0, dec) + " " + unit).trimmingCharacters(in: .whitespaces) }, cursor: $cursor)
                }
            }
        }
    }
}

/// The ambulatory glucose profile: every day of the period folded onto one.
private struct DailyPattern: View {
    var bins: [GlucoseReply.Bin]
    var target: [Double]

    var body: some View {
        let lo = Fmt.gVal(target.first ?? 70), hi = Fmt.gVal(target.last ?? 180)
        Chart {
            RectangleMark(xStart: .value("From", 0.0), xEnd: .value("To", 1440.0), yStart: .value("Low", lo), yEnd: .value("High", hi))
                .foregroundStyle(Palette.ok.opacity(0.10))
            ForEach(bins, id: \.minute) { b in
                AreaMark(x: .value("Time", b.minute), yStart: .value("5 %", Fmt.gVal(b.p5)), yEnd: .value("95 %", Fmt.gVal(b.p95)), series: .value("Band", "outer"))
                    .foregroundStyle(Palette.brand.opacity(0.10))
                AreaMark(x: .value("Time", b.minute), yStart: .value("25 %", Fmt.gVal(b.p25)), yEnd: .value("75 %", Fmt.gVal(b.p75)), series: .value("Band", "inner"))
                    .foregroundStyle(Palette.brand.opacity(0.22))
                LineMark(x: .value("Time", b.minute), y: .value("Median", Fmt.gVal(b.p50)), series: .value("Band", "median"))
                    .foregroundStyle(Palette.brand).lineStyle(StrokeStyle(lineWidth: 2.5))
            }
        }
        .chartXScale(domain: 0.0...1440.0)
        .chartXAxis {
            AxisMarks(values: [0.0, 360, 720, 1080, 1440]) { v in
                AxisGridLine()
                AxisValueLabel { if let m = v.as(Double.self) { Text(String(format: "%02d:00", Int(m / 60) % 24)) } }
            }
        }
        .chartYAxis {
            AxisMarks { v in
                AxisGridLine()
                AxisValueLabel { if let d = v.as(Double.self) { Text(Fmt.num(d, Fmt.mmol ? 1 : 0)) } }
            }
        }
        .chartLegend(.hidden)
        .frame(height: 250)
    }
}

/// The share of each day's readings very low, low, in range, high and very high.
private struct RangeDays: View {
    var days: [GlucoseReply.Day]

    private struct Part: Identifiable {
        var id: String
        var day: Date
        var band: String
        var share: Double
    }

    var body: some View {
        var parts: [Part] = []
        for d in days {
            guard let day = Fmt.day(d.date) else { continue }
            for band in RangeBar.bands {
                parts.append(Part(id: d.date + band.id, day: day, band: band.id, share: d.ranges[keyPath: band.share] * 100))
            }
        }
        return Chart(parts) { p in
            BarMark(x: .value("Day", p.day, unit: .day), y: .value("Share", p.share)).foregroundStyle(by: .value("Range", p.band))
        }
        .chartForegroundStyleScale(domain: RangeBar.bands.map(\.id), range: RangeBar.bands.map(\.color))
        .chartYScale(domain: 0.0...100.0)
        .chartYAxis {
            AxisMarks(values: [0.0, 25, 50, 75, 100]) { v in
                AxisGridLine()
                AxisValueLabel { if let d = v.as(Double.self) { Text(Fmt.num(d) + "%") } }
            }
        }
        .frame(height: 250)
    }
}

/// How glucose moves around workouts (per activity) and meals (per size): the average change from the level before,
/// and each one.
private struct GlucoseAround: View {
    var readings: [GlucoseReply.Reading]
    var workouts: [Workout]
    var from: Double
    var to: Double
    /// The account has carbohydrates logged.
    var carbs: Bool
    @State private var mealsPicked: Bool?

    struct Row: Identifiable {
        var id: Int
        var t: Double
        var what: String
        var detail: String
        var group: String
        var color: Color
        var response: GlucoseMath.Response
        var a: Double?
        var b: Double?
        var c: Double?
        var route: Route
    }
    private struct Line: Identifiable {
        struct Point: Identifiable {
            var id: Int
            var minute: Double
            var change: Double
        }
        var id: String
        var color: Color
        var points: [Point]
    }

    var body: some View {
        let meals = mealsPicked ?? workouts.isEmpty
        let rt = readings.map(\.t), rv = readings.map(\.mgdl)
        Card("Glucose around workouts and meals") {
            Picker("Around", selection: Binding(get: { meals }, set: { mealsPicked = $0 })) {
                Text("Workouts").tag(false)
                Text("Meals").tag(true)
            }
            .pickerStyle(.segmented)
            if !meals {
                results(GlucoseAround.workoutRows(rt, rv, workouts), meals: false,
                        none: "No workouts in this period with glucose readings around them. Pick a longer period.")
            } else if !carbs {
                EmptyNote("No carbohydrates logged. Log meals (carbs) in an app that writes to Health and they show up here.")
            } else {
                let a = String(Int(from)), b = String(Int(to))
                Loaded(a, load: { api in try await api.series("dietary_carbohydrates", from: a, to: b, bucket: "raw").points }) { points in
                    results(GlucoseAround.mealRows(rt, rv, points), meals: true,
                            none: points.isEmpty ? "No carbohydrates logged in this period." : "No meals with readings around them in this period. Pick a longer period.")
                }
            }
        }
    }

    static func workoutRows(_ rt: [Double], _ rv: [Double], _ workouts: [Workout]) -> [Row] {
        var out: [Row] = []
        for w in workouts {
            guard let r = GlucoseMath.response(rt, rv, at: w.start) else { continue }
            let minutes = ((w.end - w.start) / 60).rounded()
            let end = min(minutes, 180)
            out.append(Row(id: out.count, t: w.start, what: Activity.name(w.activityType), detail: Fmt.hm(minutes), group: Activity.name(w.activityType),
                           color: Activity.color(w.activityType), response: r, a: r.change(end), b: r.within(0, end + 60).min(), c: r.change(end + 60),
                           route: .workout(w.uuid)))
        }
        return out
    }

    static func mealRows(_ rt: [Double], _ rv: [Double], _ points: [SeriesPoint]) -> [Row] {
        var out: [Row] = []
        for m in GlucoseMath.meals(points) {
            guard let r = GlucoseMath.response(rt, rv, at: m.t) else { continue }
            var after: [(Double, Double)] = []
            for (minute, v) in zip(r.mins, r.vals) {
                if let v, minute >= 0 { after.append((minute, v)) }
            }
            guard var peak = after.first else { continue }
            for p in after where p.1 > peak.1 { peak = p }
            let back = after.first { $0.0 > peak.0 && $0.1 <= r.base + 10 }
            let size: (String, Color) = m.carbs < 30 ? ("Under 30 g", Palette.ok) : m.carbs < 60 ? ("30–60 g", Palette.warn) : ("60 g or more", Palette.brand)
            out.append(Row(id: out.count, t: m.t, what: Fmt.num(m.carbs) + " g", detail: "", group: size.0, color: size.1, response: r,
                           a: peak.1 - r.base, b: peak.0, c: back?.0, route: .day(Fmt.isoDate(Date(timeIntervalSince1970: m.t)))))
        }
        return out
    }

    /// The average change from the level before, per group: the six groups with the most in them.
    private static func lines(_ rows: [Row]) -> [Line] {
        guard let mins = rows.first?.response.mins else { return [] }
        let groups = Dictionary(grouping: rows, by: \.group).sorted { $0.value.count > $1.value.count }.prefix(6)
        return groups.map { name, members -> Line in
            var points: [Line.Point] = []
            for i in mins.indices {
                let changes = members.compactMap { x in x.response.vals[i].map { $0 - x.response.base } }
                if !changes.isEmpty { points.append(Line.Point(id: i, minute: mins[i], change: Fmt.gVal(changes.reduce(0, +) / Double(changes.count)))) }
            }
            return Line(id: "\(name) (\(members.count))", color: members[0].color, points: points)
        }
    }

    @ViewBuilder private func results(_ rows: [Row], meals: Bool, none: String) -> some View {
        if rows.isEmpty {
            EmptyNote(none)
        } else {
            let lines = GlucoseAround.lines(rows)
            Chart {
                RuleMark(x: .value("Minutes", 0.0)).foregroundStyle(Color.secondary.opacity(0.6)).lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 4]))
                RuleMark(y: .value("Change", 0.0)).foregroundStyle(Color.secondary.opacity(0.6)).lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 4]))
                ForEach(lines) { line in
                    ForEach(line.points) { p in
                        LineMark(x: .value("Minutes", p.minute), y: .value("Change", p.change), series: .value("Group", line.id))
                            .foregroundStyle(by: .value("Group", line.id)).lineStyle(StrokeStyle(lineWidth: 2.5))
                    }
                }
            }
            .chartForegroundStyleScale(domain: lines.map(\.id), range: lines.map(\.color))
            .chartXAxis {
                AxisMarks(values: [-60.0, 0, 60, 120, 180]) { v in
                    AxisGridLine()
                    AxisValueLabel { if let m = v.as(Double.self) { Text(GlucoseMath.minutes(m)) } }
                }
            }
            .chartYAxis {
                AxisMarks { v in
                    AxisGridLine()
                    AxisValueLabel { if let d = v.as(Double.self) { Text((d > 0 ? "+" : "") + Fmt.num(d, Fmt.mmol ? 1 : 0)) } }
                }
            }
            .frame(height: 240)
            Text(meals ? "Average change from the level in the 30 minutes before eating, per meal size, in \(Fmt.gUnit). Carb entries less than 30 minutes apart count as one meal."
                 : "Average change from the level in the 30 minutes before the start, per activity, in \(Fmt.gUnit). 0 is the start of the workout.")
                .font(.caption).foregroundStyle(.secondary)
            let latest = Array(rows.sorted { $0.t > $1.t }.prefix(60))
            ForEach(latest) { x in
                Divider()
                NavigationLink(value: x.route) {
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 4) {
                            Text(x.what).fontWeight(.semibold).foregroundStyle(x.color)
                            if !x.detail.isEmpty { Text("· " + x.detail).foregroundStyle(.secondary) }
                            Spacer(minLength: 8)
                            Text(Fmt.dateTime(x.t)).foregroundStyle(.secondary)
                        }
                        .font(.subheadline)
                        Text(GlucoseAround.words(x, meals: meals)).font(.caption).foregroundStyle(.secondary)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            if rows.count > 60 {
                Text("Latest 60 of \(rows.count); the chart uses all of them.").font(.caption).foregroundStyle(.secondary)
            }
        }
    }

    static func words(_ x: Row, meals: Bool) -> String {
        let before = "Before " + Fmt.g(x.response.base)
        if meals {
            let peak = x.b.map { GlucoseMath.minutes($0) } ?? "—"
            let back = x.c.map { GlucoseMath.minutes($0) } ?? "not within 3 h"
            return before + " · rise to peak " + GlucoseMath.delta(x.a) + " · peak after " + peak + " · back near start " + back
        }
        return before + " · by the end " + GlucoseMath.delta(x.a) + " · lowest " + Fmt.g(x.b) + " · 1 h after the end " + GlucoseMath.delta(x.c)
    }
}
