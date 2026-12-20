import SwiftUI

/// Something worth a look on the dashboard: good, warn or bad, the most serious first.
struct HeadsUp: Identifiable, Hashable {
    enum Level: Int { case bad, warn, good }
    var id: String
    var level: Level
    var text: String
    var route: Route?
}

/// Today's rings, last night, glucose, a card per metric with its trend, the recent workouts and the weeks' training
/// time; on top, what is worth a look. The same figures and rules as the web app's dashboard.
struct DashboardView: View {
    @EnvironmentObject private var model: HealthModel
    @State private var alerts: [String: HeadsUp] = [:]

    static let kpis = ["step_count", "active_energy_burned", "apple_exercise_time", "distance_walking_running", "flights_climbed",
        "resting_heart_rate", "heart_rate_variability_sdnn", "walking_heart_rate_average", "vo2_max", "body_mass", "respiratory_rate",
        "oxygen_saturation", "time_in_daylight", "apple_sleeping_wrist_temperature"]

    private func note(_ key: String, _ alert: HeadsUp?) {
        if alerts[key] != alert { alerts[key] = alert }
    }

    var body: some View {
        let s = model.settings
        let glucose = model.has("blood_glucose") && s.sectionOn("glucose")
        var seen = Set<String>()
        let shown = (DashboardView.kpis + s.goals.map(\.type)).filter { model.has($0) && seen.insert($0).inserted }
        return Page {
            NavigationLink(value: Route.day(Fmt.today)) {
                Label("Today in detail", systemImage: "chevron.right").labelStyle(.titleAndIcon).font(.subheadline)
            }
            if !alerts.isEmpty {
                Card("Heads-up") {
                    ForEach(alerts.values.sorted { ($0.level.rawValue, $0.id) < ($1.level.rawValue, $1.id) }) { a in
                        AlertRow(alert: a)
                    }
                }
            }
            if model.ready {
                Columns(minimum: 420) {
                    if s.sectionOn("activity") { RingsCard() }
                    if s.sectionOn("sleep") { LastNightCard() }
                }
                if glucose { GlucoseCard() }
                if shown.isEmpty {
                    Card { EmptyNote("No samples yet. Sync from the iPhone and they show up here.") }
                } else {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 158), spacing: 12, alignment: .top)], spacing: 12) {
                        ForEach(shown, id: \.self) { t in
                            if let info = model.types[t] { KpiCard(info: info, note: note) }
                        }
                    }
                }
                if s.sectionOn("workouts") { RecentWorkouts() }
                AlertSources(glucose: glucose, note: note)
            } else if model.problem == nil {
                ProgressView().frame(maxWidth: .infinity, minHeight: 200)
            }
        }
        .navigationTitle("Dashboard")
        .onChange(of: model.version) { _, _ in alerts = [:] }
    }
}

private struct AlertRow: View {
    var alert: HeadsUp

    var body: some View {
        let icon = alert.level == .good ? "checkmark.circle.fill" : "exclamationmark.triangle.fill"
        let color = alert.level == .good ? Palette.ok : alert.level == .warn ? Palette.warn : Palette.bad
        let row = HStack(alignment: .firstTextBaseline, spacing: 8) {
            Image(systemName: icon).foregroundStyle(color)
            Text(alert.text).font(.subheadline).frame(maxWidth: .infinity, alignment: .leading)
            if alert.route != nil { Image(systemName: "chevron.right").font(.caption).foregroundStyle(.tertiary) }
        }
        if let route = alert.route {
            NavigationLink(value: route) { row }.buttonStyle(.plain)
        } else {
            row
        }
    }
}

/// The alerts that are not a metric's own: no sync for a while, glucose over the last week, outside your usual.
private struct AlertSources: View {
    @EnvironmentObject private var model: HealthModel
    var glucose: Bool
    var note: (String, HeadsUp?) -> Void

    var body: some View {
        Color.clear.frame(height: 0)
            .task(id: model.version) {
                guard let api = model.api else { return }
                let s = model.settings
                let syncH = s.alert("sync")
                if syncH > 0, let l = try? await api.lastSync(), Date().timeIntervalSince1970 - l.at > syncH * 3600 {
                    note("sync", HeadsUp(id: "sync", level: .warn, text: "No sync from the iPhone for \(Fmt.ago(l.at).replacingOccurrences(of: " ago", with: "")). Open the app on the phone to send the latest data.", route: nil))
                } else {
                    note("sync", nil)
                }
                if glucose, let g = try? await api.glucose(from: Fmt.daysAgo(6), to: Fmt.today, low: s.glucoseLow, high: s.glucoseHigh),
                   g.stats.readings > 0, g.stats.perDay >= 50 {
                    model.noteGlucoseUnit(g.recordedUnit)
                    let tir = g.stats.ranges.inRange * 100, want = s.alert("tir"), lows = s.alert("lows")
                    if lows > 0, Double(g.stats.lows) >= lows {
                        note("lows", HeadsUp(id: "lows", level: .bad, text: "\(g.stats.lows) low\(g.stats.lows == 1 ? "" : "s") (under \(Fmt.g(g.target.first)) \(Fmt.gUnit) for 15 minutes or more) in the last 7 days.", route: nil))
                    }
                    if want > 0, tir < want {
                        note("tir", HeadsUp(id: "tir", level: .warn, text: "Glucose time in range was \(Fmt.num(tir))% over the last 7 days, under your \(Fmt.num(want))% target.", route: nil))
                    } else if want > 0 {
                        note("tir", HeadsUp(id: "tir", level: .good, text: "Glucose time in range \(Fmt.num(tir))% over the last 7 days.", route: nil))
                    }
                }
                // outside your usual (resting heart rate, heart rate variability, sleep): worked out by the server
                for f in (try? await api.usual()) ?? [] {
                    let route: Route? = f.key == "sleep" ? nil : .metrics(["heart_rate_variability_sdnn", "resting_heart_rate"], range: "90d")
                    note("usual " + f.key, HeadsUp(id: "usual " + f.key, level: .warn, text: "\(f.title): \(f.body)", route: route))
                }
            }
    }
}

private struct RingsCard: View {
    var body: some View {
        Card("Activity rings") {
            Loaded(load: { try await $0.activity(from: Fmt.daysAgo(6), to: Fmt.today) }) { days in
                let byDate = Dictionary(days.map { ($0.date, $0) }, uniquingKeysWith: { a, _ in a })
                if let t = byDate[Fmt.today] ?? days.last {
                    HStack(spacing: 18) {
                        Rings(day: t, size: 116)
                        VStack(alignment: .leading, spacing: 6) {
                            line("Move", t.move, t.moveGoal, "kcal", Palette.move)
                            line("Exercise", t.exercise, t.exerciseGoal, "min", Palette.exercise)
                            line("Stand", t.stand, t.standGoal, "h", Palette.stand)
                        }
                    }
                    HStack(spacing: 0) {
                        ForEach((0..<7).reversed(), id: \.self) { i in
                            let d = Fmt.daysAgo(i)
                            VStack(spacing: 3) {
                                Rings(day: byDate[d], size: 34)
                                Text((Fmt.day(d) ?? Date()).formatted(.dateTime.weekday(.narrow))).font(.caption2).foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity)
                        }
                    }
                    Text(t.date == Fmt.today ? "Today" : "Latest day: \(t.date)").font(.caption).foregroundStyle(.secondary)
                } else {
                    EmptyNote("No activity summaries yet.")
                }
            }
        }
    }

    private func line(_ label: String, _ v: Double?, _ goal: Double?, _ unit: String, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(label).font(.caption).foregroundStyle(.secondary)
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text("\(Fmt.num(v))/\(Fmt.num(goal))").font(.title3.bold()).foregroundStyle(color).monospacedDigit()
                Text(unit).font(.caption).foregroundStyle(.secondary)
            }
        }
    }
}

private struct LastNightCard: View {
    var body: some View {
        Card("Last night") {
            Loaded(load: { try await $0.sleep(from: Fmt.daysAgo(14), to: Fmt.today) }) { nights in
                if let last = nights.last {
                    StatGrid(minimum: 92) {
                        Stat("Asleep", Fmt.hm(last.asleep))
                        Stat("Bedtime", last.start > 0 ? Fmt.time(last.start) : "—")
                        Stat("Woke up", last.end > 0 ? Fmt.time(last.end) : "—")
                        Stat("Deep", Fmt.hm(last.stage("deep")))
                        Stat("REM", Fmt.hm(last.stage("rem")))
                        Stat("14-night average", Fmt.hm(Stats.mean(nights.map(\.asleep))))
                    }
                    Sparkline(values: nights.map { $0.asleep / 60 }, bars: true, color: Palette.sleep, height: 44)
                    Text("Night of \(last.date)").font(.caption).foregroundStyle(.secondary)
                } else {
                    EmptyNote("No sleep data in the last two weeks.")
                }
            }
        }
    }
}

private struct GlucoseCard: View {
    @EnvironmentObject private var model: HealthModel

    var body: some View {
        let s = model.settings
        Card("Blood glucose, last 14 days") {
            Loaded(load: { try await $0.glucose(from: Fmt.daysAgo(13), to: Fmt.today, low: s.glucoseLow, high: s.glucoseHigh) }) { g in
                if g.stats.readings > 0, let last = g.readings.last {
                    StatGrid(minimum: 92) {
                        Stat("Latest", Fmt.g(last.mgdl), Fmt.gUnit)
                        Stat("Average", Fmt.g(g.stats.mean), Fmt.gUnit)
                        Stat("Time in range", Fmt.pct(g.stats.ranges.inRange))
                        Stat("Below range", Fmt.pct(g.stats.ranges.low + g.stats.ranges.veryLow))
                        Stat("GMI", Fmt.num(g.stats.gmi, 1), "%")
                        Stat("CV", Fmt.num(g.stats.cv, 1), "%")
                    }
                    RangeBar(ranges: g.stats.ranges, height: 14)
                    RangeLegend(ranges: g.stats.ranges, target: g.target)
                    Text("Latest reading \(Fmt.ago(last.t))").font(.caption).foregroundStyle(.secondary)
                        .onAppear { model.noteGlucoseUnit(g.recordedUnit) }
                } else {
                    EmptyNote("No readings in the last 14 days.")
                }
            }
        }
    }
}

/// What a metric's card shows, worked out from its last 60 days.
private struct Kpi {
    var value = "—"
    var unit = ""
    var sub = ""
    var delta: Double?
    /// The change is for the better (green), for the worse (red) or neither.
    var deltaGood: Bool?
    var values: [Double?] = []
    var goal: Double?
    var goalNote: String?
    var alert: HeadsUp?
}

private struct KpiCard: View {
    @EnvironmentObject private var model: HealthModel
    var info: TypeInfo
    var note: (String, HeadsUp?) -> Void

    var body: some View {
        let t = info.type
        let goal = model.settings.goal(t)
        NavigationLink(value: Route.metrics([t], range: "90d")) {
            VStack(alignment: .leading, spacing: 4) {
                Text(HealthType.label(t)).font(.caption).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.75)
                Loaded(t, load: { try await KpiCard.work(info, goal: goal, api: $0) }) { k in
                    HStack(alignment: .firstTextBaseline, spacing: 3) {
                        Text(k.value).font(.title2.bold()).monospacedDigit()
                        Text(k.unit).font(.caption).foregroundStyle(.secondary)
                    }
                    .lineLimit(1).minimumScaleFactor(0.7)
                    HStack(spacing: 4) {
                        Text(k.sub)
                        if let d = k.delta {
                            Text("\(d > 0 ? "▲" : "▼") \(Fmt.num(abs(d)))%")
                                .foregroundStyle(k.deltaGood == nil ? Color.secondary : k.deltaGood == true ? Palette.ok : Palette.bad)
                        }
                    }
                    .font(.caption2).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.8)
                    if !k.values.isEmpty {
                        Sparkline(values: k.values, bars: info.cumulative, goal: k.goal)
                    }
                    if let g = k.goalNote {
                        Text(g).font(.caption2).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                    }
                    Color.clear.frame(height: 0).onAppear { note("goal " + t, k.alert) }.onChange(of: k.alert) { _, a in note("goal " + t, a) }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    static let lowerIsBetter: Set<String> = ["resting_heart_rate", "walking_heart_rate_average", "respiratory_rate"]

    static func work(_ info: TypeInfo, goal: Goal?, api: HealthAPI) async throws -> Kpi {
        let t = info.type
        let sr = try await api.series(t, from: Fmt.daysAgo(59), to: Fmt.today, bucket: "day")
        let sh = HealthType.shown(info.unit == "%" ? "%" : sr.unit), dec = HealthType.dec(t)
        let unit = sh.unit
        let goal = goal.map { Goal(type: $0.type, atMost: $0.atMost, value: sh.goal($0.value)) }
        var out = Kpi(unit: unit)
        out.goal = goal?.value
        guard let last = sr.points.last else {
            // nothing in the last 60 days: the latest reading, however old, with its date
            guard !info.cumulative, info.last > 0 else { return out }
            let day = Fmt.isoDate(Date(timeIntervalSince1970: info.last))
            guard let old = try await api.series(t, from: day, to: day, bucket: "day").points.last else { return out }
            out.value = Fmt.num(sh.v(old.v), dec)
            out.sub = "last on \(Fmt.dayAgo(old.t)) · none in 60 days"
            return out
        }
        let byDay = Dictionary(sr.points.map { (Fmt.isoDate(Date(timeIntervalSince1970: $0.t)), sh.v($0.v)) }, uniquingKeysWith: { _, b in b })
        let vals: [Double?] = (0..<60).reversed().map { byDay[Fmt.daysAgo($0)] }
        let recent = Stats.mean(vals.suffix(7).compactMap { $0 }), before = Stats.mean(vals.dropLast(7).suffix(28).compactMap { $0 })
        let headline = info.cumulative ? (byDay[Fmt.today] ?? 0) : sh.v(last.v)
        out.value = Fmt.num(headline, dec)
        out.values = vals
        out.sub = (info.cumulative ? "today" : Fmt.dayAgo(last.t)) + " · 7-day avg " + Fmt.num(recent, dec)
        if let recent, let before, before != 0 {
            let delta = (recent - before) / abs(before) * 100
            out.delta = delta
            out.deltaGood = abs(delta) < 2 ? nil : (delta > 0) != lowerIsBetter.contains(t)
        }
        if let goal { goalNotes(info, goal, vals: vals, latest: sh.v(last.v), unit: unit, into: &out) }
        return out
    }

    /// The goal line of a card, and the streaks, misses and trends worth a heads-up. vals: the last 60 days, today last.
    static func goalNotes(_ info: TypeInfo, _ goal: Goal, vals: [Double?], latest: Double, unit: String, into out: inout Kpi) {
        let t = info.type, label = HealthType.label(t), dec = HealthType.dec(t), target = Fmt.num(goal.value, dec)
        let id = "goal " + t
        if info.cumulative || info.kind == "ring" || t == "sleep_analysis" {
            let todayMet = goal.met(vals.last ?? nil)
            let past = Array(vals.dropLast())
            let met7 = past.suffix(7).filter { goal.met($0) }.count
            var streak = 0
            for v in past.reversed() {
                if goal.met(v) { streak += 1 } else { break }
            }
            if todayMet { streak += 1 }
            out.goalNote = "Goal \(goal.word) \(target) · met \(met7) of the last 7 days" + (streak >= 2 ? " · \(streak)-day streak" : "")
            let last3 = past.suffix(3)
            if streak >= 3 {
                out.alert = HeadsUp(id: id, level: .good, text: "\(label): goal met \(streak) days in a row.", route: .metrics([t], range: "30d"))
            } else if last3.count == 3, last3.allSatisfy({ $0 != nil && !goal.met($0) }), !todayMet {
                out.alert = HeadsUp(id: id, level: .warn, text: "\(label): goal (\(goal.word) \(target)) missed the last 3 days.", route: .metrics([t], range: "30d"))
            }
            return
        }
        // a level to reach (weight, resting heart rate…): how far, and whether the 30-day trend heads there
        if goal.met(latest) {
            out.goalNote = "Goal \(goal.word) \(target) · reached"
            out.alert = HeadsUp(id: id, level: .good, text: "\(label) is at your goal (\(goal.word) \(target) \(unit)).", route: .metrics([t], range: "90d"))
            return
        }
        let gap = abs(goal.value - latest)
        let recent: [(Double, Double)] = vals.suffix(30).enumerated().compactMap { i, v in v.map { (Double(i) * 86400, $0) } }
        let slope = recent.count >= 5 ? Stats.slopePerDay(recent) : nil
        let toward = slope.map { (goal.value - latest) * $0 > 0 } ?? false
        var eta = ""
        if toward, let slope, abs(slope) > 1e-9 {
            let days = gap / abs(slope)
            if days < 365 { eta = " · on track for " + Fmt.dayAgo(Date().timeIntervalSince1970 + days * 86400) }
        }
        out.goalNote = "Goal \(goal.word) \(target) · \(Fmt.num(gap, dec)) to go\(eta)"
        if let slope, !toward, abs(slope * 30) > abs(latest) * 0.005 {
            out.alert = HeadsUp(id: id, level: .warn, text: "\(label) is moving away from your goal: \(slope > 0 ? "+" : "−")\(Fmt.num(abs(slope * 30), dec)) \(unit) over 30 days (goal \(goal.word) \(target)).", route: .metrics([t], range: "90d"))
        }
    }
}

private struct RecentWorkouts: View {
    var body: some View {
        Loaded(load: { try await $0.workouts(from: Fmt.daysAgo(83), to: Fmt.today) }) { ws in
            Columns(minimum: 420) {
                Card("Recent workouts") {
                    if ws.isEmpty {
                        EmptyNote("No workouts in the last 12 weeks.")
                    } else {
                        WorkoutList(workouts: Array(ws.prefix(8)))
                    }
                }
                Card("Training volume, last 12 weeks") {
                    VolumeChart(workouts: ws, starts: VolumeChart.last(12, monthly: false))
                }
            }
        }
    }
}
