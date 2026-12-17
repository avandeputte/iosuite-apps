import SwiftUI

/// Personal records: the fastest running efforts, the best days, the best health readings, the ring streaks, and the
/// bests of each activity.
struct RecordsView: View {
    @EnvironmentObject private var model: HealthModel

    var body: some View {
        let workouts = model.settings.sectionOn("workouts")
        Page {
            if model.ready {
                Loaded(workouts, load: { api -> RecordsData in
                    let reply = try await api.records()
                    let efforts = workouts ? ((try? await api.efforts()) ?? []) : []
                    return RecordsData(reply: reply, efforts: efforts)
                }) { data in
                    RecordsPage(data: data)
                }
            } else if model.problem == nil {
                ProgressView().frame(maxWidth: .infinity, minHeight: 200)
            }
        }
        .navigationTitle("Personal records")
    }
}

struct RecordsData {
    var reply: RecordsReply
    var efforts: [BestEffort]
}

private struct RecordsPage: View {
    @EnvironmentObject private var model: HealthModel
    var data: RecordsData

    var body: some View {
        let s = model.settings
        let shown = data.reply.records.filter { r in r.group == "workout" ? s.sectionOn("workouts") : !s.hidden(r.type ?? "") }
        let days = shown.filter { $0.group == "day" }
        let health = shown.filter { $0.group == "health" }
        let rings = s.sectionOn("activity") && data.reply.rings.contains { $0.daysClosed > 0 } ? data.reply.rings : []
        let byType = Dictionary(grouping: shown.filter { $0.group == "workout" }, by: { $0.type ?? "" })
        let totals = data.reply.totals.filter { byType[$0.activityType] != nil }
        if data.efforts.isEmpty && days.isEmpty && health.isEmpty && rings.isEmpty && totals.isEmpty {
            Card { EmptyNote("No records yet.") }
        } else {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 300), spacing: 14, alignment: .top)], spacing: 14) {
                if !data.efforts.isEmpty {
                    Card("Fastest running efforts") {
                        ForEach(data.efforts, id: \.name) { e in
                            RecordRow(title: e.name, sub: Fmt.date(e.start), value: Fmt.duration(e.seconds),
                                      valueSub: Fmt.pace(e.seconds / (e.distance / 1000)), route: .workout(e.uuid))
                        }
                    }
                }
                if !days.isEmpty { Card("Best days") { rows(days) } }
                if !health.isEmpty { Card("Health bests") { rows(health) } }
                if !rings.isEmpty {
                    Card("Ring streaks") {
                        ForEach(rings, id: \.ring) { r in
                            RecordRow(title: r.ring, sub: "\(Fmt.num(Double(r.daysClosed))) days closed · current streak \(r.current)",
                                      value: "\(r.longest) days", valueSub: r.longest > 0 ? "ended " + Fmt.date(Fmt.day(r.longestEnded)?.timeIntervalSince1970) : "")
                        }
                    }
                }
                ForEach(totals, id: \.activityType) { t in
                    Card {
                        Text(Activity.name(t.activityType)).font(.headline).foregroundStyle(Activity.color(t.activityType))
                        Text("\(Fmt.num(Double(t.count))) workouts since \(Fmt.date(t.first)) · \(Fmt.hm(t.duration / 60))" + (t.distance > 0 ? " · " + Fmt.dist(t.distance, 0) : ""))
                            .font(.caption).foregroundStyle(.secondary)
                        rows(byType[t.activityType] ?? [])
                    }
                }
            }
        }
    }

    private func rows(_ records: [RecordsReply.Record]) -> some View {
        ForEach(records, id: \.self) { r in
            let speed = r.unit == "s/km" && !Activity.pace.contains(r.type ?? "")
            RecordRow(title: speed ? "Fastest average speed" : r.name, sub: Fmt.date(r.when), value: RecordsPage.text(r), route: r.uuid.map { Route.workout($0) })
        }
    }

    /// A record's value in the units the app shows.
    static func text(_ r: RecordsReply.Record) -> String {
        let unit = r.unit ?? ""
        switch unit {
        case "s": return Fmt.duration(r.value)
        case "m": return r.name == "Most climbing" ? Fmt.elev(r.value) : Fmt.dist(r.value)
        case "s/km": return Activity.pace.contains(r.type ?? "") ? Fmt.pace(r.value) : Fmt.speed(1000 / r.value)
        case "kcal": return Fmt.kcal(r.value)
        default: return (Fmt.num(r.value * HealthType.scale(unit), HealthType.dec(r.type ?? "")) + " " + HealthType.unit(unit)).trimmingCharacters(in: .whitespaces)
        }
    }
}

/// What the record is and when it was set on the left, the value on the right; opens the workout it came from.
private struct RecordRow: View {
    var title: String
    var sub: String
    var value: String
    var valueSub = ""
    var route: Route?

    var body: some View {
        if let route {
            NavigationLink(value: route) { row }.buttonStyle(.plain)
        } else {
            row
        }
    }

    private var row: some View {
        HStack(alignment: .firstTextBaseline) {
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(.subheadline)
                Text(sub).font(.caption).foregroundStyle(route == nil ? Color.secondary : Palette.brand)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 1) {
                Text(value).font(.subheadline.weight(.semibold)).monospacedDigit()
                if !valueSub.isEmpty { Text(valueSub).font(.caption).foregroundStyle(.secondary) }
            }
        }
        .padding(.vertical, 3)
        .contentShape(Rectangle())
    }
}
