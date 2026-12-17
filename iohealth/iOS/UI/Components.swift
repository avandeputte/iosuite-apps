import Charts
import SwiftUI

/// A titled block of a page, as the web app's cards.
struct Card<Content: View>: View {
    var title: String?
    var content: Content

    init(_ title: String? = nil, @ViewBuilder content: () -> Content) {
        self.title = title
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let title { Text(title).font(.headline) }
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

/// A page: cards one below the other on the grouped background, scrolling at the screen's edge, pulled down to read again.
struct Page<Content: View>: View {
    @EnvironmentObject private var model: HealthModel
    var content: Content

    init(@ViewBuilder content: () -> Content) { self.content = content() }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if let p = model.problem {
                    Label(p, systemImage: "exclamationmark.triangle.fill").font(.footnote).foregroundStyle(.red)
                }
                content
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .frame(maxWidth: 1100)
            .frame(maxWidth: .infinity)
        }
        .background(Color(.systemGroupedBackground))
        .refreshable { await model.reload() }
    }
}

/// Cards side by side in as many columns as fit at `minimum` wide, never more than there are cards, so none stays
/// empty (the web's grid of repeat(auto-fit, minmax(…, 1fr))); a row is as tall as its tallest card, each at the top.
struct Columns: Layout {
    var minimum: CGFloat = 320
    var spacing: CGFloat = 14

    private func count(_ width: CGFloat, _ n: Int) -> Int {
        guard width.isFinite else { return max(1, n) }
        return max(1, min(n, Int((width + spacing) / (minimum + spacing))))
    }

    private func rows(_ subviews: Subviews, width: CGFloat) -> (cols: Int, column: CGFloat, heights: [CGFloat]) {
        let cols = count(width, subviews.count)
        let column = width.isFinite ? (width - spacing * CGFloat(cols - 1)) / CGFloat(cols) : minimum
        var heights: [CGFloat] = []
        for start in stride(from: 0, to: subviews.count, by: cols) {
            let row = subviews[start..<min(start + cols, subviews.count)]
            heights.append(row.map { $0.sizeThatFits(ProposedViewSize(width: column, height: nil)).height }.max() ?? 0)
        }
        return (cols, column, heights)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        let r = rows(subviews, width: width)
        let height = r.heights.reduce(0, +) + spacing * CGFloat(max(0, r.heights.count - 1))
        return CGSize(width: width.isFinite ? width : r.column * CGFloat(r.cols) + spacing * CGFloat(r.cols - 1), height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let r = rows(subviews, width: bounds.width)
        var y = bounds.minY
        for (i, v) in subviews.enumerated() {
            let row = i / r.cols, col = i % r.cols
            if col == 0, row > 0 { y += r.heights[row - 1] + spacing }
            v.place(at: CGPoint(x: bounds.minX + CGFloat(col) * (r.column + spacing), y: y), proposal: ProposedViewSize(width: r.column, height: nil))
        }
    }
}

/// A number with what it is above it.
struct Stat: View {
    var label: String
    var value: String
    var unit = ""
    var color: Color?

    init(_ label: String, _ value: String, _ unit: String = "", color: Color? = nil) {
        self.label = label; self.value = value; self.unit = unit; self.color = color
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            // a little smaller rather than cut off ("Change by the e…" in three columns on a phone)
            Text(label).font(.caption).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.75)
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text(value).font(.title3.weight(.semibold)).monospacedDigit().foregroundStyle(color ?? .primary)
                if !unit.isEmpty { Text(unit).font(.caption).foregroundStyle(.secondary) }
            }
            .lineLimit(1)
            .minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Stats side by side, as many as fit.
struct StatGrid<Content: View>: View {
    var minimum: CGFloat
    var content: Content

    init(minimum: CGFloat = 104, @ViewBuilder content: () -> Content) {
        self.minimum = minimum
        self.content = content()
    }

    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: minimum), spacing: 12, alignment: .topLeading)], alignment: .leading, spacing: 12) {
            content
        }
    }
}

struct EmptyNote: View {
    var text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        Text(text).font(.subheadline).foregroundStyle(.secondary).frame(maxWidth: .infinity, alignment: .center).padding(.vertical, 12)
    }
}

/// Reads something from the server and shows it: a spinner the first time, what was there while it is read again
/// (a sync finished, the page was pulled down), the reason when it could not be read.
struct Loaded<T, Content: View>: View {
    @EnvironmentObject private var model: HealthModel
    /// What is asked for: read again when it changes.
    var key: AnyHashable
    /// Counts up when what is shown was changed from here: read again, what is there staying until it is.
    var turn = 0
    var load: (HealthAPI) async throws -> T
    @ViewBuilder var content: (T) -> Content
    @State private var value: T?
    @State private var shownKey: AnyHashable?
    @State private var error: String?

    init(_ key: AnyHashable = 0, turn: Int = 0, load: @escaping (HealthAPI) async throws -> T, @ViewBuilder content: @escaping (T) -> Content) {
        self.key = key; self.turn = turn; self.load = load; self.content = content
    }

    private struct Ask: Hashable {
        var key: AnyHashable
        var version: Int
        var turn: Int
    }

    var body: some View {
        Group {
            if let value, shownKey == key {
                content(value)
            } else if let error {
                Text(error).font(.footnote).foregroundStyle(.red)
            } else {
                ProgressView().frame(maxWidth: .infinity, minHeight: 60)
            }
        }
        .task(id: Ask(key: key, version: model.version, turn: turn)) {
            guard let api = model.api else { return }
            do {
                let v = try await load(api)
                value = v
                shownKey = key
                error = nil
            } catch {
                if error is CancellationError || Task.isCancelled { return }
                if case APIError.signedOut = error { model.failed(error); return }
                self.error = error.localizedDescription
                if shownKey != key { value = nil }
            }
        }
    }
}

/// The Move, Exercise and Stand rings of a day. Past 100 % a ring keeps going round, a darker lap on top.
struct Rings: View {
    var day: ActivityDay?
    var size: CGFloat = 120

    var body: some View {
        let w = size * 0.1
        ZStack {
            ring(day?.move, day?.moveGoal, Palette.move, inset: 0, width: w)
            ring(day?.exercise, day?.exerciseGoal, Palette.exercise, inset: w * 1.17, width: w)
            ring(day?.stand, day?.standGoal, Palette.stand, inset: w * 2.34, width: w)
        }
        .frame(width: size, height: size)
        .accessibilityElement()
        .accessibilityLabel("Activity rings")
    }

    @ViewBuilder private func ring(_ v: Double?, _ goal: Double?, _ color: Color, inset: CGFloat, width: CGFloat) -> some View {
        let f = (goal ?? 0) > 0 ? (v ?? 0) / (goal ?? 1) : 0
        ZStack {
            Circle().stroke(color.opacity(0.2), lineWidth: width)
            Circle().trim(from: 0, to: min(f, 1)).stroke(color, style: StrokeStyle(lineWidth: width, lineCap: .round)).rotationEffect(.degrees(-90))
            if f > 1 {
                Circle().trim(from: 0, to: min(f - 1, 1)).stroke(color, style: StrokeStyle(lineWidth: width, lineCap: .round))
                    .brightness(-0.25).rotationEffect(.degrees(-90))
            }
        }
        .padding(inset + width / 2)
    }
}

/// A small line or bars without axes; nil is a day without a value.
struct Sparkline: View {
    var values: [Double?]
    var bars = false
    var color = Palette.brand
    var goal: Double?
    var height: CGFloat = 38

    var body: some View {
        let pts: [SparkPoint] = values.enumerated().compactMap { e in e.element.map { SparkPoint(id: e.offset, v: $0) } }
        if pts.count < 2 {
            Color.clear.frame(height: height)
        } else {
            let ys = pts.map(\.v) + (goal.map { [$0] } ?? [])
            let lo = bars ? 0 : (ys.min() ?? 0), hi = ys.max() ?? 1
            let pad = hi == lo ? 1 : (hi - lo) * 0.06
            Chart {
                ForEach(pts) { p in
                    if bars {
                        bar(p)
                    } else {
                        LineMark(x: .value("Day", Double(p.id)), y: .value("Value", p.v)).foregroundStyle(color).lineStyle(StrokeStyle(lineWidth: 1.8))
                    }
                }
                if let goal {
                    RuleMark(y: .value("Goal", goal)).foregroundStyle(Palette.ok).lineStyle(StrokeStyle(lineWidth: 1.2, dash: [4, 3]))
                }
            }
            .chartXAxis(.hidden)
            .chartYAxis(.hidden)
            .chartLegend(.hidden)
            .chartXScale(domain: -0.5...(Double(values.count) - 0.5))
            .chartYScale(domain: (bars ? 0 : lo - pad)...(hi + pad))
            .frame(height: height)
            .accessibilityHidden(true)
        }
    }

    /// A day's bar, from zero up to its value.
    private func bar(_ p: SparkPoint) -> some ChartContent {
        let zero: Double = 0
        return RectangleMark(xStart: .value("From", p.from), xEnd: .value("To", p.to), yStart: .value("Zero", zero), yEnd: .value("Value", p.v))
            .foregroundStyle(color.opacity(0.75))
    }
}

private struct SparkPoint: Identifiable {
    var id: Int
    var v: Double
    /// Where its bar begins and ends on the x axis.
    var from: Double { Double(id) - 0.35 }
    var to: Double { Double(id) + 0.35 }
}

/// The share of glucose readings very low, low, in range, high and very high, as one bar.
struct RangeBar: View {
    var ranges: GlucoseReply.Ranges
    var height: CGFloat = 22

    struct Band: Identifiable {
        var id: String
        var color: Color
        var share: KeyPath<GlucoseReply.Ranges, Double>
    }
    static let bands = [Band(id: "Very low", color: Color(hex: 0x991b1b), share: \.veryLow), Band(id: "Low", color: Color(hex: 0xef4444), share: \.low),
                        Band(id: "In range", color: Color(hex: 0x16a34a), share: \.inRange), Band(id: "High", color: Color(hex: 0xf59e0b), share: \.high),
                        Band(id: "Very high", color: Color(hex: 0xc2410c), share: \.veryHigh)]

    var body: some View {
        GeometryReader { geo in
            HStack(spacing: 0) {
                ForEach(RangeBar.bands) { band in
                    band.color.frame(width: max(0, geo.size.width * ranges[keyPath: band.share]))
                }
                Spacer(minLength: 0)
            }
        }
        .frame(height: height)
        .background(Color(.systemFill))
        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
    }
}

struct RangeLegend: View {
    var ranges: GlucoseReply.Ranges
    var target: [Double]

    var body: some View {
        let lo = Fmt.g(target.first ?? 70), hi = Fmt.g(target.last ?? 180)
        let labels = ["< \(Fmt.g(54))", "\(Fmt.g(54))–\(lo)", "\(lo)–\(hi)", "\(hi)–\(Fmt.g(250))", "> \(Fmt.g(250))"]
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), alignment: .leading)], alignment: .leading, spacing: 4) {
            ForEach(RangeBar.bands.indices, id: \.self) { i in
                let band = RangeBar.bands[i]
                HStack(spacing: 5) {
                    RoundedRectangle(cornerRadius: 2).fill(band.color).frame(width: 10, height: 10)
                    Text("\(band.id) \(labels[i]): ").foregroundStyle(.secondary) + Text(Fmt.pct(ranges[keyPath: band.share])).bold()
                }
                .font(.caption)
            }
        }
    }
}

/// A night's stages over time, a row per stage.
struct Hypnogram: View {
    var night: SleepNight

    struct Stage {
        var key: String
        var name: String
        var color: Color
    }
    static let stages = [Stage(key: "awake", name: "Awake", color: Color(hex: 0xf97316)), Stage(key: "rem", name: "REM", color: Color(hex: 0x06b6d4)),
                         Stage(key: "core", name: "Core", color: Color(hex: 0x3b82f6)), Stage(key: "deep", name: "Deep", color: Color(hex: 0x3730a3)),
                         Stage(key: "asleep", name: "Asleep", color: Color(hex: 0x8b5cf6))]

    var body: some View {
        let segs = (night.segments ?? []).filter { $0.stage != "inBed" }
        let rows = Hypnogram.stages.filter { st in segs.contains { $0.stage == st.key } }
        if segs.isEmpty || rows.isEmpty {
            EmptyNote("No stage data.")
        } else {
            Chart {
                ForEach(segs.indices, id: \.self) { i in
                    if let st = rows.first(where: { $0.key == segs[i].stage }) {
                        BarMark(xStart: .value("From", Date(timeIntervalSince1970: segs[i].s)), xEnd: .value("To", Date(timeIntervalSince1970: segs[i].e)),
                                y: .value("Stage", st.name), height: .ratio(0.7))
                            .foregroundStyle(st.color)
                            .clipShape(RoundedRectangle(cornerRadius: 3))
                    }
                }
            }
            .chartYScale(domain: rows.map(\.name))
            .chartXAxis {
                AxisMarks(values: .stride(by: .hour, count: 2)) { _ in
                    AxisGridLine()
                    AxisValueLabel(format: .dateTime.hour())
                }
            }
            .frame(height: CGFloat(rows.count) * 30 + 26)
        }
    }
}

/// A dot and the name of an activity in its colour.
struct ActivityChip: View {
    var type: String
    var body: some View {
        HStack(spacing: 5) {
            Circle().fill(Activity.color(type)).frame(width: 8, height: 8)
            Text(Activity.name(type)).foregroundStyle(Activity.color(type))
        }
    }
}

/// A workout as a row of a list: what, when, how long, how far, energy and average heart rate.
struct WorkoutRow: View {
    var workout: Workout
    var showTime = false

    var body: some View {
        let w = workout
        HStack(alignment: .firstTextBaseline) {
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 4) {
                    ActivityChip(type: w.activityType).font(.subheadline.weight(.semibold))
                    if w.hasRoute == true { Image(systemName: "mappin.and.ellipse").font(.caption2).foregroundStyle(.secondary) }
                }
                Text(showTime ? Fmt.dateTime(w.start) : Fmt.date(w.start)).font(.caption).foregroundStyle(.secondary)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 3) {
                HStack(spacing: 10) {
                    Text(Fmt.duration(w.duration))
                    if let d = w.distance, d > 0 { Text(Fmt.dist(d)) }
                }
                .font(.subheadline).monospacedDigit()
                let extras = WorkoutRow.extras(w)
                if !extras.isEmpty { Text(extras.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary).monospacedDigit() }
            }
        }
        .contentShape(Rectangle())
    }
}

extension WorkoutRow {
    /// Pace or speed, energy and average heart rate, those the workout has.
    static func extras(_ w: Workout) -> [String] {
        var out: [String] = []
        if let d = w.distance, d > 0, w.duration > 0 {
            out.append(Activity.pace.contains(w.activityType) ? Fmt.pace(w.duration / (d / 1000)) : Fmt.speed(d / w.duration))
        }
        if let e = w.energy, e > 0 { out.append(Fmt.kcal(e)) }
        if let h = w.hrAvg, h > 0 { out.append(Fmt.num(h) + " bpm") }
        return out
    }
}

/// The workouts of a list, each opening its page.
struct WorkoutList: View {
    var workouts: [Workout]
    var showTime = false

    var body: some View {
        VStack(spacing: 0) {
            ForEach(workouts) { w in
                NavigationLink(value: Route.workout(w.uuid)) {
                    WorkoutRow(workout: w, showTime: showTime).padding(.vertical, 8)
                }
                .buttonStyle(.plain)
                if w.id != workouts.last?.id { Divider() }
            }
        }
    }
}

/// Workout time per week (or month) of the last periods, stacked by activity.
struct VolumeChart: View {
    var workouts: [Workout]
    /// The starts of the periods shown, oldest first.
    var starts: [Date]
    var monthly = false
    var height: CGFloat = 220

    private struct Bar: Identifiable {
        var id: String
        var start: Date
        var type: String
        var hours: Double
    }

    /// Weeks are Monday to Sunday, as on the web.
    static let weeks: Calendar = {
        var cal = Calendar(identifier: .iso8601)
        cal.timeZone = .current
        return cal
    }()
    static func weekStart(_ d: Date) -> Date { weeks.dateInterval(of: .weekOfYear, for: d)?.start ?? d }
    static func monthStart(_ d: Date) -> Date { Calendar.current.dateInterval(of: .month, for: d)?.start ?? d }

    /// The starts of the last `count` weeks (Monday to Sunday) or months, ending with the current one.
    static func last(_ count: Int, monthly: Bool, until: Date = Date()) -> [Date] {
        let end = monthly ? monthStart(until) : weekStart(until)
        return (0..<max(1, count)).reversed().compactMap {
            Calendar.current.date(byAdding: monthly ? .month : .day, value: monthly ? -$0 : -7 * $0, to: end)
        }
    }

    var body: some View {
        let shown = Set(starts)
        var sums: [Date: [String: Double]] = [:]
        var totals: [String: Double] = [:]
        for w in workouts {
            let s = monthly ? VolumeChart.monthStart(Date(timeIntervalSince1970: w.start)) : VolumeChart.weekStart(Date(timeIntervalSince1970: w.start))
            guard shown.contains(s) else { continue }
            sums[s, default: [:]][w.activityType, default: 0] += w.duration / 3600
            totals[w.activityType, default: 0] += w.duration / 3600
        }
        let order = totals.sorted { $0.value > $1.value }.map(\.key)
        let bars = starts.flatMap { s in order.compactMap { t in sums[s]?[t].map { Bar(id: "\(s.timeIntervalSince1970) \(t)", start: s, type: t, hours: $0) } } }
        return Group {
            if bars.isEmpty {
                EmptyNote("No workouts in this period.")
            } else {
                Chart(bars) { b in
                    BarMark(x: .value("Period", b.start, unit: monthly ? .month : .weekOfYear, calendar: monthly ? .current : VolumeChart.weeks), y: .value("Hours", b.hours))
                        .foregroundStyle(by: .value("Activity", Activity.name(b.type)))
                }
                .chartForegroundStyleScale(domain: order.map(Activity.name), range: order.map(Activity.color))
                .chartYAxis {
                    AxisMarks { v in
                        AxisGridLine()
                        AxisValueLabel { if let h = v.as(Double.self) { Text(Fmt.compact(h) + "h") } }
                    }
                }
                .chartXScale(domain: (starts.first ?? Date())...(Calendar.current.date(byAdding: monthly ? .month : .day, value: monthly ? 1 : 7, to: starts.last ?? Date()) ?? Date()))
                .frame(height: height)
            }
        }
    }
}
