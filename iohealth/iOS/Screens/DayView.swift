import Charts
import SwiftUI

/// One day on one page: its totals and rings, a timeline of glucose, heart rate, steps and energy with sleep and
/// workouts shaded, the night that ended that morning and the day's workouts.
struct DayView: View {
    @EnvironmentObject private var model: HealthModel
    @State private var day: String
    @State private var cursor: Date?

    init(date: String?) { _day = State(initialValue: date ?? Fmt.today) }

    private var date: Date { Fmt.day(day) ?? Date() }

    private func shift(_ n: Int) {
        day = Fmt.isoDate(Calendar.current.date(byAdding: .day, value: n, to: date) ?? date)
    }

    var body: some View {
        Page {
            HStack {
                Button { shift(-1) } label: { Image(systemName: "chevron.left") }
                DatePicker("Day", selection: Binding(get: { date }, set: { day = Fmt.isoDate($0) }), in: ...Date(), displayedComponents: .date)
                    .labelsHidden()
                Button { shift(1) } label: { Image(systemName: "chevron.right") }.disabled(day >= Fmt.today)
                Spacer()
                if day != Fmt.today { Button("Today") { day = Fmt.today } }
            }
            .buttonStyle(.bordered)
            if model.ready {
                Loaded(day, load: { try await DayData.read(day, api: $0, model: model) }) { d in
                    DayPage(data: d, cursor: $cursor)
                }
            } else if model.problem == nil {
                ProgressView().frame(maxWidth: .infinity, minHeight: 200)
            }
        }
        .navigationTitle(date.formatted(.dateTime.weekday(.wide).day().month(.wide)))
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: day) { _, _ in cursor = nil }
    }
}

/// Everything a day's page shows, read together.
struct DayData {
    static let totals: [(String, String)] = [("step_count", "Steps"), ("active_energy_burned", "Active energy"), ("apple_exercise_time", "Exercise"),
        ("distance_walking_running", "Distance"), ("flights_climbed", "Flights"), ("resting_heart_rate", "Resting HR"),
        ("heart_rate_variability_sdnn", "HRV"), ("body_mass", "Weight"), ("dietary_carbohydrates", "Carbs"),
        ("dietary_energy_consumed", "Food energy"), ("time_in_daylight", "Daylight")]

    struct Total: Identifiable {
        var id: String
        var label: String
        var value: String
        var unit: String
    }

    var day: String
    var totals: [Total] = []
    var ring: ActivityDay?
    var night: SleepNight?
    var workouts: [Workout] = []
    var glucose: GlucoseReply?
    var heartRate: Series?
    var steps: Series?
    var energy: Series?
    var carbs: Series?

    @MainActor
    static func read(_ day: String, api: HealthAPI, model: HealthModel) async throws -> DayData {
        let s = model.settings
        let has = model.types
        @Sendable func series(_ type: String, _ bucket: String) async -> Series? {
            has[type] == nil ? nil : try? await api.series(type, from: day, to: day, bucket: bucket)
        }
        async let ring = s.sectionOn("activity") ? (try? await api.activity(from: day, to: day))?.first : nil
        async let night = has["sleep_analysis"] != nil && s.sectionOn("sleep") ? (try? await api.night(day)) ?? nil : nil
        async let workouts = s.sectionOn("workouts") ? ((try? await api.workouts(from: day, to: day)) ?? []) : []
        async let glucose = has["blood_glucose"] != nil && s.sectionOn("glucose")
            ? (try? await api.glucose(from: day, to: day, low: s.glucoseLow, high: s.glucoseHigh)) : nil
        async let hr = series("heart_rate", "raw")
        async let steps = series("step_count", "hour")
        async let energy = series("active_energy_burned", "hour")
        async let carbs = series("dietary_carbohydrates", "raw")
        var out = DayData(day: day)
        // the first call also says whether the server answers at all: its failure is the page's
        let wanted = DayData.totals.filter { has[$0.0] != nil }
        var first = true
        for (t, label) in wanted {
            let sr: Series?
            if first { sr = try await api.series(t, from: day, to: day, bucket: "day") } else { sr = try? await api.series(t, from: day, to: day, bucket: "day") }
            first = false
            guard let sr, let p = sr.points.first else { continue }
            let v = p.v * HealthType.scale(sr.unit)
            if t == "apple_exercise_time" {
                out.totals.append(Total(id: t, label: label, value: Fmt.hm(v), unit: ""))
            } else if t == "distance_walking_running" {
                let parts = Fmt.distParts(sr.unit == "km" ? v * 1000 : sr.unit == "mi" ? v * 1609.344 : v)
                out.totals.append(Total(id: t, label: label, value: parts.0, unit: parts.1))
            } else {
                out.totals.append(Total(id: t, label: label, value: Fmt.num(v, HealthType.dec(t, unit: sr.unit)), unit: HealthType.unit(sr.unit)))
            }
        }
        out.ring = await ring
        out.night = await night
        out.workouts = await workouts
        out.glucose = await glucose
        out.heartRate = await hr
        out.steps = await steps
        out.energy = await energy
        out.carbs = await carbs
        if let g = out.glucose { model.noteGlucoseUnit(g.recordedUnit) }
        return out
    }
}

private struct DayPage: View {
    var data: DayData
    @Binding var cursor: Date?

    private var domain: ClosedRange<Date> {
        let start = Calendar.current.startOfDay(for: Fmt.day(data.day) ?? Date())
        return start...(Calendar.current.date(byAdding: .day, value: 1, to: start) ?? start.addingTimeInterval(86400))
    }

    private var shades: [Shade] {
        var out: [Shade] = []
        for w in data.workouts {
            out.append(Shade(id: out.count, from: Date(timeIntervalSince1970: w.start), to: Date(timeIntervalSince1970: w.end), color: Palette.workout.opacity(0.15)))
        }
        for sg in data.night?.segments ?? [] where sg.stage != "inBed" && sg.stage != "awake" {
            out.append(Shade(id: out.count, from: Date(timeIntervalSince1970: sg.s), to: Date(timeIntervalSince1970: sg.e), color: Palette.sleep.opacity(0.10)))
        }
        return out.filter { $0.to > domain.lowerBound && $0.from < domain.upperBound }
    }

    private func points(_ s: Series?) -> [ChartPoint] { .from((s?.points ?? []).map { ($0.t, $0.v) }) }

    var body: some View {
        let d = data
        let g = d.glucose.flatMap { $0.stats.readings > 0 ? $0 : nil }
        let empty = d.totals.isEmpty && d.ring == nil && d.night == nil && d.workouts.isEmpty && g == nil
        Card {
            if empty {
                EmptyNote("Nothing recorded on this day.")
            } else {
                HStack(alignment: .top, spacing: 14) {
                    if let ring = d.ring { Rings(day: ring, size: 64) }
                    StatGrid(minimum: 92) {
                        ForEach(d.totals) { t in Stat(t.label, t.value, t.unit) }
                        if let n = d.night { Stat("Slept", Fmt.hm(n.asleep)) }
                        if let g {
                            Stat("Avg glucose", Fmt.g(g.stats.mean), Fmt.gUnit)
                            Stat("Time in range", Fmt.pct(g.stats.ranges.inRange))
                        }
                        if !d.workouts.isEmpty {
                            Stat(d.workouts.count == 1 ? "Workout" : "\(d.workouts.count) workouts", Fmt.hm(d.workouts.reduce(0) { $0 + $1.duration } / 60))
                        }
                    }
                }
            }
        }
        timeline(g)
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 320), spacing: 14, alignment: .top)], spacing: 14) {
            if let n = d.night {
                Card("Sleep that ended this morning") {
                    Hypnogram(night: n)
                    StatGrid(minimum: 92) {
                        Stat("Asleep", Fmt.hm(n.asleep))
                        Stat("Bedtime", n.start > 0 ? Fmt.time(n.start) : "—")
                        Stat("Woke up", n.end > 0 ? Fmt.time(n.end) : "—")
                        Stat("Deep", Fmt.hm(n.stage("deep")))
                        Stat("REM", Fmt.hm(n.stage("rem")))
                    }
                }
            }
            if !d.workouts.isEmpty {
                Card("Workouts") { WorkoutList(workouts: d.workouts, showTime: true) }
            }
            if let g, g.stats.readings > 20 {
                Card("Blood glucose") {
                    StatGrid(minimum: 110) {
                        Stat("Average", Fmt.g(g.stats.mean), Fmt.gUnit)
                        Stat("Lowest / highest", "\(Fmt.g(g.stats.min)) / \(Fmt.g(g.stats.max))")
                        Stat("Variability (CV)", Fmt.num(g.stats.cv, 1), "%")
                        Stat("Lows ≥ 15 min", Fmt.num(Double(g.stats.lows)))
                    }
                    RangeBar(ranges: g.stats.ranges)
                    RangeLegend(ranges: g.stats.ranges, target: g.target)
                }
            }
        }
    }

    @ViewBuilder private func timeline(_ g: GlucoseReply?) -> some View {
        let hr = points(data.heartRate).thinned(to: 700)
        let steps = points(data.steps), energy = points(data.energy), carbs = points(data.carbs)
        let hours: AxisMarkValues = .stride(by: .hour, count: 3)
        if g == nil && hr.isEmpty && steps.isEmpty && energy.isEmpty {
            Card { EmptyNote("No timeline data for this day.") }
        } else {
            Card("Timeline") {
                if let g {
                    let line = [ChartPoint].from(g.readings.map { ($0.t, Fmt.gVal($0.mgdl)) }, gap: 1200).thinned(to: 700)
                    chartTitle("Blood glucose", Fmt.gUnit)
                    TimeChart(points: line, color: Palette.brand, domain: domain, shades: shades,
                              band: Fmt.gVal(g.target.first ?? 70)...Fmt.gVal(g.target.last ?? 180), dots: g.readings.count < 60, height: 220,
                              xValues: hours, xFormat: .dateTime.hour(),
                              value: { Fmt.num($0, Fmt.mmol ? 1 : 0) + " " + Fmt.gUnit }, axis: { Fmt.num($0, Fmt.mmol ? 1 : 0) }, cursor: $cursor)
                    if !carbs.isEmpty {
                        chartTitle("Carbohydrates", "g")
                        TimeChart(points: carbs, color: Palette.warn, domain: domain, bars: true, barUnit: .minute, shades: shades, height: 90,
                                  xValues: hours, xFormat: .dateTime.hour(), value: { Fmt.num($0) + " g" }, cursor: $cursor)
                    }
                }
                if !hr.isEmpty {
                    chartTitle("Heart rate", "bpm")
                    TimeChart(points: hr, color: Palette.brand, domain: domain, shades: shades, height: 170,
                              xValues: hours, xFormat: .dateTime.hour(), value: { Fmt.num($0) + " bpm" }, cursor: $cursor)
                }
                if !steps.isEmpty {
                    chartTitle("Steps per hour", "")
                    TimeChart(points: steps, color: Color(hex: 0x2563eb), domain: domain, bars: true, shades: shades, height: 130,
                              xValues: hours, xFormat: .dateTime.hour(), value: { Fmt.num($0) }, cursor: $cursor)
                }
                if !energy.isEmpty {
                    chartTitle("Active energy per hour", "kcal")
                    TimeChart(points: energy, color: Palette.workout, domain: domain, bars: true, shades: shades, height: 130,
                              xValues: hours, xFormat: .dateTime.hour(), value: { Fmt.num($0) + " kcal" }, cursor: $cursor)
                }
                Text("Violet: asleep. Orange: workouts. Touch a chart to read a value; the charts move together.")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
    }

    private func chartTitle(_ title: String, _ unit: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            Text(title).font(.subheadline.weight(.semibold))
            Text(unit).font(.caption).foregroundStyle(.secondary)
        }
    }
}
