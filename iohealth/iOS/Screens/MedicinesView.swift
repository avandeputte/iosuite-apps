import SwiftUI

/// Medicines and allergies: the doses of a day to tick, the medicines with their times, the allergies, and the last
/// 30 days. Everything here is the person's own; the medicines they take go on their emergency card.
struct MedicinesView: View {
    @EnvironmentObject private var model: HealthModel
    @ObservedObject private var reminders = MedicineReminders.shared
    @State private var day = Fmt.today
    /// Counts up when something was changed: read again.
    @State private var turn = 0
    @State private var problem: String?
    @State private var medicine: Editing<Medicine>?
    @State private var allergy: Editing<Allergy>?

    var body: some View {
        Page {
            if let problem { Label(problem, systemImage: "exclamationmark.triangle.fill").font(.footnote).foregroundStyle(.red) }
            Loaded(day, turn: turn, load: { [day] api in try await api.medicines(date: day) }) { data in
                Columns(minimum: 420) {
                    DayCard(day: data.day, anyMedicine: !data.medicines.isEmpty, date: $day, act: act)
                    VStack(spacing: 14) {
                        MedicineList(medicines: data.medicines) { medicine = Editing(value: $0) }
                        AllergyList(allergies: data.allergies) { allergy = Editing(value: $0) }
                    }
                }
                if data.medicines.contains(where: { !$0.asNeeded }) {
                    Card("The last 30 days") {
                        Loaded(turn: turn, load: { try await $0.medicineHistory() }) { h in HistoryGrid(history: h) }
                    }
                }
            }
            Text(note).font(.caption).foregroundStyle(.secondary)
        }
        .navigationTitle("Medicines")
        .sheet(item: $medicine) { e in MedicineForm(medicine: e.value, act: act) }
        .sheet(item: $allergy) { e in AllergyForm(allergy: e.value, act: act) }
    }

    private var note: String {
        var s = "Only you see your medicines and allergies. They go on your emergency card. "
        if !reminders.on {
            s += "Medicine reminders are off on this device (Settings)."
        } else if reminders.allowed == false {
            s += "Notifications are off for ioHealth in this device's Settings, so no reminder comes here."
        } else {
            s += "A reminder comes on this device at each time, with a Taken button."
        }
        return s
    }

    /// Changes something on the server, reads the page again and plans the reminders again. The answer is whether it worked.
    @MainActor private func act(_ work: @escaping (HealthAPI) async throws -> Void) async -> String? {
        guard let api = model.api else { return "Not signed in." }
        var failed: String?
        do {
            try await work(api)
        } catch {
            if case APIError.signedOut = error { model.failed(error) }
            failed = error.localizedDescription
        }
        problem = failed
        turn += 1
        await reminders.refresh()
        return failed
    }
}

/// What a sheet edits: one there is, or a new one.
struct Editing<T>: Identifiable {
    let id = UUID()
    var value: T?
}

typealias Act = @MainActor (@escaping (HealthAPI) async throws -> Void) async -> String?

enum MedicineText {
    static let weekdays = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"]
    static let severity = ["severe": "Severe", "moderate": "Moderate", "mild": "Mild"]

    static func date(_ slot: String) -> Date {
        let c = MedicineReminders.clock(slot) ?? DateComponents(hour: 8, minute: 0)
        return Calendar.current.date(from: DateComponents(year: 2000, month: 1, day: 1, hour: c.hour, minute: c.minute)) ?? Date()
    }
    static func slot(_ date: Date) -> String {
        let c = Calendar.current.dateComponents([.hour, .minute], from: date)
        return String(format: "%02d:%02d", c.hour ?? 0, c.minute ?? 0)
    }
    /// 08:00 as the device writes times.
    static func time(_ slot: String) -> String { date(slot).formatted(date: .omitted, time: .shortened) }

    static func list(_ xs: [String]) -> String {
        xs.count < 2 ? xs.joined() : xs.dropLast().joined(separator: ", ") + " and " + (xs.last ?? "")
    }
    private static func dayNames(_ days: [Int]) -> String {
        let d = days.sorted()
        if d == [0, 1, 2, 3, 4] { return "weekdays" }
        if d == [5, 6] { return "weekends" }
        return list(d.filter { $0 >= 0 && $0 < 7 }.map { weekdays[$0] })
    }

    /// "08:00 and 20:00, every day", "08:00, Mon, Wed and Fri", "When needed".
    static func schedule(_ m: Medicine) -> String {
        if m.asNeeded { return "When needed" }
        return list(m.times.map(time)) + ", " + (m.days.count == 7 ? "every day" : dayNames(m.days))
    }

    /// How often, without the hours, for the emergency card: "once a day", "twice a day on weekdays", "when needed".
    static func howOften(times: [String], days: [Int], asNeeded: Bool) -> String {
        if asNeeded { return "when needed" }
        let n = times.count
        let words = ["three", "four", "five", "six"]
        let often = n == 1 ? "once" : n == 2 ? "twice" : (n >= 3 && n <= 6 ? words[n - 3] : String(n)) + " times"
        if days.count == 7 { return often + " a day" }
        if days.count == 1 { return n == 1 ? "once a week" : often + " a day, one day a week" }
        return often + " a day on " + dayNames(days)
    }

    static func longDay(_ iso: String) -> String {
        Fmt.day(iso).map { $0.formatted(.dateTime.weekday(.wide).month(.wide).day()) } ?? iso
    }
    static func shortDay(_ iso: String) -> String {
        Fmt.day(iso).map { $0.formatted(date: .numeric, time: .omitted) } ?? iso
    }
}

/// The doses of one day, each to tick taken or skipped, and the medicines taken when needed.
private struct DayCard: View {
    var day: MedicineDay
    var anyMedicine: Bool
    @Binding var date: String
    var act: Act

    var body: some View {
        let today = day.date == Fmt.today
        let done = day.doses.filter { $0.taken != nil }.count
        Card {
            HStack {
                Text(today ? "Today" : MedicineText.longDay(day.date)).font(.headline)
                if !day.doses.isEmpty { Text("\(done) of \(day.doses.count) taken").font(.subheadline).foregroundStyle(.secondary) }
                Spacer(minLength: 8)
                Button { date = Correlate.shift(day.date, -1) } label: { Image(systemName: "chevron.left") }.accessibilityLabel("The day before")
                Button("Today") { date = Fmt.today }.disabled(today)
                Button { date = Correlate.shift(day.date, 1) } label: { Image(systemName: "chevron.right") }.accessibilityLabel("The day after").disabled(today)
            }
            .buttonStyle(.bordered)
            .controlSize(.small)
            if day.doses.isEmpty && day.asNeeded.isEmpty {
                EmptyNote(anyMedicine ? "Nothing due this day." : "Add the medicines you take, and tick each dose here as you take it.")
            }
            ForEach(day.doses) { dose in
                Divider()
                DoseRow(dose: dose, day: day.date, act: act)
            }
            ForEach(day.asNeeded) { x in
                Divider()
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(x.name).fontWeight(.semibold) + Text(x.dose.isEmpty ? "" : " " + x.dose)
                        Text(DayCard.extra(x)).font(.caption).foregroundStyle(.secondary)
                    }
                    Spacer(minLength: 8)
                    if today {
                        Button("Took one") { Task { _ = await act { try await $0.tick(medicine: x.medicine) } } }
                            .buttonStyle(.bordered).controlSize(.small).fixedSize()
                    }
                }
            }
        }
    }

    static func extra(_ x: MedicineDay.Extra) -> String {
        var s = "When needed"
        if !x.taken.isEmpty { s += " · taken at " + MedicineText.list(x.taken.map { Fmt.time($0.at) }) }
        if !x.note.isEmpty { s += " · " + x.note }
        return s
    }
}

private struct DoseRow: View {
    var dose: MedicineDay.Dose
    var day: String
    var act: Act

    private func tick(taken: Bool, skipped: Bool) {
        Task { _ = await act { try await $0.tick(medicine: dose.medicine, day: day, slot: dose.slot, taken: taken, skipped: skipped) } }
    }

    var body: some View {
        let late = dose.taken == nil && !dose.skipped && dose.at < Date().timeIntervalSince1970
        let time = Text(MedicineText.time(dose.slot)).monospacedDigit().foregroundStyle(late ? Palette.bad : Color.secondary)
            .fixedSize().frame(minWidth: 70, alignment: .leading)
        // the buttons beside the medicine when it fits on its line, else under it (static/app.css .dose); a time,
        // a name or a button is never broken
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                time
                what
                Spacer(minLength: 8)
                buttons
            }
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                time
                VStack(alignment: .leading, spacing: 6) {
                    what
                    HStack(spacing: 8) { buttons }
                }
                Spacer(minLength: 0)
            }
        }
        .font(.subheadline)
    }

    private var what: some View {
        VStack(alignment: .leading, spacing: 2) {
            (Text(dose.name).fontWeight(.semibold) + Text(dose.dose.isEmpty ? "" : " " + dose.dose))
                .strikethrough(dose.skipped, color: .secondary)
            if !dose.note.isEmpty { Text(dose.note).font(.caption).foregroundStyle(.secondary) }
            if let at = dose.taken {
                Label("Taken " + Fmt.time(at), systemImage: "checkmark").font(.caption).foregroundStyle(Palette.ok)
            } else if dose.skipped {
                Text("Skipped").font(.caption).foregroundStyle(.secondary)
            }
        }
    }

    @ViewBuilder private var buttons: some View {
        if dose.taken != nil || dose.skipped {
            Button("Undo") { tick(taken: false, skipped: false) }.buttonStyle(.bordered).controlSize(.small).fixedSize()
        } else {
            Button("Skip") { tick(taken: false, skipped: true) }.buttonStyle(.bordered).controlSize(.small).fixedSize()
            Button { tick(taken: true, skipped: false) } label: { Label("Taken", systemImage: "checkmark") }
                .buttonStyle(.borderedProminent).controlSize(.small).fixedSize()
        }
    }
}

private struct MedicineList: View {
    var medicines: [Medicine]
    /// A medicine was touched (nil: add one).
    var edit: (Medicine?) -> Void

    var body: some View {
        let now = medicines.filter { $0.taken() }, before = medicines.filter { !$0.taken() }
        Card {
            HStack {
                Text("Your medicines").font(.headline)
                Spacer()
                Button { edit(nil) } label: { Label("Add", systemImage: "plus") }.buttonStyle(.bordered).controlSize(.small)
            }
            if now.isEmpty { EmptyNote("No medicines yet.") }
            ForEach(now) { m in row(m) }
            if !before.isEmpty {
                DisclosureGroup("Stopped (\(before.count))") {
                    ForEach(before) { m in row(m) }
                }
                .font(.subheadline)
                .tint(.secondary)
            }
        }
    }

    private func row(_ m: Medicine) -> some View {
        Button { edit(m) } label: {
            HStack(alignment: .firstTextBaseline) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(m.name).fontWeight(.semibold) + Text(m.dose.isEmpty ? "" : " " + m.dose)
                    Text(MedicineList.detail(m)).font(.caption).foregroundStyle(.secondary)
                }
                Spacer(minLength: 8)
                if !m.remind && !m.asNeeded { Badge("no reminder") }
                if !m.onCard { Badge("not on the card") }
                Image(systemName: "chevron.right").font(.caption).foregroundStyle(.tertiary)
            }
            .font(.subheadline)
            .padding(.vertical, 3)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    static func detail(_ m: Medicine) -> String {
        var s = MedicineText.schedule(m)
        if !m.reason.isEmpty { s += " · " + m.reason }
        if let d = m.stoppedOn { s += " · stopped " + MedicineText.shortDay(d) } else if let d = m.endOn, !m.taken() { s += " · ended " + MedicineText.shortDay(d) }
        return s
    }
}

struct Badge: View {
    var text: String
    var color = Color.secondary
    init(_ text: String, color: Color = .secondary) { self.text = text; self.color = color }
    var body: some View {
        Text(text).font(.caption2).foregroundStyle(color).lineLimit(1).fixedSize().padding(.horizontal, 6).padding(.vertical, 2)
            .background(color.opacity(0.14), in: Capsule())
    }
}

private struct AllergyList: View {
    var allergies: [Allergy]
    var edit: (Allergy?) -> Void

    static func color(_ severity: String) -> Color {
        severity == "severe" ? Palette.bad : severity == "moderate" ? Palette.warn : .secondary
    }

    var body: some View {
        Card {
            HStack {
                Text("Allergies").font(.headline)
                Spacer()
                Button { edit(nil) } label: { Label("Add", systemImage: "plus") }.buttonStyle(.bordered).controlSize(.small)
            }
            if allergies.isEmpty { EmptyNote("No allergies written down.") }
            ForEach(allergies) { a in
                Button { edit(a) } label: {
                    HStack(alignment: .firstTextBaseline) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(a.name).fontWeight(.semibold)
                            let more = [a.reaction, a.note].filter { !$0.isEmpty }.joined(separator: " · ")
                            if !more.isEmpty { Text(more).font(.caption).foregroundStyle(.secondary) }
                        }
                        Spacer(minLength: 8)
                        if let s = MedicineText.severity[a.severity] { Badge(s, color: AllergyList.color(a.severity)) }
                        Image(systemName: "chevron.right").font(.caption).foregroundStyle(.tertiary)
                    }
                    .font(.subheadline)
                    .padding(.vertical, 3)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
    }
}

/// A row per medicine, a square per day: all taken, some, not ticked, skipped.
private struct HistoryGrid: View {
    var history: MedicineHistory

    private struct Line: Identifiable {
        var id: Int
        var name: String
        var cells: [Color]
        var share: String
    }
    static let full = Palette.ok, part = Palette.ok.opacity(0.4), missed = Color(hex: 0xef4444), skipped = Color(.systemGray2), blank = Color(.systemFill)

    private var lines: [Line] {
        var ids: [Int] = []
        for d in history.days {
            for m in d.medicines where !ids.contains(m.medicine) { ids.append(m.medicine) }
        }
        return ids.map { id -> Line in
            var due = 0, taken = 0
            var cells: [Color] = []
            for d in history.days {
                guard let m = d.medicines.first(where: { $0.medicine == id }) else {
                    cells.append(HistoryGrid.blank)
                    continue
                }
                let toCome = d.date == history.to && m.taken < m.due  // today, still to come
                if !toCome {
                    due += m.due
                    taken += m.taken
                }
                cells.append(HistoryGrid.cell(m, toCome))
            }
            return Line(id: id, name: history.names[String(id)] ?? "?", cells: cells, share: due > 0 ? "\(Int((Double(taken) / Double(due) * 100).rounded()))%" : "—")
        }
    }

    private static func cell(_ m: MedicineHistory.Count, _ toCome: Bool) -> Color {
        if m.taken >= m.due { return full }
        if toCome { return blank }
        if m.taken > 0 { return part }
        return m.skipped >= m.due ? skipped : missed
    }

    var body: some View {
        let lines = self.lines
        if lines.isEmpty {
            EmptyNote("Nothing was due.")
        } else {
            ForEach(lines) { line in
                VStack(alignment: .leading, spacing: 3) {
                    HStack {
                        Text(line.name).font(.subheadline)
                        Spacer()
                        Text(line.share).font(.caption).foregroundStyle(.secondary).monospacedDigit()
                    }
                    HStack(spacing: 2) {
                        ForEach(line.cells.indices, id: \.self) { i in
                            RoundedRectangle(cornerRadius: 2).fill(line.cells[i]).frame(maxWidth: .infinity).frame(height: 14)
                        }
                    }
                }
            }
            FlowChips(spacing: 12) {
                legend(HistoryGrid.full, "all taken")
                legend(HistoryGrid.part, "some")
                legend(HistoryGrid.missed, "not ticked")
                legend(HistoryGrid.skipped, "skipped")
            }
        }
    }

    private func legend(_ color: Color, _ text: String) -> some View {
        HStack(spacing: 4) {
            RoundedRectangle(cornerRadius: 2).fill(color).frame(width: 10, height: 10)
            Text(text).font(.caption).foregroundStyle(.secondary)
        }
    }
}

/// A time of the day a medicine is taken at, in the form.
private struct Slot: Identifiable {
    let id = UUID()
    var at: Date
}

/// A medicine: what, how much, what for, when, and whether it reminds and goes on the emergency card.
private struct MedicineForm: View {
    var medicine: Medicine?
    var act: Act
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var dose = ""
    @State private var reason = ""
    @State private var note = ""
    @State private var asNeeded = false
    @State private var times = [Slot(at: MedicineText.date("08:00"))]
    @State private var days = Set(0..<7)
    @State private var remind = true
    @State private var onCard = true
    @State private var starts = false
    @State private var start = Date()
    @State private var ends = false
    @State private var end = Date()
    @State private var problem: String?
    @State private var busy = false
    @State private var deleting = false

    private var fields: [String: Any] {
        ["name": name, "dose": dose, "reason": reason, "note": note,
         "times": asNeeded ? [String]() : times.map { MedicineText.slot($0.at) }, "days": days.sorted(),
         "startOn": starts ? Fmt.isoDate(start) as Any : NSNull(), "endOn": ends ? Fmt.isoDate(end) as Any : NSNull(),
         "remind": remind, "onCard": onCard]
    }

    private func send(_ work: @escaping (HealthAPI) async throws -> Void) {
        busy = true
        Task {
            problem = await act(work)
            busy = false
            if problem == nil { dismiss() }
        }
    }

    private func save(stopped: String?? = nil) {
        guard !name.trimmingCharacters(in: .whitespaces).isEmpty else {
            problem = "Give the medicine a name."
            return
        }
        var f = fields
        if let stopped { f["stoppedOn"] = stopped.map { $0 as Any } ?? NSNull() }
        let id = medicine?.id, payload = f
        send { try await $0.save(medicine: id, payload) }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Name (Lisinopril)", text: $name)
                    TextField("Dose (10 mg, 1 tablet)", text: $dose)
                    TextField("What for (blood pressure)", text: $reason)
                    TextField("Note (with food)", text: $note)
                }
                Section("When") {
                    Picker("When", selection: $asNeeded) {
                        Text("At set times").tag(false)
                        Text("When needed").tag(true)
                    }
                    .pickerStyle(.segmented)
                    if !asNeeded {
                        ForEach($times) { $t in
                            HStack {
                                DatePicker("At", selection: $t.at, displayedComponents: .hourAndMinute)
                                if times.count > 1 {
                                    Button(role: .destructive) { times.removeAll { $0.id == t.id } } label: { Image(systemName: "minus.circle") }
                                        .buttonStyle(.borderless).accessibilityLabel("Remove this time")
                                }
                            }
                        }
                        if times.count < 8 {
                            Button("Add a time") { times.append(Slot(at: MedicineText.date(times.isEmpty ? "08:00" : "20:00"))) }
                        }
                        HStack(spacing: 4) {
                            ForEach(0..<7, id: \.self) { d in
                                Button {
                                    if days.contains(d) { if days.count > 1 { days.remove(d) } } else { days.insert(d) }
                                } label: {
                                    // seven in a row on a phone: "Wed" stays on one line, a little smaller if it must
                                    Text(MedicineText.weekdays[d]).lineLimit(1).minimumScaleFactor(0.6)
                                }
                                .buttonStyle(.bordered)
                                .tint(days.contains(d) ? Palette.brand : .secondary)
                                .frame(maxWidth: .infinity)
                            }
                        }
                        .font(.caption)
                        .controlSize(.small)
                        Toggle("Remind me at these times", isOn: $remind)
                    }
                }
                Section {
                    Toggle("Starts on a day", isOn: $starts)
                    if starts { DatePicker("Starts", selection: $start, displayedComponents: .date) }
                    Toggle("Ends on a day", isOn: $ends)
                    if ends { DatePicker("Ends", selection: $end, displayedComponents: .date) }
                    Toggle("On my emergency card", isOn: $onCard)
                }
                if let problem { Section { Text(problem).foregroundStyle(.red) } }
                if let m = medicine {
                    Section {
                        if m.taken() { Button("Stopped taking it") { save(stopped: .some(Fmt.today)) } }
                        if m.stoppedOn != nil { Button("Taking it again") { save(stopped: .some(nil)) } }
                        Button("Delete", role: .destructive) { deleting = true }
                    }
                }
            }
            .navigationTitle(medicine?.name ?? "Add a medicine")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(medicine == nil ? "Add" : "Save") { save() }.disabled(busy) }
            }
            .confirmationDialog("Delete \(medicine?.name ?? "")?", isPresented: $deleting, titleVisibility: .visible) {
                Button("Delete", role: .destructive) {
                    if let id = medicine?.id { send { try await $0.delete(medicine: id) } }
                }
            } message: {
                Text("It goes with every dose ticked. To keep that, stop taking it instead.")
            }
            .onAppear(perform: fill)
        }
    }

    private func fill() {
        guard let m = medicine else { return }
        name = m.name; dose = m.dose; reason = m.reason; note = m.note
        asNeeded = m.asNeeded
        if !m.times.isEmpty { times = m.times.map { Slot(at: MedicineText.date($0)) } }
        days = Set(m.days)
        remind = m.remind; onCard = m.onCard
        if let d = m.startOn.flatMap(Fmt.day) { starts = true; start = d }
        if let d = m.endOn.flatMap(Fmt.day) { ends = true; end = d }
    }
}

private struct AllergyForm: View {
    var allergy: Allergy?
    var act: Act
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var reaction = ""
    @State private var severity = ""
    @State private var note = ""
    @State private var problem: String?
    @State private var busy = false

    private func send(_ work: @escaping (HealthAPI) async throws -> Void) {
        busy = true
        Task {
            problem = await act(work)
            busy = false
            if problem == nil { dismiss() }
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Allergic to (penicillin, peanuts, bee stings)", text: $name)
                    TextField("Reaction (hives, swelling, anaphylaxis)", text: $reaction)
                    Picker("How bad", selection: $severity) {
                        Text("Not said").tag("")
                        Text("Mild").tag("mild")
                        Text("Moderate").tag("moderate")
                        Text("Severe").tag("severe")
                    }
                    TextField("Note (EpiPen in the bag)", text: $note)
                }
                if let problem { Section { Text(problem).foregroundStyle(.red) } }
                if let a = allergy {
                    Section {
                        Button("Delete", role: .destructive) { send { try await $0.delete(allergy: a.id) } }
                    }
                }
            }
            .navigationTitle(allergy?.name ?? "Add an allergy")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(allergy == nil ? "Add" : "Save") {
                        guard !name.trimmingCharacters(in: .whitespaces).isEmpty else {
                            problem = "Say what the allergy is to."
                            return
                        }
                        let id = allergy?.id
                        let fields: [String: Any] = ["name": name, "reaction": reaction, "severity": severity, "note": note]
                        send { try await $0.save(allergy: id, fields) }
                    }
                    .disabled(busy)
                }
            }
            .onAppear {
                guard let a = allergy else { return }
                name = a.name; reaction = a.reaction; severity = a.severity; note = a.note
            }
        }
    }
}
