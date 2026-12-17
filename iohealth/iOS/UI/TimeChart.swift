import Charts
import SwiftUI

/// A value at a time; `seg` splits a line where the readings stop for a while.
struct ChartPoint: Identifiable, Hashable {
    var id: Int
    var t: Date
    var v: Double
    var seg = 0
    var lo: Double?
    var hi: Double?
}

/// A span of time shaded behind a chart (asleep, a workout).
struct Shade: Identifiable, Hashable {
    var id: Int
    var from: Date
    var to: Date
    var color: Color
}

/// One series over time, as a line or as bars, with spans shaded behind it and a cursor: touch the chart and it shows
/// the value there. Charts given the same cursor move together.
struct TimeChart: View {
    var points: [ChartPoint]
    var color: Color
    var domain: ClosedRange<Date>
    var bars = false
    /// What a bar spans: an hour, a day…
    var barUnit: Calendar.Component = .hour
    var shades: [Shade] = []
    /// A band of values behind the line (the glucose target).
    var band: ClosedRange<Double>?
    /// A dashed line across (a goal).
    var rule: Double?
    /// The range between each point's lo and hi, shaded.
    var range = false
    /// A second, dashed line (the period compared with).
    var other: [ChartPoint] = []
    var fromZero = false
    var inverted = false
    var dots = false
    var height: CGFloat = 180
    var xValues: AxisMarkValues = .automatic(desiredCount: 5)
    var xFormat: Date.FormatStyle = .dateTime.month(.abbreviated).day()
    var value: (Double) -> String = { Fmt.compact($0) }
    var axis: (Double) -> String = { Fmt.compact($0) }
    @Binding var cursor: Date?
    @State private var labelWidth: CGFloat = 0

    private var yDomain: ClosedRange<Double> {
        var ys = points.map(\.v) + other.map(\.v)
        if range {
            for p in points {
                if let lo = p.lo { ys.append(lo) }
                if let hi = p.hi { ys.append(hi) }
            }
        }
        if let band { ys += [band.lowerBound, band.upperBound] }
        if let rule { ys.append(rule) }
        var lo = ys.min() ?? 0, hi = ys.max() ?? 1
        if bars || fromZero { lo = min(0, lo) }
        if hi == lo { hi += 1; lo -= bars || fromZero ? 0 : 1 }
        let pad = (hi - lo) * 0.08
        return (bars || fromZero ? lo : lo - pad)...(hi + pad)
    }

    private func nearest(_ at: Date) -> ChartPoint? {
        points.min { abs($0.t.timeIntervalSince(at)) < abs($1.t.timeIntervalSince(at)) }
    }

    var body: some View {
        let y = yDomain
        // an inverted axis (pace: faster is higher) is drawn as the mirror of the values
        let m: (Double) -> Double = { inverted ? y.upperBound + y.lowerBound - $0 : $0 }
        Chart {
            ForEach(shades) { s in
                RectangleMark(xStart: .value("From", max(s.from, domain.lowerBound)), xEnd: .value("To", min(s.to, domain.upperBound)),
                              yStart: .value("Low", y.lowerBound), yEnd: .value("High", y.upperBound))
                    .foregroundStyle(s.color)
            }
            if let band {
                RectangleMark(xStart: .value("From", domain.lowerBound), xEnd: .value("To", domain.upperBound),
                              yStart: .value("Low", m(band.lowerBound)), yEnd: .value("High", m(band.upperBound)))
                    .foregroundStyle(Palette.ok.opacity(0.10))
            }
            if range {
                ForEach(points) { p in
                    if let lo = p.lo, let hi = p.hi {
                        AreaMark(x: .value("Time", p.t), yStart: .value("Min", m(lo)), yEnd: .value("Max", m(hi)), series: .value("Band", "r\(p.seg)"))
                            .foregroundStyle(color.opacity(0.14))
                    }
                }
            }
            ForEach(points) { p in
                if bars {
                    BarMark(x: .value("Time", p.t, unit: barUnit), y: .value("Value", p.v)).foregroundStyle(color.opacity(0.8))
                } else {
                    LineMark(x: .value("Time", p.t), y: .value("Value", m(p.v)), series: .value("Line", "a\(p.seg)"))
                        .foregroundStyle(color).lineStyle(StrokeStyle(lineWidth: 1.8))
                    // a single point draws no line: a dot shows it
                    if dots || points.count == 1 {
                        PointMark(x: .value("Time", p.t), y: .value("Value", m(p.v))).foregroundStyle(color).symbolSize(16)
                    }
                }
            }
            ForEach(other) { p in
                LineMark(x: .value("Time", p.t), y: .value("Value", m(p.v)), series: .value("Line", "b\(p.seg)"))
                    .foregroundStyle(color.opacity(0.6)).lineStyle(StrokeStyle(lineWidth: 1.5, dash: [6, 4]))
            }
            if let rule {
                RuleMark(y: .value("Goal", m(rule))).foregroundStyle(Palette.ok).lineStyle(StrokeStyle(lineWidth: 1.5, dash: [6, 4]))
            }
            if let cursor, let p = nearest(cursor) {
                RuleMark(x: .value("Time", p.t)).foregroundStyle(Color.secondary.opacity(0.5)).lineStyle(StrokeStyle(lineWidth: 1))
            }
        }
        // what lies partly outside the domain (a week or a bar that began before the range, the line to the point
        // before it) is cut at the plot's edge, not drawn over the axis and the card
        .chartPlotStyle { $0.clipped() }
        .chartOverlay { proxy in
            // the touched value above the plot, outside the clipping, kept within the chart's width
            GeometryReader { geo in
                if let cursor, let p = nearest(cursor), let plot = proxy.plotFrame, let x = proxy.position(forX: p.t) {
                    let f = geo[plot]
                    Text(value(p.v)).font(.caption2.weight(.semibold)).monospacedDigit()
                        .padding(.horizontal, 5).padding(.vertical, 2)
                        .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 5))
                        .fixedSize()
                        .onGeometryChange(for: CGFloat.self, of: { $0.size.width }) { labelWidth = $0 }
                        .position(x: min(max(f.minX + x, labelWidth / 2), geo.size.width - labelWidth / 2), y: f.minY - 10)
                }
            }
        }
        .chartXScale(domain: domain)
        .chartYScale(domain: y)
        .chartYAxis {
            let ticks = Self.ticks(y, count: min(5, max(3, Int(height / 50)))), labels = Self.labels(ticks, axis)
            AxisMarks(values: ticks.values.map(m)) { v in
                AxisGridLine()
                AxisValueLabel { Text(labels[v.index]) }
            }
        }
        .chartXAxis {
            AxisMarks(values: xValues) { _ in
                AxisGridLine()
                AxisValueLabel(format: xFormat)
            }
        }
        .chartLegend(.hidden)
        .chartXSelection(value: $cursor)
        .frame(height: height)
        // room above the plot for the value of the touched point, which is drawn above it, clear of the title
        .padding(.top, 18)
    }
}

extension TimeChart {
    /// The y axis's ticks: about `count`, a round step apart (1, 2 or 5 × a power of ten, and 25, 250… as for glucose),
    /// as Swift Charts picks them; not 0.25, whose ticks (81.75 kg) would read rounded.
    static func ticks(_ r: ClosedRange<Double>, count: Int) -> (values: [Double], step: Double) {
        let raw = (r.upperBound - r.lowerBound) / Double(count)
        guard raw > 0, raw.isFinite else { return ([r.lowerBound], 1) }
        let mag = pow(10, floor(log10(raw))), n = raw / mag
        let step = (n < 1.5 ? 1 : n < 2.25 ? 2 : n < 3.5 ? (mag >= 10 ? 2.5 : n < 3 ? 2 : 5) : n < 7 ? 5 : 10) * mag
        let values = stride(from: (r.lowerBound / step).rounded(.up), through: (r.upperBound / step).rounded(.down), by: 1).map { $0 * step }
        return (values, step)
    }

    /// The ticks' labels; where two would read the same (181.5 lb and 182 lb are both "182" in Fmt.compact), the
    /// decimals the step needs, as the web app's charts.js does.
    static func labels(_ ticks: (values: [Double], step: Double), _ format: (Double) -> String) -> [String] {
        let labels = ticks.values.map(format)
        guard Set(labels).count < labels.count else { return labels }
        let dec = (0...3).first { d in abs((ticks.step * pow(10, Double(d))).rounded() - ticks.step * pow(10, Double(d))) < 1e-6 } ?? 3
        return ticks.values.map { Fmt.num($0, dec) }
    }
}

extension Array where Element == ChartPoint {
    /// Points from (seconds, value) pairs; a gap longer than `gap` seconds starts a new piece of the line.
    static func from(_ pairs: [(Double, Double)], gap: Double? = nil) -> [ChartPoint] {
        var seg = 0, out: [ChartPoint] = []
        out.reserveCapacity(pairs.count)
        for (i, p) in pairs.enumerated() {
            if let gap, i > 0, p.0 - pairs[i - 1].0 > gap { seg += 1 }
            out.append(ChartPoint(id: i, t: Date(timeIntervalSince1970: p.0), v: p.1, seg: seg))
        }
        return out
    }

    /// At most about `count` points, keeping the shape: of each run the lowest and the highest.
    func thinned(to count: Int) -> [ChartPoint] {
        guard self.count > count, count > 4 else { return self }
        let step = Int((Double(self.count) / Double(count / 2)).rounded(.up))
        var out: [ChartPoint] = []
        var i = 0
        while i < self.count {
            let run = self[i..<Swift.min(i + step, self.count)]
            if let lo = run.min(by: { $0.v < $1.v }), let hi = run.max(by: { $0.v < $1.v }) {
                if lo.id == hi.id { out.append(lo) } else { out += lo.id < hi.id ? [lo, hi] : [hi, lo] }
            }
            i += step
        }
        return out
    }
}
