import Charts
import SwiftUI

/// The workouts of a period, of one activity or all: totals, a year's calendar, time per week or month, training load
/// (fitness, fatigue and form from heart-rate TRIMP), and the list.
struct WorkoutsView: View {
    @EnvironmentObject private var model: HealthModel
    @State private var type = ""
    @State private var range = "365"

    var body: some View {
        Page {
            if model.ready {
                Loaded(load: { api -> WorkoutsData in
                    async let all = api.workouts()
                    async let profile = try? api.profile()
                    return WorkoutsData(all: try await all, profile: await profile)
                }) { data in
                    if data.all.isEmpty {
                        Card { EmptyNote("No workouts yet.") }
                    } else {
                        WorkoutsPage(data: data, type: $type, range: $range)
                    }
                }
            } else if model.problem == nil {
                ProgressView().frame(maxWidth: .infinity, minHeight: 200)
            }
        }
        .navigationTitle("Workouts")
    }
}

struct WorkoutsData {
    var all: [Workout]
    var profile: Profile?
}

private struct WorkoutsPage: View {
    @EnvironmentObject private var model: HealthModel
    var data: WorkoutsData
    @Binding var type: String
    @Binding var range: String

    private var now: Double { Date().timeIntervalSince1970 }

    /// The period picked, in seconds: (from, to).
    private var period: (Double, Double) {
        if range == "all" { return (0, .infinity) }
        if range.hasPrefix("y"), let y = Int(range.dropFirst()) {
            let cal = Calendar.current
            let a = cal.date(from: DateComponents(year: y, month: 1, day: 1)) ?? Date(), b = cal.date(from: DateComponents(year: y + 1, month: 1, day: 1)) ?? Date()
            return (a.timeIntervalSince1970, b.timeIntervalSince1970)
        }
        return (now - (Double(range) ?? 365) * 86400, .infinity)
    }

    var body: some View {
        let all = data.all
        let (from, to) = period
        let ws = all.filter { (type.isEmpty || $0.activityType == type) && $0.start >= from && $0.start < to }
        var counts: [String: Int] = [:]
        for w in all { counts[w.activityType, default: 0] += 1 }
        let years = Set(all.map { Calendar.current.component(.year, from: Date(timeIntervalSince1970: $0.start)) }).sorted(by: >)
        let oldest = all.last?.start ?? now
        let spanDays = (min(to, now) - (from > 0 ? from : oldest)) / 86400
        let monthly = spanDays > 400
        let year = range.hasPrefix("y") ? Int(range.dropFirst()) : nil
        let starts = WorkoutsPage.starts(year: year, from: from, to: to, spanDays: spanDays, monthly: monthly)
        return Group {
            HStack {
                Picker("Activity", selection: $type) {
                    Text("All activities (\(all.count))").tag("")
                    ForEach(counts.sorted { $0.value > $1.value }, id: \.key) { t, n in Text("\(Activity.name(t)) (\(n))").tag(t) }
                }
                Picker("Period", selection: $range) {
                    Text("Last 90 days").tag("90")
                    Text("Last 12 months").tag("365")
                    ForEach(years, id: \.self) { y in Text(String(y)).tag("y\(y)") }
                    Text("All time").tag("all")
                }
                Spacer()
            }
            .pickerStyle(.menu)
            Card { totals(ws, from: from, to: to) }
            Card("Calendar") {
                WorkoutCalendar(workouts: ws, end: year.flatMap { Calendar.current.date(from: DateComponents(year: $0, month: 12, day: 31)) } ?? Date())
                Text("Each square is a day, darker for more workout time. Tap one to open that day.").font(.caption).foregroundStyle(.secondary)
            }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 320), spacing: 14, alignment: .top)], spacing: 14) {
                Card(monthly ? "Time per month" : "Time per week") {
                    VolumeChart(workouts: ws, starts: starts, monthly: monthly)
                }
                Card("Training load") {
                    TrainingLoad(workouts: all.filter { type.isEmpty || $0.activityType == type }, profile: data.profile, maxHrSetting: model.settings.maxHr,
                                 from: from, to: min(to, now))
                }
            }
            Card("\(ws.count) workouts") {
                WorkoutList(workouts: Array(ws.prefix(300)), showTime: true)
                if ws.count > 300 {
                    Text("Showing the latest 300; narrow the range to see others.").font(.caption).foregroundStyle(.secondary)
                }
            }
        }
    }

    /// The weeks or months the volume chart shows: those of a past year, or the last ones up to now.
    static func starts(year: Int?, from: Double, to: Double, spanDays: Double, monthly: Bool) -> [Date] {
        if year != nil {
            var out: [Date] = []
            var d = monthly ? VolumeChart.monthStart(Date(timeIntervalSince1970: from)) : VolumeChart.weekStart(Date(timeIntervalSince1970: from))
            while d.timeIntervalSince1970 < to, out.count < 400 {
                out.append(d)
                d = Calendar.current.date(byAdding: monthly ? .month : .day, value: monthly ? 1 : 7, to: d) ?? d.addingTimeInterval(7 * 86400)
            }
            return out
        }
        let periods = monthly ? Int((spanDays / 30.4).rounded(.up)) + 1 : max(4, Int((min(spanDays, 3650) / 7).rounded(.up)) + 1)
        return VolumeChart.last(min(periods, monthly ? 240 : 60), monthly: monthly)
    }

    private func totals(_ ws: [Workout], from: Double, to: Double) -> some View {
        let time = ws.reduce(0) { $0 + $1.duration }
        let dist = Fmt.distParts(ws.reduce(0) { $0 + ($1.distance ?? 0) })
        let weeks = max(1, (min(to, now) - max(from, ws.last?.start ?? from)) / (7 * 86400))
        return StatGrid {
            Stat("Workouts", Fmt.num(Double(ws.count)))
            Stat("Time", Fmt.hm(time / 60))
            Stat("Distance", dist.0, dist.1)
            Stat("Energy", Fmt.num(ws.reduce(0) { $0 + ($1.energy ?? 0) }), "kcal")
            Stat("Climbing", Fmt.elev(ws.reduce(0) { $0 + ($1.elevation ?? 0) }))
            Stat("Avg per week", Fmt.hm(time / 60 / weeks))
        }
    }
}

/// The days of a year up to `end` as squares, a column per week (Monday on top), darker for more workout time. Shows
/// as many of the latest weeks as fit the width.
struct WorkoutCalendar: View {
    var workouts: [Workout]
    var end: Date

    private struct Week: Identifiable {
        var id: Int
        var days: [Date?]
    }

    var body: some View {
        var minutes: [String: Double] = [:]
        for w in workouts { minutes[Fmt.isoDate(Date(timeIntervalSince1970: w.start)), default: 0] += w.duration / 60 }
        let top = max(60, minutes.values.max() ?? 0)
        let cal = Calendar.current
        let last = cal.startOfDay(for: end)
        let first = VolumeChart.weekStart(cal.date(byAdding: .day, value: -364, to: last) ?? last)
        var weeks: [Week] = []
        var d = first
        while d <= last, weeks.count < 60 {
            weeks.append(Week(id: weeks.count, days: (0..<7).map { i in
                let day = cal.date(byAdding: .day, value: i, to: d) ?? d
                return day <= last ? day : nil
            }))
            d = cal.date(byAdding: .day, value: 7, to: d) ?? d.addingTimeInterval(7 * 86400)
        }
        return ViewThatFits(in: .horizontal) {
            grid(weeks, minutes, top)
            grid(weeks.suffix(40), minutes, top)
            grid(weeks.suffix(26), minutes, top)
            grid(weeks.suffix(18), minutes, top)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func grid(_ weeks: some RandomAccessCollection<Week>, _ minutes: [String: Double], _ top: Double) -> some View {
        let cell: CGFloat = 13, gap: CGFloat = 3
        return HStack(alignment: .top, spacing: gap) {
            ForEach(Array(weeks)) { week in
                VStack(spacing: gap) {
                    Text(label(week)).font(.system(size: 9)).foregroundStyle(.secondary).fixedSize().frame(width: cell, height: 12, alignment: .leading)
                    ForEach(0..<7, id: \.self) { i in
                        if let day = week.days[i] {
                            square(day, minutes[Fmt.isoDate(day)] ?? 0, top, cell)
                        } else {
                            Color.clear.frame(width: cell, height: cell)
                        }
                    }
                }
            }
        }
    }

    private func square(_ day: Date, _ m: Double, _ top: Double, _ cell: CGFloat) -> some View {
        NavigationLink(value: Route.day(Fmt.isoDate(day))) {
            RoundedRectangle(cornerRadius: 2)
                .fill(m > 0 ? Palette.brand.opacity(0.25 + 0.75 * min(1, m / top)) : Color(.systemFill))
                .frame(width: cell, height: cell)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(day.formatted(.dateTime.weekday().day().month()) + ": " + (m > 0 ? Fmt.hm(m) : "no workouts"))
    }

    /// The month's name over the week its first Monday falls in.
    private func label(_ week: Week) -> String {
        guard let monday = week.days.first ?? nil, Calendar.current.component(.day, from: monday) <= 7 else { return "" }
        return monday.formatted(.dateTime.month(.abbreviated))
    }
}

/// Banister TRIMP per day from each workout's average heart rate, then the exponentially weighted fitness (42 days)
/// and fatigue (7 days); form is fitness less fatigue.
struct TrainingLoad: View {
    var workouts: [Workout]
    var profile: Profile?
    var maxHrSetting: Double?
    var from: Double
    var to: Double

    private struct Point: Identifiable {
        var id: String
        var t: Date
        var v: Double
        var line: String
    }

    private func work() -> (points: [Point], bars: [Point], note: String?) {
        let maxHr = maxHrSetting ?? profile?.maxHr ?? 0, rest = profile?.restingHr ?? 60
        guard maxHr > 0, maxHr > rest else { return ([], [], "Needs a maximum heart rate (Settings on the web) or your date of birth.") }
        let male = profile?.characteristics?["biologicalSex"] == "2"
        let cal = Calendar.current
        var daily: [Date: Double] = [:]
        for w in workouts {
            guard let hr = w.hrAvg, hr > 0 else { continue }
            let hrr = max(0, min(1, (hr - rest) / (maxHr - rest)))
            daily[cal.startOfDay(for: Date(timeIntervalSince1970: w.start)), default: 0] += (w.duration / 60) * hrr * 0.64 * exp((male ? 1.92 : 1.67) * hrr)
        }
        guard var d = daily.keys.min() else { return ([], [], "No workouts with heart rate.") }
        var ctl = 0.0, atl = 0.0, points: [Point] = [], bars: [Point] = []
        while d.timeIntervalSince1970 <= to {
            let x = daily[d] ?? 0
            ctl += (x - ctl) / 42
            atl += (x - atl) / 7
            if d.timeIntervalSince1970 >= from - 86400 {
                let key = String(d.timeIntervalSince1970)
                points.append(Point(id: "fit" + key, t: d, v: ctl, line: "Fitness"))
                points.append(Point(id: "fat" + key, t: d, v: atl, line: "Fatigue"))
                points.append(Point(id: "form" + key, t: d, v: ctl - atl, line: "Form"))
                if x > 0 { bars.append(Point(id: "load" + key, t: d, v: x, line: "Daily TRIMP")) }
            }
            d = cal.date(byAdding: .day, value: 1, to: d) ?? d.addingTimeInterval(86400)
        }
        // a line of a point a day: of a long period, every nth day
        let days = points.count / 3, step = max(1, days / 400)
        if step > 1 { points = points.enumerated().filter { ($0.offset / 3) % step == 0 }.map(\.element) }
        return (points, bars, points.isEmpty ? "No data in this range." : nil)
    }

    var body: some View {
        let got = work()
        if let note = got.note {
            EmptyNote(note)
        } else {
            // the bars are drawn to their own scale: the highest day as high as the highest line
            let high = max(1, got.points.map(\.v).max() ?? 1), top = max(1, got.bars.map(\.v).max() ?? 1)
            Chart {
                ForEach(got.bars) { b in
                    BarMark(x: .value("Day", b.t, unit: .day), y: .value("Load", b.v / top * high)).foregroundStyle(Color.secondary.opacity(0.35))
                }
                ForEach(got.points) { p in
                    LineMark(x: .value("Day", p.t), y: .value("Load", p.v))
                        .foregroundStyle(by: .value("Line", p.line))
                        .lineStyle(StrokeStyle(lineWidth: 1.8, dash: p.line == "Form" ? [4, 3] : []))
                }
            }
            .chartForegroundStyleScale(domain: ["Fitness", "Fatigue", "Form"], range: [Color(hex: 0x2563eb), Color(hex: 0xe8445a), Color(hex: 0x16a34a)])
            .frame(height: 220)
            Text("Fitness is the 42-day and fatigue the 7-day weighted average of daily TRIMP (heart-rate based effort, max HR \(Fmt.num(maxHrSetting ?? profile?.maxHr)), resting \(Fmt.num(profile?.restingHr))). Form = fitness − fatigue. Grey bars: the daily TRIMP, to its own scale. Workouts without heart rate are skipped.")
                .font(.caption).foregroundStyle(.secondary)
        }
    }
}
