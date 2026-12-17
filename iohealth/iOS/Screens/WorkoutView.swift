import Charts
import MapKit
import SwiftUI

/// One workout: its numbers, the route on a map coloured by pace, heart rate or elevation, heart rate, pace and the
/// rest over time (the cursor moves a marker along the route), splits, heart rate zones, best efforts, laps and every
/// statistic.
struct WorkoutView: View {
    @EnvironmentObject private var model: HealthModel
    var uuid: String

    var body: some View {
        Page {
            Loaded(uuid + " " + Fmt.num(model.settings.maxHr), load: { [maxHr = model.settings.maxHr] in try await $0.workout(uuid, maxHr: maxHr) }) { w in
                WorkoutPage(w: w, glucose: model.has("blood_glucose") && model.settings.sectionOn("glucose"))
            }
        }
        .navigationTitle("Workout")
        .navigationBarTitleDisplayMode(.inline)
    }
}

private struct WorkoutPage: View {
    @EnvironmentObject private var model: HealthModel
    var w: WorkoutDetail
    var glucose: Bool
    @State private var cursor: Date?
    @State private var colorBy = "speed"

    private var isPace: Bool { Activity.pace.contains(w.activityType) }
    private var route: [[Double]] { (w.route ?? []).filter { $0.count >= 7 } }
    private var domain: ClosedRange<Date> { Date(timeIntervalSince1970: w.start)...Date(timeIntervalSince1970: max(w.end, w.start + 1)) }

    private func stat(_ type: String) -> WorkoutDetail.Statistic? { w.statistics?.first { $0.type == type } }

    var body: some View {
        let route = self.route
        let speeds = WorkoutPage.smoothSpeed(route)
        VStack(alignment: .leading, spacing: 2) {
            HStack {
                Text(Activity.name(w.activityType)).font(.title2.bold()).foregroundStyle(Activity.color(w.activityType))
                if w.indoor == true { Text("Indoor").font(.caption2).padding(.horizontal, 6).padding(.vertical, 2).background(Color(.systemFill), in: Capsule()) }
            }
            Text("\(Fmt.dateTime(w.start)) – \(Fmt.time(w.end)) · \(w.source)").font(.caption).foregroundStyle(.secondary)
        }
        Card { numbers }
        if route.count > 1 {
            Card {
                HStack {
                    Text("Route").font(.headline)
                    Spacer()
                    Picker("Colour", selection: $colorBy) {
                        Text(isPace ? "Pace" : "Speed").tag("speed")
                        Text("Heart rate").tag("hr")
                        Text("Elevation").tag("alt")
                        Text("Plain").tag("plain")
                    }
                    .pickerStyle(.menu)
                }
                RouteMap(route: route, values: colouring(route, speeds), plain: Activity.color(w.activityType), cursor: cursor, format: colourText)
            }
        }
        overTime(route, speeds)
        if glucose { WorkoutGlucose(start: w.start, end: w.end) }
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 320), spacing: 14, alignment: .top)], spacing: 14) {
            splits
            zones
            efforts
            laps
            statistics
        }
    }

    /// The value at each point of the route that the map is coloured by; nil: one colour.
    private func colouring(_ route: [[Double]], _ speeds: [Double?]) -> [Double?]? {
        switch colorBy {
        case "speed": return speeds
        case "hr": return route.map { p -> Double? in p[6] > 0 ? p[6] : nil }
        case "alt": return route.map { p -> Double? in p[3] }
        default: return nil
        }
    }

    private func colourText(_ v: Double) -> String {
        switch colorBy {
        case "speed": return isPace ? Fmt.pace(v > 0 ? 1000 / v : nil) : Fmt.speed(v)
        case "hr": return Fmt.num(v) + " bpm"
        default: return Fmt.elev(v)
        }
    }

    @ViewBuilder private var numbers: some View {
        StatGrid {
            Stat("Duration", Fmt.duration(w.duration))
            if let d = w.distance, d > 0 {
                Stat("Distance", Fmt.distParts(d).0, Fmt.distParts(d).1)
                if isPace { Stat("Avg pace", Fmt.pace(w.duration / (d / 1000))) } else if w.duration > 0 { Stat("Avg speed", Fmt.speed(d / w.duration)) }
            }
            if let e = w.energy, e > 0 { Stat("Active energy", Fmt.num(e), "kcal") }
            if let h = w.hrAvg, h > 0 { Stat("Avg heart rate", Fmt.num(h), "bpm") }
            if let h = w.hrMax, h > 0 { Stat("Max heart rate", Fmt.num(h), "bpm") }
            if let c = w.elevation ?? w.routeGain, c > 0 { Stat("Climb", Fmt.elev(c)) }
            Group {
                if let p = stat("running_power")?.average ?? stat("cycling_power")?.average { Stat("Avg power", Fmt.num(p), "W") }
                if let c = stat("cycling_cadence")?.average { Stat("Avg cadence", Fmt.num(c), "rpm") }
                if let steps = stat("step_count")?.sum, w.duration > 0 { Stat("Cadence", Fmt.num(steps / (w.duration / 60)), "spm") }
                if let mets = WorkoutPage.number(w.metadata?["HKAverageMETs"]) { Stat("Avg METs", Fmt.num(mets, 1)) }
                if let weather = WorkoutPage.weather(w.metadata) { Stat("Weather", weather) }
            }
        }
    }

    /// The number a metadata value starts with ("3.2 kcal/hr·kg").
    static func number(_ v: WorkoutDetail.Loose?) -> Double? {
        guard let first = v?.text.split(separator: " ").first else { return nil }
        return Double(first)
    }

    static func weather(_ m: [String: WorkoutDetail.Loose]?) -> String? {
        let parts = (m?["HKWeatherTemperature"]?.text ?? "").split(separator: " ")
        guard var v = number(m?["HKWeatherTemperature"]) else { return nil }
        let unit = parts.count > 1 ? String(parts[1]) : ""
        if unit == "degF" && !Fmt.imperial { v = (v - 32) * 5 / 9 }
        if unit == "degC" && Fmt.imperial { v = v * 9 / 5 + 32 }
        var out = Fmt.num(v) + (Fmt.imperial ? "°F" : "°C")
        if let h = number(m?["HKWeatherHumidity"]) { out += " · " + Fmt.num(h > 100 ? h / 100 : h) + "%" }
        return out
    }

    /// Metres per second from the distance over ±15 s, which is steadier than each fix's own GPS speed.
    static func smoothSpeed(_ route: [[Double]]) -> [Double?] {
        var out = [Double?](repeating: nil, count: route.count)
        var a = 0, b = 0
        for i in route.indices {
            while route[a][0] < route[i][0] - 15 { a += 1 }
            while b < route.count - 1 && route[b + 1][0] <= route[i][0] + 15 { b += 1 }
            let dt = route[b][0] - route[a][0]
            if dt > 3 { out[i] = (route[b][4] - route[a][4]) / dt }
        }
        return out
    }

    /// (time, value) of the route's points that have a speed, the value made from it.
    static func pairs(_ route: [[Double]], _ speeds: [Double?], _ make: (Double) -> Double?) -> [(Double, Double)] {
        var out: [(Double, Double)] = []
        for (i, p) in route.enumerated() {
            if let v = speeds[i], let made = make(v) { out.append((p[0], made)) }
        }
        return out
    }

    private func line(_ pairs: [(Double, Double)]) -> [ChartPoint] { [ChartPoint].from(pairs).thinned(to: 800) }

    @ViewBuilder private func overTime(_ route: [[Double]], _ speeds: [Double?]) -> some View {
        let series = w.series ?? [:]
        let hr = line((series["heart_rate"] ?? []).filter { $0.count >= 2 }.map { ($0[0], $0[1]) })
        let pace = line(WorkoutPage.pairs(route, speeds) { $0 > 0.5 ? 1000 / $0 : nil })
        let speed = line(WorkoutPage.pairs(route, speeds) { Fmt.imperial ? $0 * 2.236936 : $0 * 3.6 })
        let elevation = line(route.map { ($0[0], Fmt.imperial ? $0[3] * 3.28084 : $0[3]) })
        let more: [(String, String, String, UInt32)] = [("running_power", "Running power", "W", 0xf59e0b), ("cycling_power", "Power", "W", 0xf59e0b),
            ("cycling_cadence", "Cadence", "rpm", 0x8b5cf6), ("running_stride_length", "Stride length", "m", 0x8b5cf6),
            ("running_vertical_oscillation", "Vertical oscillation", "cm", 0x06b6d4), ("running_ground_contact_time", "Ground contact", "ms", 0xdb2777)]
        let extra = more.filter { (series[$0.0]?.count ?? 0) > 2 }
        if !hr.isEmpty || route.count > 1 || !extra.isEmpty {
            Card("Over time") {
                if !hr.isEmpty {
                    chart("Heart rate", "bpm", hr, Palette.brand) { Fmt.num($0) + " bpm" }
                }
                if route.count > 1 {
                    if isPace {
                        if !pace.isEmpty {
                            title("Pace", Fmt.imperial ? "/mi" : "/km")
                            TimeChart(points: pace, color: Color(hex: 0x2563eb), domain: domain, inverted: true, height: 160, xFormat: .dateTime.hour().minute(),
                                      value: { Fmt.pace($0) }, axis: { Fmt.duration(Fmt.imperial ? $0 * 1.609344 : $0) }, cursor: $cursor)
                        }
                    } else if !speed.isEmpty {
                        chart("Speed", Fmt.imperial ? "mph" : "km/h", speed, Color(hex: 0x2563eb)) { Fmt.num($0, 1) + (Fmt.imperial ? " mph" : " km/h") }
                    }
                    chart("Elevation", Fmt.imperial ? "ft" : "m", elevation, Color(hex: 0x65a30d)) { Fmt.num($0) + (Fmt.imperial ? " ft" : " m") }
                }
                ForEach(extra, id: \.0) { e in
                    chart(e.1, e.2, line((series[e.0] ?? []).filter { $0.count >= 2 }.map { ($0[0], $0[1]) }), Color(hex: e.3)) { Fmt.num($0) + " " + e.2 }
                }
                Text(route.count > 1 ? "Touch a chart to read a value: the charts and the marker on the map move together." : "Touch a chart to read a value; the charts move together.").font(.caption).foregroundStyle(.secondary)
            }
        }
    }

    private func title(_ title: String, _ unit: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            Text(title).font(.subheadline.weight(.semibold))
            Text(unit).font(.caption).foregroundStyle(.secondary)
        }
    }

    @ViewBuilder private func chart(_ name: String, _ unit: String, _ points: [ChartPoint], _ color: Color, value: @escaping (Double) -> String) -> some View {
        title(name, unit)
        TimeChart(points: points, color: color, domain: domain, height: 160, xFormat: .dateTime.hour().minute(), value: value, cursor: $cursor)
    }

    @ViewBuilder private var splits: some View {
        let unitM = Fmt.imperial ? 1609.344 : 1000.0
        let sp = (w.splits?[Fmt.imperial ? "mi" : "km"] ?? []).filter { $0.distance > 0 && $0.seconds > 0 }
        if !sp.isEmpty {
            let paces = sp.map { $0.seconds / ($0.distance / unitM) }
            let fastest = paces.min() ?? 0, slowest = paces.max() ?? 0
            Card("Splits per \(Fmt.imperial ? "mile" : "km")") {
                Grid(alignment: .trailing, horizontalSpacing: 10, verticalSpacing: 6) {
                    ForEach(Array(sp.enumerated()), id: \.offset) { i, x in
                        GridRow {
                            Text(x.distance < unitM * 0.98 ? Fmt.num(x.distance / unitM, 2) : String(x.index)).gridColumnAlignment(.leading)
                            Text(isPace ? Fmt.duration(paces[i]) : Fmt.speed(x.distance / x.seconds))
                            ShareBar(share: 0.3 + 0.7 * (slowest == fastest ? 1 : (slowest - paces[i]) / (slowest - fastest)),
                                     color: paces[i] == fastest ? Palette.ok : Palette.brand)
                            Text(x.hr.map { Fmt.num($0) + " bpm" } ?? "")
                            Text(Fmt.elev(x.gain))
                        }
                        .font(.caption).monospacedDigit()
                    }
                }
            }
        }
    }

    @ViewBuilder private var zones: some View {
        if let zs = w.zones, !zs.isEmpty {
            let total = max(1, zs.reduce(0) { $0 + $1.seconds })
            let colors: [UInt32] = [0x94a3b8, 0x3b82f6, 0x22c55e, 0xf59e0b, 0xef4444]
            let from = ["setting": "from Settings", "age": "220 − age", "observed": "highest recorded this year"][w.maxHrFrom ?? ""] ?? ""
            Card("Heart rate zones") {
                Grid(alignment: .leading, horizontalSpacing: 10, verticalSpacing: 8) {
                    ForEach(Array(zs.enumerated()), id: \.offset) { i, z in
                        GridRow {
                            VStack(alignment: .leading) {
                                Text("Zone \(z.zone)").font(.caption.bold())
                                Text("\(Fmt.num(z.low))–\(Fmt.num(z.high)) bpm").font(.caption2).foregroundStyle(.secondary)
                            }
                            ShareBar(share: z.seconds / total, color: Color(hex: colors[i % colors.count]), height: 14)
                            VStack(alignment: .trailing) {
                                Text(Fmt.duration(z.seconds)).font(.caption).monospacedDigit()
                                Text(Fmt.num(z.seconds / total * 100) + "%").font(.caption2).foregroundStyle(.secondary)
                            }
                            .gridColumnAlignment(.trailing)
                        }
                    }
                }
                Text("Max heart rate \(Fmt.num(w.maxHr)) bpm\(from.isEmpty ? "" : " (\(from))").").font(.caption).foregroundStyle(.secondary)
            }
        }
    }

    @ViewBuilder private var efforts: some View {
        if let es = w.efforts, !es.isEmpty, isPace {
            Card("Best efforts in this workout") {
                ForEach(es, id: \.self) { e in
                    HStack {
                        Text(e.name).font(.subheadline)
                        Spacer()
                        VStack(alignment: .trailing) {
                            Text(Fmt.duration(e.seconds)).font(.subheadline.weight(.semibold)).monospacedDigit()
                            Text(Fmt.pace(e.seconds / (e.distance / 1000))).font(.caption2).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder private var laps: some View {
        let parts = w.activities ?? []
        if parts.count > 1 {
            Card("Segments") {
                ForEach(Array(parts.enumerated()), id: \.offset) { _, a in
                    HStack {
                        Text(Activity.name(a.activity_type ?? ""))
                        Spacer()
                        Text(a.start.map(Fmt.time) ?? "").foregroundStyle(.secondary)
                        Text(WorkoutPage.span(a.start, a.end)).monospacedDigit()
                    }
                    .font(.caption)
                }
            }
        }
        let laps = (w.events ?? []).filter { $0.type == "lap" || $0.type == "segment" }
        if !laps.isEmpty {
            Card("Laps and segments (\(laps.count))") {
                ForEach(Array(laps.enumerated()), id: \.offset) { i, e in
                    HStack {
                        Text("\(e.type ?? "") \(i + 1)")
                        Spacer()
                        Text(e.start.map { Fmt.duration($0 - w.start) } ?? "").foregroundStyle(.secondary)
                        Text(WorkoutPage.span(e.start, e.end)).monospacedDigit()
                    }
                    .font(.caption)
                }
            }
        }
    }

    static func span(_ a: Double?, _ b: Double?) -> String {
        guard let a, let b else { return "" }
        return Fmt.duration(b - a)
    }

    @ViewBuilder private var statistics: some View {
        if let stats = w.statistics, !stats.isEmpty {
            Card("All statistics") {
                Grid(alignment: .trailing, horizontalSpacing: 10, verticalSpacing: 6) {
                    GridRow {
                        Text("Type").gridColumnAlignment(.leading)
                        Text("Average"); Text("Min"); Text("Max"); Text("Total")
                    }
                    .font(.caption2).foregroundStyle(.secondary)
                    ForEach(Array(stats.enumerated()), id: \.offset) { _, st in
                        let k = HealthType.scale(st.unit ?? "")
                        GridRow {
                            Text(HealthType.label(st.type ?? "") + " " + HealthType.unit(st.unit)).gridColumnAlignment(.leading)
                            Text(st.average.map { Fmt.compact($0 * k) } ?? "")
                            Text(st.minimum.map { Fmt.compact($0 * k) } ?? "")
                            Text(st.maximum.map { Fmt.compact($0 * k) } ?? "")
                            Text(st.sum.map { Fmt.compact($0 * k) } ?? "")
                        }
                        .font(.caption).monospacedDigit()
                    }
                }
            }
        }
    }
}

/// A share of a whole as a bar.
struct ShareBar: View {
    var share: Double
    var color: Color
    var height: CGFloat = 8

    var body: some View {
        GeometryReader { geo in
            RoundedRectangle(cornerRadius: height / 2).fill(color).frame(width: max(2, geo.size.width * min(1, max(0, share))))
        }
        .frame(height: height)
        .frame(minWidth: 40)
        .background(Color(.systemFill), in: RoundedRectangle(cornerRadius: height / 2))
    }
}

/// A workout's route on the map: in one colour, or from blue (low) over green and yellow to red (high) by a value at
/// each point; the start green, the finish red, and a marker where the charts' cursor is.
struct RouteMap: View {
    var route: [[Double]]
    var values: [Double?]?
    var plain: Color
    var cursor: Date?
    var format: (Double) -> String

    private struct Piece: Identifiable {
        var id: Int
        var coordinates: [CLLocationCoordinate2D]
        var color: Color
    }

    static func ramp(_ f: Double) -> Color {
        let stops: [(Double, Double, Double)] = [(37, 99, 235), (22, 163, 74), (234, 179, 8), (220, 38, 38)]
        let x = min(max(f, 0), 1) * Double(stops.count - 1), i = min(stops.count - 2, Int(x)), t = x - Double(i)
        return Color(.sRGB, red: (stops[i].0 + (stops[i + 1].0 - stops[i].0) * t) / 255, green: (stops[i].1 + (stops[i + 1].1 - stops[i].1) * t) / 255,
                     blue: (stops[i].2 + (stops[i + 1].2 - stops[i].2) * t) / 255, opacity: 1)
    }

    private func coordinate(_ p: [Double]) -> CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: p[1], longitude: p[2]) }

    /// The route in pieces of one colour each (consecutive stretches in the same of 12 shades are one piece), and the
    /// values the lowest and the highest shade stand for.
    private func pieces() -> (pieces: [Piece], low: Double, high: Double)? {
        guard let values, values.count == route.count else { return nil }
        let sorted = values.compactMap { $0 }.sorted()
        guard !sorted.isEmpty else { return nil }
        let lo = sorted[Int(Double(sorted.count) * 0.05)], hi = sorted[min(sorted.count - 1, Int(Double(sorted.count) * 0.95))]
        var out: [Piece] = []
        var shade = -1, run: [CLLocationCoordinate2D] = []
        for i in route.indices {
            let f = values[i].map { hi == lo ? 0.5 : max(0, min(1, ($0 - lo) / (hi - lo))) } ?? 0.5
            let s = min(11, Int(f * 12))
            if s != shade, !run.isEmpty {
                run.append(coordinate(route[i]))
                out.append(Piece(id: out.count, coordinates: run, color: RouteMap.ramp(Double(shade) / 11)))
                run = []
            }
            shade = s
            run.append(coordinate(route[i]))
        }
        if run.count > 1 { out.append(Piece(id: out.count, coordinates: run, color: RouteMap.ramp(Double(shade) / 11))) }
        return (out, lo, hi)
    }

    private var marker: CLLocationCoordinate2D? {
        guard let t = cursor?.timeIntervalSince1970, let p = route.min(by: { abs($0[0] - t) < abs($1[0] - t) }), abs(p[0] - t) < 120 else { return nil }
        return coordinate(p)
    }

    var body: some View {
        let coloured = pieces()
        Map(interactionModes: [.pan, .zoom]) {
            if let coloured {
                ForEach(coloured.pieces) { piece in
                    MapPolyline(coordinates: piece.coordinates).stroke(piece.color, lineWidth: 5)
                }
            } else {
                MapPolyline(coordinates: route.map(coordinate)).stroke(plain, lineWidth: 4)
            }
            if let first = route.first { Annotation("Start", coordinate: coordinate(first)) { dot(Palette.ok) } }
            if let last = route.last { Annotation("Finish", coordinate: coordinate(last)) { dot(Palette.bad) } }
            if let marker { Annotation("", coordinate: marker) { dot(.black, size: 14) } }
        }
        .frame(height: 320)
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        if let coloured {
            HStack(spacing: 12) {
                key(RouteMap.ramp(0), format(coloured.low))
                key(RouteMap.ramp(0.5), "middle")
                key(RouteMap.ramp(1), format(coloured.high))
            }
        } else if values != nil {
            Text("No data for this colouring.").font(.caption).foregroundStyle(.secondary)
        }
    }

    private func dot(_ color: Color, size: CGFloat = 12) -> some View {
        Circle().fill(color).frame(width: size, height: size).overlay(Circle().stroke(.white, lineWidth: 2))
    }

    private func key(_ color: Color, _ text: String) -> some View {
        HStack(spacing: 4) {
            RoundedRectangle(cornerRadius: 2).fill(color).frame(width: 10, height: 10)
            Text(text).font(.caption).foregroundStyle(.secondary)
        }
    }
}

/// The glucose curve around a workout: from an hour before to two hours after, the workout shaded, the target as a band.
private struct WorkoutGlucose: View {
    @EnvironmentObject private var model: HealthModel
    var start: Double
    var end: Double
    @State private var cursor: Date?

    var body: some View {
        let s = model.settings
        let a = (start - 3600).rounded(.down), b = (end + 7200).rounded(.up)
        Loaded(load: { try await $0.glucose(from: String(Int(a)), to: String(Int(b)), low: s.glucoseLow, high: s.glucoseHigh) }) { g in
            if g.readings.count >= 6 {
                Card("Blood glucose around this workout") {
                    let minutes = ((end - start) / 60).rounded()
                    if let r = GlucoseMath.response(g.readings.map(\.t), g.readings.map(\.mgdl), at: start, after: minutes + 120) {
                        StatGrid {
                            Stat("Before", Fmt.g(r.base), Fmt.gUnit)
                            Stat("Change by the end", GlucoseMath.delta(r.change(minutes)), Fmt.gUnit)
                            Stat("Lowest", Fmt.g(r.within(0, minutes + 60).min()), Fmt.gUnit)
                            Stat("1 h after the end", GlucoseMath.delta(r.change(minutes + 60)), Fmt.gUnit)
                        }
                    }
                    TimeChart(points: [ChartPoint].from(g.readings.map { ($0.t, Fmt.gVal($0.mgdl)) }, gap: 1200),
                              color: Palette.brand, domain: Date(timeIntervalSince1970: a)...Date(timeIntervalSince1970: b),
                              shades: [Shade(id: 0, from: Date(timeIntervalSince1970: start), to: Date(timeIntervalSince1970: end), color: Palette.workout.opacity(0.15))],
                              band: Fmt.gVal(g.target.first ?? 70)...Fmt.gVal(g.target.last ?? 180), dots: g.readings.count < 60, height: 220,
                              xFormat: .dateTime.hour().minute(), value: { Fmt.num($0, Fmt.mmol ? 1 : 0) + " " + Fmt.gUnit },
                              axis: { Fmt.num($0, Fmt.mmol ? 1 : 0) }, cursor: $cursor)
                    Text("From an hour before to two hours after. Orange: the workout. Green band: target range.").font(.caption).foregroundStyle(.secondary)
                }
            }
        }
    }
}
