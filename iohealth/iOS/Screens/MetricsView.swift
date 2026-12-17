import Charts
import SwiftUI

/// Any metric over any period: several at once, stacked (a chart each, the cursors linked) or overlaid (one chart),
/// with the min/max band, an earlier period as a dashed line, goal lines, and a summary of what is in view. Pinch a
/// chart, or use the buttons, to zoom and move; the detail is read again to fit the view.
struct MetricsView: View {
    @EnvironmentObject private var model: HealthModel
    @State private var types: [String]
    @State private var range: String
    @State private var bucket = "auto"
    @State private var overlay = false
    @State private var band = true
    @State private var compare = ""
    @State private var from = Calendar.current.date(byAdding: .day, value: -90, to: Date()) ?? Date()
    @State private var to = Date()
    /// The period on screen after a zoom or a move, in seconds; nil: the whole period picked.
    @State private var view: ClosedRange<Double>?
    @State private var cursor: Date?
    @State private var picking = false

    static let ranges: [(String, String, Int)] = [("today", "Today", 1), ("yesterday", "Yesterday", 1), ("7d", "7 days", 7), ("30d", "30 days", 30),
        ("90d", "90 days", 90), ("1y", "1 year", 365), ("2y", "2 years", 730), ("5y", "5 years", 1826), ("all", "All", 0), ("custom", "Custom", 0)]
    static let buckets: [(String, String)] = [("auto", "Auto grouping"), ("raw", "Every sample"), ("hour", "Hourly"), ("day", "Daily"), ("week", "Weekly"),
        ("month", "Monthly"), ("year", "Yearly")]
    static let bucketWords = ["raw": "every sample", "hour": "hourly", "day": "daily", "week": "weekly", "month": "monthly", "year": "yearly"]
    static let day = 86400.0

    init(types: [String] = ["resting_heart_rate", "heart_rate_variability_sdnn"], range: String = "90d") {
        _types = State(initialValue: types)
        _range = State(initialValue: range)
    }

    private var shown: [String] { types.filter { model.has($0) } }

    /// The period picked, from the start of its first day to the end of its last.
    private var home: ClosedRange<Double> {
        let cal = Calendar.current, today = cal.startOfDay(for: Date())
        func start(_ daysAgo: Int) -> Date { cal.date(byAdding: .day, value: -daysAgo, to: today) ?? today }
        var a = today, b = today
        switch range {
        case "custom": a = cal.startOfDay(for: min(from, to)); b = cal.startOfDay(for: max(from, to))
        case "today": break
        case "yesterday": a = start(1); b = a
        case "all":
            let first = shown.compactMap { model.types[$0]?.first }.min() ?? today.timeIntervalSince1970
            a = cal.startOfDay(for: Date(timeIntervalSince1970: first))
        default: a = start((MetricsView.ranges.first { $0.0 == range }?.2 ?? 90) - 1)
        }
        let end = cal.date(byAdding: .day, value: 1, to: b) ?? b.addingTimeInterval(MetricsView.day)
        return a.timeIntervalSince1970...end.timeIntervalSince1970
    }

    private var earliest: Double { (shown.compactMap { model.types[$0]?.first }.min() ?? 0) - MetricsView.day }

    /// The bucket for a span: every sample when zoomed in close, coarser as the span grows.
    private func bucketFor(_ t: String, _ span: Double) -> String {
        if bucket != "auto" { return bucket }
        let d = MetricsView.day
        if span <= 1.5 * d && model.types[t]?.cumulative != true && t != "sleep_analysis" { return "raw" }
        if span <= 3 * d { return "hour" }
        if span <= 400 * d { return "day" }
        if span <= 4 * 365 * d { return "week" }
        return "month"
    }

    /// How far back the period compared with lies, in seconds; 0: none.
    private var compareShift: Double {
        if overlay || range == "all" { return 0 }
        if compare == "prev" { return home.upperBound - home.lowerBound }
        return compare == "year" ? 365 * MetricsView.day : 0
    }

    private func look(_ v: ClosedRange<Double>) {
        let h = home
        let span = min(max(v.upperBound - v.lowerBound, 3600), max(h.upperBound, Date().timeIntervalSince1970 + MetricsView.day) - earliest)
        var a = max(earliest, v.lowerBound)
        let b = min(Date().timeIntervalSince1970 + MetricsView.day, a + span)
        a = b - span
        view = a...b
        cursor = nil
    }

    private func zoom(_ factor: Double) {
        let v = view ?? home, mid = (v.lowerBound + v.upperBound) / 2, half = (v.upperBound - v.lowerBound) * factor / 2
        look((mid - half)...(mid + half))
    }

    private func move(_ share: Double) {
        let v = view ?? home, d = (v.upperBound - v.lowerBound) * share
        look((v.lowerBound + d)...(v.upperBound + d))
    }

    var body: some View {
        let v = view ?? home
        let span = v.upperBound - v.lowerBound
        let shift = compareShift
        let ask = MetricsAsk(types: shown, buckets: shown.map { bucketFor($0, span) }, a: v.lowerBound.rounded(.down), b: v.upperBound.rounded(.up), shift: shift)
        Page {
            controls
            if !model.ready {
                if model.problem == nil { ProgressView().frame(maxWidth: .infinity, minHeight: 200) }
            } else if shown.isEmpty {
                Card { EmptyNote("Pick one or more metrics above.") }
            } else {
                zoomBar(v)
                Loaded(ask, load: { try await ask.read($0) }) { got in
                    MetricsCharts(ask: ask, got: got, overlay: overlay, band: band, compareLabel: compare == "year" ? "A year earlier" : "Previous period",
                                  cursor: $cursor)
                        .simultaneousGesture(MagnifyGesture().onEnded { g in
                            zoom(1 / Double(min(max(g.magnification, 0.2), 5)))
                        })
                }
            }
        }
        .navigationTitle("Metrics")
        .sheet(isPresented: $picking) { TypePicker(chosen: $types) }
        .onChange(of: range) { _, _ in view = nil }
        .onChange(of: from) { _, _ in view = nil }
        .onChange(of: to) { _, _ in view = nil }
    }

    @ViewBuilder private var controls: some View {
        Card {
            FlowChips {
                ForEach(Array(shown.enumerated()), id: \.element) { i, t in
                    Button {
                        types.removeAll { $0 == t }
                    } label: {
                        HStack(spacing: 5) {
                            Circle().fill(Palette.color(i)).frame(width: 8, height: 8)
                            Text(HealthType.label(t))
                            Image(systemName: "xmark").font(.caption2)
                        }
                    }
                    .tint(Palette.color(i))
                }
                Button { picking = true } label: { Label("Add a metric", systemImage: "plus") }
            }
            .buttonStyle(.bordered)
            .controlSize(.small)
            FlowChips {
                ForEach(HealthType.common.filter { model.has($0) && !shown.contains($0) }, id: \.self) { t in
                    Button(HealthType.label(t)) { types.append(t) }
                }
            }
            .buttonStyle(.bordered)
            .controlSize(.mini)
            .tint(.secondary)
            FlowChips {
                Picker("Period", selection: $range) {
                    ForEach(MetricsView.ranges, id: \.0) { r in Text(r.1).tag(r.0) }
                }
                Picker("Grouped", selection: $bucket) {
                    ForEach(MetricsView.buckets, id: \.0) { b in Text(b.1).tag(b.0) }
                }
                Picker("Layout", selection: $overlay) {
                    Text("Stacked").tag(false)
                    Text("Overlay").tag(true)
                }
                if !overlay {
                    Picker("Compare", selection: $compare) {
                        Text("No comparison").tag("")
                        Text("Previous period").tag("prev")
                        Text("A year earlier").tag("year")
                    }
                    Toggle("Min/max band", isOn: $band).toggleStyle(.button).controlSize(.small)
                }
            }
            .pickerStyle(.menu)
            if range == "custom" {
                HStack {
                    DatePicker("From", selection: $from, in: ...Date(), displayedComponents: .date).labelsHidden()
                    Text("–")
                    DatePicker("To", selection: $to, in: ...Date(), displayedComponents: .date).labelsHidden()
                }
            }
        }
    }

    private func zoomBar(_ v: ClosedRange<Double>) -> some View {
        let short = v.upperBound - v.lowerBound <= 2 * MetricsView.day
        let a = short ? Fmt.dateTime(v.lowerBound) : Fmt.date(v.lowerBound), b = short ? Fmt.dateTime(v.upperBound - 1) : Fmt.date(v.upperBound - 1)
        return HStack(spacing: 8) {
            Text("\(a) – \(b)").font(.caption).foregroundStyle(.secondary).frame(maxWidth: .infinity, alignment: .leading)
            Group {
                Button { move(-0.5) } label: { Image(systemName: "chevron.left") }.accessibilityLabel("Earlier")
                Button { zoom(2) } label: { Image(systemName: "minus.magnifyingglass") }.accessibilityLabel("Zoom out")
                Button { zoom(0.5) } label: { Image(systemName: "plus.magnifyingglass") }.accessibilityLabel("Zoom in")
                Button { move(0.5) } label: { Image(systemName: "chevron.right") }.accessibilityLabel("Later")
                Button("Reset") { view = nil; cursor = nil }.disabled(view == nil)
            }
            .buttonStyle(.bordered)
            .controlSize(.small)
        }
    }
}

/// What the charts of the Metrics page ask the server: each metric over the period in view, and the period it is
/// compared with (moved forward by `shift` seconds onto this one).
struct MetricsAsk: Hashable {
    var types: [String]
    var buckets: [String]
    var a: Double
    var b: Double
    var shift: Double

    struct Got {
        var now: [Series]
        var before: [Series]?
    }

    func read(_ api: HealthAPI) async throws -> Got {
        func all(_ a: Double, _ b: Double) async throws -> [Series] {
            try await withThrowingTaskGroup(of: (Int, Series).self) { group in
                for (i, t) in types.enumerated() {
                    group.addTask { (i, try await api.series(t, from: String(Int(a)), to: String(Int(b)), bucket: buckets[i])) }
                }
                var out: [(Int, Series)] = []
                for try await r in group { out.append(r) }
                return out.sorted { $0.0 < $1.0 }.map(\.1)
            }
        }
        let now = try await all(a, b)
        var before: [Series]?
        if shift > 0 { before = try await all(a - shift, b - shift) }
        return Got(now: now, before: before)
    }
}

private struct MetricsCharts: View {
    @EnvironmentObject private var model: HealthModel
    var ask: MetricsAsk
    var got: MetricsAsk.Got
    var overlay: Bool
    var band: Bool
    var compareLabel: String
    @Binding var cursor: Date?

    private var domain: ClosedRange<Date> { Date(timeIntervalSince1970: ask.a)...Date(timeIntervalSince1970: ask.b) }

    private var xFormat: Date.FormatStyle {
        let span = ask.b - ask.a
        if span <= 2 * 86400 { return .dateTime.hour() }
        if span <= 120 * 86400 { return .dateTime.month(.abbreviated).day() }
        // the whole year: "Feb 26" would read as a day
        return .dateTime.month(.abbreviated).year()
    }

    private func points(_ s: Series, shift: Double = 0) -> [ChartPoint] {
        let sh = HealthType.shown(s.unit)
        return s.points.enumerated().map { i, p in
            ChartPoint(id: i, t: Date(timeIntervalSince1970: p.t + shift), v: sh.v(p.v), lo: p.min.map(sh.v), hi: p.max.map(sh.v))
        }.thinned(to: 900)
    }

    private func subtitle(_ s: Series, _ unit: String) -> String {
        let words = MetricsView.bucketWords[s.bucket] ?? s.bucket
        let kind = s.bucket == "raw" ? "" : s.cumulative ? " totals" : " averages"
        return (unit.isEmpty ? "count" : unit) + " · " + words + kind
    }

    private func barUnit(_ bucket: String) -> Calendar.Component {
        switch bucket {
        case "hour": return .hour
        case "week": return .weekOfYear
        case "month": return .month
        case "year": return .year
        case "raw": return .minute
        default: return .day
        }
    }

    var body: some View {
        if overlay {
            Card(got.now.map { HealthType.label($0.type) }.joined(separator: " · ")) {
                OverlayChart(series: got.now.enumerated().map { i, s in
                    OverlayChart.Line(id: i, label: HealthType.label(s.type), unit: HealthType.shown(s.unit).unit, dec: HealthType.dec(s.type, unit: s.unit),
                                      color: Palette.color(i), points: points(s))
                }, domain: domain, xFormat: xFormat, cursor: $cursor)
                Text("Each metric is drawn to its own scale, from its lowest to its highest value in view.").font(.caption).foregroundStyle(.secondary)
            }
        } else {
            ForEach(Array(got.now.enumerated()), id: \.offset) { i, s in
                let sh = HealthType.shown(s.unit), unit = sh.unit, dec = HealthType.dec(s.type, unit: s.unit)
                let goal = model.settings.goal(s.type).map { sh.goal($0.value) }
                Card {
                    HStack(alignment: .firstTextBaseline) {
                        Text(HealthType.label(s.type)).font(.headline).foregroundStyle(Palette.color(i))
                        Spacer()
                        Text(subtitle(s, unit)).font(.caption).foregroundStyle(.secondary)
                    }
                    if s.points.isEmpty {
                        EmptyNote("No data in view.")
                    } else {
                        TimeChart(points: points(s), color: Palette.color(i), domain: domain, bars: s.cumulative, barUnit: barUnit(s.bucket),
                                  rule: goal, range: band && !s.cumulative,
                                  other: got.before.flatMap { $0.indices.contains(i) ? points($0[i], shift: ask.shift) : nil } ?? [],
                                  dots: !s.cumulative && s.points.count < 90, height: got.now.count > 2 ? 190 : 240, xFormat: xFormat,
                                  value: { Fmt.num($0, dec) + (unit.isEmpty ? "" : " " + unit) }, cursor: $cursor)
                    }
                }
            }
        }
        Card("Summary of the visible period") {
            ForEach(Array(got.now.enumerated()), id: \.offset) { i, s in
                summary(i, s)
                if i < got.now.count - 1 { Divider() }
            }
        }
    }

    @ViewBuilder private func summary(_ i: Int, _ s: Series) -> some View {
        let sh = HealthType.shown(s.unit), dec = HealthType.dec(s.type, unit: s.unit), unit = sh.unit
        let pts = s.points.filter { $0.t >= ask.a && $0.t < ask.b }
        let vals = pts.map { sh.v($0.v) }
        let per = s.bucket == "raw" ? "sample" : s.bucket
        HStack(spacing: 6) {
            Circle().fill(Palette.color(i)).frame(width: 9, height: 9)
            Text(HealthType.label(s.type)).font(.subheadline.weight(.semibold))
        }
        if let avg = Stats.mean(vals), let latest = vals.last {
            let slope = ask.b - ask.a >= 14 * 86400 ? Stats.slopePerDay(pts.map { ($0.t, sh.v($0.v)) }) : nil
            StatGrid(minimum: 96) {
                Stat("Average per \(per)", Fmt.num(avg, dec), unit)
                Stat("Min", Fmt.num(pts.map { sh.v($0.min ?? $0.v) }.min(), dec))
                Stat("Max", Fmt.num(pts.map { sh.v($0.max ?? $0.v) }.max(), dec))
                Stat("Total", s.cumulative && s.bucket != "raw" ? Fmt.num(vals.reduce(0, +), dec) : "—")
                Stat("Latest", Fmt.num(latest, dec))
                Stat("Trend", slope.map { ($0 > 0 ? "+" : "") + Fmt.num($0 * 30, dec + 1) } ?? "—", slope == nil ? "" : "/ 30 days")
                if let before = got.before, before.indices.contains(i) {
                    let was = Stats.mean(before[i].points.filter { $0.t + ask.shift >= ask.a && $0.t + ask.shift < ask.b }.map { sh.v($0.v) })
                    let change = was.flatMap { $0 != 0 ? (avg - $0) / abs($0) * 100 : nil }
                    Stat(compareLabel, Fmt.num(was, dec), change.map { "\($0 > 0 ? "▲" : "▼") \(Fmt.num(abs($0)))%" } ?? "")
                }
            }
        } else {
            Text("No data in view.").font(.caption).foregroundStyle(.secondary)
        }
    }
}

/// Several metrics on one chart, each drawn to its own scale.
struct OverlayChart: View {
    struct Line: Identifiable {
        var id: Int
        var label: String
        var unit: String
        var dec: Int
        var color: Color
        var points: [ChartPoint]

        var low: Double { points.map(\.v).min() ?? 0 }
        var high: Double { points.map(\.v).max() ?? 1 }
        func share(_ v: Double) -> Double { high > low ? (v - low) / (high - low) : 0.5 }
        func nearest(_ at: Date) -> ChartPoint? { points.min { abs($0.t.timeIntervalSince(at)) < abs($1.t.timeIntervalSince(at)) } }
    }

    var series: [Line]
    var domain: ClosedRange<Date>
    var xFormat: Date.FormatStyle
    @Binding var cursor: Date?

    var body: some View {
        Chart {
            ForEach(series) { line in
                ForEach(line.points) { p in
                    LineMark(x: .value("Time", p.t), y: .value("Share", line.share(p.v)), series: .value("Metric", line.label))
                        .foregroundStyle(line.color).lineStyle(StrokeStyle(lineWidth: 1.8))
                }
            }
            if let cursor {
                RuleMark(x: .value("Time", cursor)).foregroundStyle(Color.secondary.opacity(0.5)).lineStyle(StrokeStyle(lineWidth: 1))
            }
        }
        .chartXScale(domain: domain)
        .chartYScale(domain: -0.05...1.05)
        .chartPlotStyle { $0.clipped() }
        .chartYAxis(.hidden)
        .chartXAxis {
            AxisMarks(values: .automatic(desiredCount: 5)) { _ in
                AxisGridLine()
                AxisValueLabel(format: xFormat)
            }
        }
        .chartLegend(.hidden)
        .chartXSelection(value: $cursor)
        .frame(height: 340)
        VStack(alignment: .leading, spacing: 3) {
            ForEach(series) { line in
                HStack(spacing: 6) {
                    Circle().fill(line.color).frame(width: 8, height: 8)
                    Text(line.label).font(.caption)
                    Spacer()
                    if let cursor, let p = line.nearest(cursor) {
                        Text(Fmt.num(p.v, line.dec) + " " + line.unit).font(.caption.weight(.semibold)).monospacedDigit()
                    } else {
                        Text("\(Fmt.num(line.low, line.dec)) – \(Fmt.num(line.high, line.dec)) \(line.unit)").font(.caption).foregroundStyle(.secondary).monospacedDigit()
                    }
                }
            }
        }
    }
}

/// Buttons one after the other, wrapping to the next line when the row is full; each centred on its row's height,
/// so words between menus stand on the menus' line.
struct FlowChips: Layout {
    var spacing: CGFloat = 6

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        place(subviews, width: proposal.width ?? .infinity).size
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (i, p) in place(subviews, width: bounds.width).points.enumerated() {
            subviews[i].place(at: CGPoint(x: bounds.minX + p.x, y: bounds.minY + p.y), proposal: .unspecified)
        }
    }

    private func place(_ subviews: Subviews, width: CGFloat) -> (size: CGSize, points: [CGPoint]) {
        var x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0, widest: CGFloat = 0
        var points: [CGPoint] = [], heights: [CGFloat] = [], first = 0
        func centre(_ end: Int) {
            for j in first..<end { points[j].y += (row - heights[j]) / 2 }
        }
        for v in subviews {
            let s = v.sizeThatFits(.unspecified)
            // the half point: placed in the width it reported, a row that just fits must not wrap from rounding
            if x > 0, x + s.width > width + 0.5 {
                centre(points.count)
                first = points.count
                x = 0
                y += row + spacing
                row = 0
            }
            points.append(CGPoint(x: x, y: y))
            heights.append(s.height)
            x += s.width + spacing
            row = max(row, s.height)
            widest = max(widest, x - spacing)
        }
        centre(points.count)
        return (CGSize(width: widest, height: y + row), points)
    }
}

/// Every metric the account has data for, to tick.
private struct TypePicker: View {
    @EnvironmentObject private var model: HealthModel
    @Environment(\.dismiss) private var dismiss
    @Binding var chosen: [String]
    @State private var search = ""

    var body: some View {
        let all = model.types.values.filter { ["quantity", "category", "ring"].contains($0.kind) || $0.type == "sleep_analysis" }
            .map { (type: $0.type, label: HealthType.label($0.type)) }
            .filter { search.isEmpty || $0.label.localizedCaseInsensitiveContains(search) || $0.type.localizedCaseInsensitiveContains(search) }
            .sorted { $0.label.localizedCaseInsensitiveCompare($1.label) == .orderedAscending }
        NavigationStack {
            List(all, id: \.type) { t in
                Button {
                    if chosen.contains(t.type) { chosen.removeAll { $0 == t.type } } else { chosen.append(t.type) }
                } label: {
                    HStack {
                        Text(t.label).foregroundStyle(.primary)
                        Spacer()
                        if chosen.contains(t.type) { Image(systemName: "checkmark") }
                    }
                }
            }
            .searchable(text: $search, prompt: "Metric")
            .navigationTitle("Metrics")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
        }
    }
}
