import Charts
import SwiftUI

/// The nights of a period: the averages, the stages of each night, when you went to bed and got up, and one night's
/// stages over time (touch a night in the chart).
struct SleepView: View {
    @EnvironmentObject private var model: HealthModel
    @State private var range = "30"

    var body: some View {
        Page {
            if model.ready {
                Picker("Period", selection: $range) {
                    Text("2 weeks").tag("14")
                    Text("30 days").tag("30")
                    Text("90 days").tag("90")
                    Text("1 year").tag("365")
                }
                .pickerStyle(.segmented)
                Loaded(range, load: { [range] api in
                    try await api.sleep(from: Fmt.daysAgo((Int(range) ?? 30) - 1), to: Fmt.today)
                }) { nights in
                    if nights.isEmpty {
                        Card { EmptyNote("No sleep data in this period.") }
                    } else {
                        SleepPage(nights: nights).id(range)
                    }
                }
            } else if model.problem == nil {
                ProgressView().frame(maxWidth: .infinity, minHeight: 200)
            }
        }
        .navigationTitle("Sleep")
    }
}

private struct SleepPage: View {
    var nights: [SleepNight]
    /// The night whose stages are shown: yyyy-mm-dd, the day it ended. nil: the last one.
    @State private var picked: String?
    @State private var touched: Date?

    /// The stages, as they are stacked from the bottom.
    static let stack = ["deep", "core", "rem", "asleep", "awake"]

    private struct Bar: Identifiable {
        var id: String
        var day: Date
        var stage: String
        var minutes: Double
    }
    private struct Clock: Identifiable {
        var id: String
        var day: Date
        var what: String
        var minutes: Double
    }

    /// A time of day as minutes from noon, so that 23:30 and 00:30 average to midnight.
    static func clock(_ t: Double) -> Double {
        let c = Calendar.current.dateComponents([.hour, .minute], from: Date(timeIntervalSince1970: t))
        let m = Double((c.hour ?? 0) * 60 + (c.minute ?? 0)) - 720
        return m < 0 ? m + 1440 : m
    }
    static func clockText(_ m: Double?) -> String {
        guard let m, m.isFinite else { return "—" }
        let x = ((Int((m + 720).rounded()) % 1440) + 1440) % 1440
        return String(format: "%02d:%02d", x / 60, x % 60)
    }
    private func average(_ f: (SleepNight) -> Double?) -> Double? {
        Stats.mean(nights.compactMap(f).filter { $0.isFinite })
    }

    var body: some View {
        let used = SleepPage.stack.filter { k in nights.contains { ($0.stages[k] ?? 0) > 0 } }
        let stages = Hypnogram.stages.filter { used.contains($0.key) }.sorted { (SleepPage.stack.firstIndex(of: $0.key) ?? 0) < (SleepPage.stack.firstIndex(of: $1.key) ?? 0) }
        let beds = nights.filter { $0.start > 0 }.map { SleepPage.clock($0.start) }
        let bedMean = Stats.mean(beds)
        let spread: Double? = beds.count > 1 && bedMean != nil ? (beds.reduce(0) { $0 + pow($1 - (bedMean ?? 0), 2) } / Double(beds.count)).squareRoot() : nil
        let long = Double(nights.filter { $0.asleep >= 420 }.count) / Double(nights.count)
        let night = picked ?? nights.last?.date ?? ""
        Card {
            StatGrid {
                Stat("Avg asleep", Fmt.hm(average { $0.asleep }))
                Stat("Avg in bed", Fmt.hm(average { ($0.inBed ?? 0) > 0 ? $0.inBed : nil }))
                Stat("Avg bedtime", SleepPage.clockText(bedMean))
                Stat("Avg wake", SleepPage.clockText(average { $0.end > 0 ? SleepPage.clock($0.end) : nil }))
                Stat("Bedtime spread", spread.map { "±" + Fmt.num($0) + " min" } ?? "—")
                Stat("Avg deep", Fmt.hm(average { $0.stages["deep"] }))
                Stat("Avg REM", Fmt.hm(average { $0.stages["rem"] }))
                Stat("Nights ≥ 7 h", Fmt.num(long * 100) + "%")
            }
        }
        Card("Sleep stages per night") {
            stagesChart(stages)
            Text("Touch a night for its timeline. When several apps record the same night, the one with the most sleep is used.")
                .font(.caption).foregroundStyle(.secondary)
        }
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 320), spacing: 14, alignment: .top)], spacing: 14) {
            Card("Bedtime and wake time") { clockChart }
            NightCard(date: night, used: stages)
        }
    }

    private func stagesChart(_ stages: [Hypnogram.Stage]) -> some View {
        var bars: [Bar] = []
        for n in nights {
            guard let day = Fmt.day(n.date) else { continue }
            for st in stages {
                let m = n.stages[st.key] ?? 0
                if m > 0 { bars.append(Bar(id: n.date + st.key, day: day, stage: st.name, minutes: m)) }
            }
        }
        return Chart(bars) { b in
            BarMark(x: .value("Night", b.day, unit: .day), y: .value("Minutes", b.minutes))
                .foregroundStyle(by: .value("Stage", b.stage))
        }
        .chartForegroundStyleScale(domain: stages.map(\.name), range: stages.map(\.color))
        .chartYAxis {
            AxisMarks(values: .stride(by: 120)) { v in
                AxisGridLine()
                AxisValueLabel { if let m = v.as(Double.self) { Text(Fmt.num(m / 60) + "h") } }
            }
        }
        .chartXSelection(value: $touched)
        .onChange(of: touched) { _, at in
            guard let at else { return }
            let near = nights.min { a, b in
                abs((Fmt.day(a.date) ?? at).timeIntervalSince(at) + 43200) < abs((Fmt.day(b.date) ?? at).timeIntervalSince(at) + 43200)
            }
            if let near { picked = near.date }
        }
        .frame(height: 260)
    }

    private var clockChart: some View {
        var marks: [Clock] = []
        for n in nights {
            guard let day = Fmt.day(n.date) else { continue }
            if n.start > 0 { marks.append(Clock(id: n.date + "b", day: day, what: "Bedtime", minutes: SleepPage.clock(n.start))) }
            if n.end > 0 { marks.append(Clock(id: n.date + "w", day: day, what: "Wake", minutes: SleepPage.clock(n.end))) }
        }
        let ys = marks.map(\.minutes)
        let lo = min(ys.min() ?? 480, 480) - 30, hi = max(ys.max() ?? 1260, 1260) + 30
        return Chart(marks) { m in
            LineMark(x: .value("Night", m.day), y: .value("Time", m.minutes), series: .value("What", m.what))
                .foregroundStyle(by: .value("What", m.what)).lineStyle(StrokeStyle(lineWidth: 1))
            PointMark(x: .value("Night", m.day), y: .value("Time", m.minutes))
                .foregroundStyle(by: .value("What", m.what)).symbolSize(18)
        }
        .chartForegroundStyleScale(domain: ["Bedtime", "Wake"], range: [Color(hex: 0x8b5cf6), Color(hex: 0xf59e0b)])
        .chartYScale(domain: lo...hi)
        .chartYAxis {
            AxisMarks(values: .stride(by: 180)) { v in
                AxisGridLine()
                AxisValueLabel { if let m = v.as(Double.self) { Text(SleepPage.clockText(m)) } }
            }
        }
        .frame(height: 230)
    }
}

/// One night: its stages over time, how long each took, and the way to the day after.
private struct NightCard: View {
    var date: String
    var used: [Hypnogram.Stage]

    var body: some View {
        let title = Fmt.day(date).map { "Night of " + $0.formatted(.dateTime.weekday(.wide).month(.wide).day()) } ?? "Night"
        Card(title) {
            Loaded(date, load: { [date] api in try await api.night(date) }) { night in
                if let n = night {
                    Hypnogram(night: n)
                    StatGrid {
                        Stat("Asleep", Fmt.hm(n.asleep))
                        ForEach(used, id: \.key) { st in Stat(st.name, Fmt.hm(n.stages[st.key] ?? 0)) }
                    }
                    HStack {
                        if let src = n.source, !src.isEmpty { Text("Source: " + src).foregroundStyle(.secondary) }
                        Spacer(minLength: 8)
                        NavigationLink(value: Route.day(date)) { Text("The day after") }
                    }
                    .font(.caption)
                } else {
                    EmptyNote("No stage data.")
                }
            }
        }
    }
}
