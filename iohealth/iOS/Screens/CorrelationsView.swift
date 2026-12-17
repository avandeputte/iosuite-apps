import Charts
import SwiftUI

/// Whether two metrics go together: a day's value of one against the same day's (or the next day's) value of the
/// other, with the correlation, a scatter of the days, and what else goes with the second one.
struct CorrelationsView: View {
    @EnvironmentObject private var model: HealthModel
    @State private var x: String?
    @State private var y: String?
    @State private var range = "1y"
    @State private var lag = 0

    /// Per-day values that are not plain metrics: name, unit, decimals.
    static let extra: [String: (String, String, Int)] = ["glucose_tir": ("Glucose time in range", "%", 0), "glucose_cv": ("Glucose variability (CV)", "%", 1),
                                                         "workout_minutes": ("Workout minutes", "min", 0)]
    static func label(_ k: String) -> String { extra[k]?.0 ?? HealthType.label(k) }
    static func dec(_ k: String) -> Int { extra[k]?.2 ?? HealthType.dec(k) }
    nonisolated static let days = ["90d": 90, "1y": 365, "2y": 730, "5y": 1826]

    private var options: [String] {
        let s = model.settings
        var out = model.types.values.filter { ["quantity", "category", "ring"].contains($0.kind) }.map(\.type)
        if model.has("blood_glucose") && s.sectionOn("glucose") { out += ["glucose_tir", "glucose_cv"] }
        if s.sectionOn("workouts") { out.append("workout_minutes") }
        return out.sorted { CorrelationsView.label($0).localizedCaseInsensitiveCompare(CorrelationsView.label($1)) == .orderedAscending }
    }

    private static func pick(_ want: String?, _ others: [String], _ options: [String]) -> String {
        ([want].compactMap { $0 } + others).first { options.contains($0) } ?? options.first ?? ""
    }

    var body: some View {
        let options = self.options
        let yy = CorrelationsView.pick(y, ["blood_glucose", "resting_heart_rate", "step_count"], options)
        let xx = CorrelationsView.pick(x, ["sleep_analysis", "step_count", "active_energy_burned"], options)
        let s = model.settings
        let ask = CorrelationAsk(x: xx, y: yy, range: range, lag: lag, low: s.glucoseLow, high: s.glucoseHigh)
        Page {
            if !model.ready {
                if model.problem == nil { ProgressView().frame(maxWidth: .infinity, minHeight: 200) }
            } else if options.count < 2 {
                Card { EmptyNote("Not enough metrics yet to compare.") }
            } else {
                Card {
                    FlowChips {
                        Text("Does")
                        Picker("First metric", selection: Binding(get: { xx }, set: { x = $0 })) {
                            ForEach(options, id: \.self) { k in Text(CorrelationsView.label(k)).tag(k) }
                        }
                        Text("go with")
                        Picker("Second metric", selection: Binding(get: { yy }, set: { y = $0 })) {
                            ForEach(options, id: \.self) { k in Text(CorrelationsView.label(k)).tag(k) }
                        }
                        Text("?")
                    }
                    .pickerStyle(.menu)
                    Picker("Period", selection: $range) {
                        Text("90 days").tag("90d")
                        Text("1 year").tag("1y")
                        Text("2 years").tag("2y")
                        Text("5 years").tag("5y")
                    }
                    .pickerStyle(.segmented)
                    Picker("Which day", selection: $lag) {
                        Text("Same day").tag(0)
                        Text("Day before").tag(1)
                    }
                    .pickerStyle(.segmented)
                    Text("Day before: the first metric from the day before the second (sleep or a workout, then the next day's glucose).")
                        .font(.caption).foregroundStyle(.secondary)
                }
                Loaded(ask, load: { try await ask.read($0) }) { got in
                    CorrelationResult(ask: ask, got: got)
                }
                let others = OthersAsk(y: yy, range: range, low: s.glucoseLow, high: s.glucoseHigh, options: options)
                Card("What goes with \(CorrelationsView.label(yy).lowercased())") {
                    Loaded(others, load: { try await others.read($0) }) { rows in
                        OthersTable(rows: rows) { k, l in
                            x = k
                            lag = l
                        }
                    }
                }
            }
        }
        .navigationTitle("Correlations")
    }
}

/// The maths of static/js/correlations.js.
enum Correlate {
    struct Daily {
        /// yyyy-mm-dd: the value of that day
        var values: [String: Double]
        var unit: String
    }
    struct Pair: Identifiable {
        /// The day of the second metric.
        var id: String
        var x: Double
        var y: Double
    }
    struct Fit {
        var r: Double
        var slope: Double
        var intercept: Double
    }

    static func daily(_ api: HealthAPI, _ key: String, from: String, to: String, low: Double, high: Double) async throws -> Daily {
        var out: [String: Double] = [:]
        if key == "glucose_tir" || key == "glucose_cv" {
            let g = try await api.glucose(from: from, to: to, low: low, high: high)
            for d in g.days where d.n >= 12 {
                if key == "glucose_tir" { out[d.date] = d.ranges.inRange * 100 } else if d.mean > 0 { out[d.date] = d.sd / d.mean * 100 }
            }
            return Daily(values: out, unit: "%")
        }
        if key == "workout_minutes" {
            let ws = try await api.workouts(from: from, to: to)
            var day = from
            while day <= to {
                out[day] = 0
                let next = shift(day, 1)
                if next == day { break }
                day = next
            }
            for w in ws {
                let d = Fmt.isoDate(Date(timeIntervalSince1970: w.start))
                if let v = out[d] { out[d] = v + w.duration / 60 }
            }
            return Daily(values: out, unit: "min")
        }
        let sr = try await api.series(key, from: from, to: to, bucket: "day")
        let k = HealthType.scale(sr.unit)
        for p in sr.points { out[Fmt.isoDate(Date(timeIntervalSince1970: p.t))] = p.v * k }
        return Daily(values: out, unit: sr.unit == "%" ? "%" : HealthType.unit(sr.unit))
    }

    static func shift(_ day: String, _ n: Int) -> String {
        guard let d = Fmt.day(day), let moved = Calendar.current.date(byAdding: .day, value: n, to: d) else { return day }
        return Fmt.isoDate(moved)
    }

    /// The days where both have a value; with lag 1 the first metric is from the day before the second.
    static func pairs(_ xs: [String: Double], _ ys: [String: Double], lag: Int) -> [Pair] {
        var out: [Pair] = []
        for (d, y) in ys {
            guard let x = xs[lag == 0 ? d : shift(d, -lag)], x.isFinite, y.isFinite else { continue }
            out.append(Pair(id: d, x: x, y: y))
        }
        return out.sorted { $0.id < $1.id }
    }

    static func pearson(_ xs: [Double], _ ys: [Double]) -> Fit? {
        let n = Double(xs.count)
        guard xs.count >= 3, xs.count == ys.count else { return nil }
        let mx = xs.reduce(0, +) / n, my = ys.reduce(0, +) / n
        var sxy = 0.0, sxx = 0.0, syy = 0.0
        for i in xs.indices {
            let dx = xs[i] - mx, dy = ys[i] - my
            sxy += dx * dy
            sxx += dx * dx
            syy += dy * dy
        }
        guard sxx > 0, syy > 0 else { return nil }
        return Fit(r: sxy / (sxx * syy).squareRoot(), slope: sxy / sxx, intercept: my - sxy / sxx * mx)
    }

    /// Each value's rank, equal values sharing the middle of theirs.
    static func ranks(_ v: [Double]) -> [Double] {
        let order = v.indices.sorted { v[$0] < v[$1] }
        var r = [Double](repeating: 0, count: v.count)
        var i = 0
        while i < order.count {
            var j = i
            while j + 1 < order.count, v[order[j + 1]] == v[order[i]] { j += 1 }
            for k in i...j { r[order[k]] = Double(i + j) / 2 }
            i = j + 1
        }
        return r
    }

    static func strength(_ r: Double) -> String {
        let a = abs(r)
        return a < 0.1 ? "no real link" : a < 0.3 ? "a weak link" : a < 0.5 ? "a moderate link" : "a strong link"
    }
}

struct CorrelationAsk: Hashable {
    var x: String
    var y: String
    var range: String
    var lag: Int
    var low: Double
    var high: Double

    struct Got {
        var x: Correlate.Daily
        var y: Correlate.Daily
    }

    func read(_ api: HealthAPI) async throws -> Got {
        let from = Fmt.daysAgo(CorrelationsView.days[range] ?? 365), to = Fmt.today
        async let a = Correlate.daily(api, x, from: from, to: to, low: low, high: high)
        async let b = Correlate.daily(api, y, from: from, to: to, low: low, high: high)
        return Got(x: try await a, y: try await b)
    }
}

private struct CorrelationResult: View {
    var ask: CorrelationAsk
    var got: CorrelationAsk.Got

    var body: some View {
        let pairs = Correlate.pairs(got.x.values, got.y.values, lag: ask.lag)
        let lx = CorrelationsView.label(ask.x), ly = CorrelationsView.label(ask.y)
        if pairs.count < 5 {
            Card { EmptyNote("Only \(pairs.count) days have both. Pick a longer period or other metrics.") }
        } else {
            let fit = Correlate.pearson(pairs.map(\.x), pairs.map(\.y))
            let rho = Correlate.pearson(Correlate.ranks(pairs.map(\.x)), Correlate.ranks(pairs.map(\.y)))
            let yDec = CorrelationsView.dec(ask.y)
            Card("\(lx) and \(ly)") {
                StatGrid {
                    Stat("Correlation (r)", Fmt.num(fit?.r, 2))
                    Stat("Rank correlation", Fmt.num(rho?.r, 2))
                    Stat("Explains", fit.map { Fmt.num($0.r * $0.r * 100) + "%" } ?? "—", "of the variation")
                    Stat("Days", Fmt.num(Double(pairs.count)))
                    if let fit {
                        Stat("Per 1 \(got.x.unit.isEmpty ? "unit" : got.x.unit) more", (fit.slope > 0 ? "+" : "") + Fmt.num(fit.slope, max(yDec, 2)), got.y.unit)
                    }
                }
                Text(CorrelationResult.words(fit, pairs.count, lx, ly)).font(.subheadline)
                Scatter(pairs: pairs, fit: fit, xLabel: lx + (ask.lag > 0 ? " (day before)" : "") + (got.x.unit.isEmpty ? "" : " · " + got.x.unit),
                        yLabel: ly + (got.y.unit.isEmpty ? "" : " · " + got.y.unit), xDec: CorrelationsView.dec(ask.x), yDec: yDec)
                Text("Each dot is a day (darker is more recent); touch one to open that day. The dashed line is the best straight-line fit. A link isn't proof that one causes the other.")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
    }

    static func words(_ fit: Correlate.Fit?, _ n: Int, _ x: String, _ y: String) -> String {
        guard let r = fit?.r else { return "One of them doesn't change, so there is nothing to compare." }
        var out = "\(n) days show " + Correlate.strength(r)
        if abs(r) >= 0.1 {
            out += ": when " + x.lowercased() + " is higher, " + y.lowercased() + (r > 0 ? " tends to be higher too." : " tends to be lower.")
        } else {
            out += "."
        }
        return out
    }
}

/// A dot per day, the first metric across and the second up, with the straight line that fits them best.
private struct Scatter: View {
    var pairs: [Correlate.Pair]
    var fit: Correlate.Fit?
    var xLabel: String
    var yLabel: String
    var xDec: Int
    var yDec: Int
    @State private var picked: String?

    private static func padded(_ v: [Double]) -> ClosedRange<Double> {
        let lo = v.min() ?? 0, hi = v.max() ?? 1
        let d = hi > lo ? (hi - lo) * 0.05 : 1
        return (lo - d)...(hi + d)
    }

    var body: some View {
        let xd = Scatter.padded(pairs.map(\.x)), yd = Scatter.padded(pairs.map(\.y))
        let count = Double(pairs.count)
        Chart {
            ForEach(Array(pairs.enumerated()), id: \.element.id) { i, p in
                PointMark(x: .value("First", p.x), y: .value("Second", p.y))
                    .foregroundStyle(Palette.brand.opacity(picked == p.id ? 1 : 0.25 + 0.6 * Double(i + 1) / count))
                    .symbolSize(picked == p.id ? 160 : 45)
            }
            if let fit {
                LineMark(x: .value("First", xd.lowerBound), y: .value("Second", fit.intercept + fit.slope * xd.lowerBound), series: .value("Line", "fit"))
                    .foregroundStyle(Color.primary).lineStyle(StrokeStyle(lineWidth: 2, dash: [6, 4]))
                LineMark(x: .value("First", xd.upperBound), y: .value("Second", fit.intercept + fit.slope * xd.upperBound), series: .value("Line", "fit"))
                    .foregroundStyle(Color.primary).lineStyle(StrokeStyle(lineWidth: 2, dash: [6, 4]))
            }
        }
        .chartXScale(domain: xd)
        .chartYScale(domain: yd)
        .chartXAxisLabel(xLabel, alignment: .center)
        .chartYAxisLabel(yLabel)
        .chartPlotStyle { $0.clipped() }
        .chartOverlay { proxy in
            GeometryReader { geo in
                Rectangle().fill(Color.clear).contentShape(Rectangle())
                    .onTapGesture { at in
                        guard let anchor = proxy.plotFrame else { return }
                        let origin = geo[anchor].origin
                        var best: String?, least = CGFloat(30 * 30)
                        for p in pairs {
                            guard let px = proxy.position(forX: p.x), let py = proxy.position(forY: p.y) else { continue }
                            let dx = px + origin.x - at.x, dy = py + origin.y - at.y
                            if dx * dx + dy * dy < least { least = dx * dx + dy * dy; best = p.id }
                        }
                        picked = best
                    }
            }
        }
        .frame(height: 340)
        if let day = picked, let p = pairs.first(where: { $0.id == day }) {
            NavigationLink(value: Route.day(day)) {
                HStack {
                    Text(caption(day, p.x, p.y))
                    Spacer(minLength: 8)
                    Text("Open the day")
                    Image(systemName: "chevron.right")
                }
                .font(.subheadline)
            }
        }
    }

    /// "12 Dec 2026 · 8,412 and 7.1": the day touched and its two values.
    private func caption(_ day: String, _ x: Double, _ y: Double) -> String {
        let when: String = Fmt.day(day).map { Fmt.date($0.timeIntervalSince1970) } ?? day
        let first: String = Fmt.num(x, xDec)
        let second: String = Fmt.num(y, yDec)
        return when + " · " + first + " and " + second
    }
}

/// What else goes with the second metric, the same day and the day before.
struct OthersAsk: Hashable {
    var y: String
    var range: String
    var low: Double
    var high: Double
    var options: [String]

    struct Row: Identifiable {
        var id: String
        /// Same day, day before: the correlation and the days it stands on; nil with fewer than 14 days.
        var same: (r: Double, n: Int)?
        var before: (r: Double, n: Int)?
        var strongest: Double { max(abs(same?.r ?? 0), abs(before?.r ?? 0)) }
    }

    func read(_ api: HealthAPI) async throws -> [Row] {
        let from = Fmt.daysAgo(CorrelationsView.days[range] ?? 365), to = Fmt.today
        let also = ["sleep_analysis", "dietary_carbohydrates", "dietary_energy_consumed", "number_of_alcoholic_beverages", "dietary_caffeine", "time_in_daylight",
                    "mindful_session", "body_mass", "glucose_tir", "glucose_cv", "workout_minutes"]
        var candidates: [String] = []
        for k in HealthType.common + also where options.contains(k) && k != y && !candidates.contains(k) { candidates.append(k) }
        let lo = low, hi = high
        let mine = try await Correlate.daily(api, y, from: from, to: to, low: lo, high: hi)
        let rows = await withTaskGroup(of: Row?.self) { group -> [Row] in
            for k in candidates {
                group.addTask {
                    guard let other = try? await Correlate.daily(api, k, from: from, to: to, low: lo, high: hi) else { return nil }
                    func link(_ lag: Int) -> (r: Double, n: Int)? {
                        let p = Correlate.pairs(other.values, mine.values, lag: lag)
                        guard p.count >= 14, let fit = Correlate.pearson(p.map(\.x), p.map(\.y)) else { return nil }
                        return (fit.r, p.count)
                    }
                    let row = Row(id: k, same: link(0), before: link(1))
                    return row.same == nil && row.before == nil ? nil : row
                }
            }
            var out: [Row] = []
            for await r in group {
                if let r { out.append(r) }
            }
            return out
        }
        return rows.sorted { $0.strongest > $1.strongest }
    }
}

private struct OthersTable: View {
    var rows: [OthersAsk.Row]
    /// A number was touched: plot that metric, the same day (0) or the day before (1).
    var plot: (String, Int) -> Void

    var body: some View {
        if rows.isEmpty {
            EmptyNote("Not enough overlapping days.")
        } else {
            Grid(alignment: .trailing, horizontalSpacing: 12, verticalSpacing: 8) {
                GridRow {
                    Text("Metric").gridColumnAlignment(.leading)
                    Text("Same day")
                    Text("Day before")
                    Text("Days")
                }
                .font(.caption).foregroundStyle(.secondary)
                ForEach(rows) { row in
                    GridRow {
                        Text(CorrelationsView.label(row.id)).font(.subheadline).lineLimit(2)
                        cell(row.same?.r, row.id, 0)
                        cell(row.before?.r, row.id, 1)
                        Text(Fmt.num(Double(max(row.same?.n ?? 0, row.before?.n ?? 0)))).font(.caption).foregroundStyle(.secondary).monospacedDigit()
                    }
                }
            }
            Text("Blue: both go up together. Red: one goes up as the other goes down. Touch a number to plot it. Needs at least 14 days in common.")
                .font(.caption).foregroundStyle(.secondary)
        }
    }

    @ViewBuilder private func cell(_ r: Double?, _ key: String, _ lag: Int) -> some View {
        if let r {
            Button { plot(key, lag) } label: {
                HStack(spacing: 5) {
                    Capsule().fill(r > 0 ? Color(hex: 0x2563eb) : Palette.brand).frame(width: max(2, abs(r) * 36), height: 6)
                    Text(Fmt.num(r, 2)).monospacedDigit()
                }
                .font(.subheadline)
            }
            .buttonStyle(.plain)
        } else {
            Text("—").foregroundStyle(.secondary)
        }
    }
}
