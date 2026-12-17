import MapKit
import SwiftUI

/// Every workout's GPS route on one map, in the colour of its activity: of a period, of one activity or all. A tap on
/// a route names it and opens its workout.
struct RoutesMapView: View {
    @EnvironmentObject private var model: HealthModel
    @State private var type = ""
    @State private var range = "365"

    var body: some View {
        Page {
            if model.ready {
                Loaded(load: { try await $0.workouts() }) { all in
                    let withRoute = all.filter { $0.hasRoute == true }
                    if withRoute.isEmpty {
                        Card { EmptyNote("No workouts with GPS routes yet.") }
                    } else {
                        RoutesPage(workouts: withRoute, type: $type, range: $range)
                    }
                }
            } else if model.problem == nil {
                ProgressView().frame(maxWidth: .infinity, minHeight: 200)
            }
        }
        .navigationTitle("Map")
    }
}

private struct RoutesAsk: Hashable {
    var type: String
    var range: String
}

private struct RoutesPage: View {
    var workouts: [Workout]
    @Binding var type: String
    @Binding var range: String

    var body: some View {
        var counts: [String: Int] = [:]
        for w in workouts { counts[w.activityType, default: 0] += 1 }
        let kinds = counts.sorted { $0.value > $1.value }.map(\.key)
        let years = Set(workouts.map { Calendar.current.component(.year, from: Date(timeIntervalSince1970: $0.start)) }).sorted(by: >)
        let ask = RoutesAsk(type: type, range: range)
        return Group {
            HStack {
                Picker("Activity", selection: $type) {
                    Text("All activities").tag("")
                    ForEach(kinds, id: \.self) { k in Text("\(Activity.name(k)) (\(counts[k] ?? 0))").tag(k) }
                }
                Picker("Period", selection: $range) {
                    Text("Last 90 days").tag("90")
                    Text("Last 12 months").tag("365")
                    ForEach(years, id: \.self) { y in Text(String(y)).tag("y\(y)") }
                    Text("All time").tag("all")
                }
                Spacer(minLength: 0)
            }
            .pickerStyle(.menu)
            Loaded(ask, load: { api -> [RouteLine] in
                if ask.range.hasPrefix("y") {
                    let y = String(ask.range.dropFirst())
                    return try await api.routes(from: y + "-01-01", to: y + "-12-31", type: ask.type)
                }
                let from = ask.range == "all" ? "2000-01-01" : Fmt.daysAgo(Int(ask.range) ?? 365)
                return try await api.routes(from: from, type: ask.type)
            }) { lines in
                RoutesCard(lines: lines).id(ask)
            }
        }
    }
}

private struct RoutesCard: View {
    var lines: [RouteLine]
    @State private var position: MapCameraPosition = .automatic
    @State private var span = 1.0
    @State private var picked: RouteLine?

    var body: some View {
        var counts: [String: Int] = [:]
        for r in lines { counts[r.activityType, default: 0] += 1 }
        let kinds = counts.sorted { $0.value > $1.value }.map(\.key)
        let total = lines.reduce(0) { $0 + $1.distance }
        return Card {
            if lines.isEmpty {
                EmptyNote("No routes in this period.")
            } else {
                Text("\(lines.count) routes · \(Fmt.dist(total, 0))").font(.subheadline).foregroundStyle(.secondary)
                MapReader { proxy in
                    Map(position: $position) {
                        ForEach(lines) { r in
                            MapPolyline(coordinates: RoutesCard.coordinates(r))
                                .stroke(Activity.color(r.activityType).opacity(picked == nil || picked?.id == r.id ? (lines.count > 50 ? 0.5 : 0.85) : 0.2),
                                        lineWidth: picked?.id == r.id ? 5 : 3)
                        }
                    }
                    .onMapCameraChange { context in span = context.region.span.latitudeDelta }
                    .onTapGesture { at in
                        if let c = proxy.convert(at, from: .local) { picked = nearest(c) }
                    }
                }
                .frame(height: 480)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                if let r = picked {
                    NavigationLink(value: Route.workout(r.uuid)) {
                        HStack {
                            ActivityChip(type: r.activityType)
                            Text("\(Fmt.date(r.start)) · \(Fmt.dist(r.distance))").foregroundStyle(.secondary)
                            Spacer(minLength: 0)
                            Image(systemName: "chevron.right").foregroundStyle(.tertiary)
                        }
                        .font(.subheadline)
                    }
                    .buttonStyle(.plain)
                } else {
                    Text("Tap a route to see which workout it is.").font(.caption).foregroundStyle(.secondary)
                }
                FlowChips {
                    ForEach(kinds, id: \.self) { k in
                        HStack(spacing: 5) {
                            Circle().fill(Activity.color(k)).frame(width: 8, height: 8)
                            Text("\(Activity.name(k)) (\(counts[k] ?? 0))")
                        }
                        .font(.caption)
                    }
                }
            }
        }
    }

    static func coordinates(_ r: RouteLine) -> [CLLocationCoordinate2D] {
        r.points.compactMap { p in p.count >= 2 ? CLLocationCoordinate2D(latitude: p[0], longitude: p[1]) : nil }
    }

    /// The route that passes closest to where the map was touched, when one is near.
    private func nearest(_ c: CLLocationCoordinate2D) -> RouteLine? {
        let k = cos(c.latitude * .pi / 180)
        var best: RouteLine?, least = pow(span * 0.03, 2)
        for r in lines {
            for p in r.points where p.count >= 2 {
                let dy = p[0] - c.latitude, dx = (p[1] - c.longitude) * k
                let d = dx * dx + dy * dy
                if d < least { least = d; best = r }
            }
        }
        return best
    }
}
