import SwiftUI

/// The settings the account keeps (the same as Settings on the web: units, the sections and metrics shown, the
/// glucose range, the maximum heart rate, goals and alerts), and what is this device's own: its sign-in and its
/// medicine reminders. The settings of the server and of the suite are on the web.
struct SettingsView: View {
    @EnvironmentObject private var engine: SyncEngine
    @EnvironmentObject private var model: HealthModel
    @ObservedObject private var reminders = MedicineReminders.shared
    @State private var connectionCheck: String?
    @State private var asking = false
    @State private var low = ""
    @State private var high = ""
    @State private var maxHr = ""
    @State private var filled = false

    static let sections = [("activity", "Activity rings", "the Move, Exercise and Stand card on the dashboard"), ("sleep", "Sleep", "the Sleep page, the last-night card and sleep in Metrics"),
                           ("glucose", "Blood glucose", "the Glucose page and the dashboard's glucose card"), ("workouts", "Workouts", "the Workouts and Map pages and the dashboard's workout cards"),
                           ("records", "Records", "the Records page")]

    private var version: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
    }

    private func save(_ changes: [String: Any]) {
        Task { await model.save(changes) }
    }

    /// A number as it is typed into a field, and back (a comma for the decimals counts too).
    static func plain(_ v: Double) -> String { v == v.rounded() ? String(Int(v)) : String(v) }
    static func parse(_ s: String) -> Double? { HealthSettings.number(s.replacingOccurrences(of: ",", with: ".")) }

    var body: some View {
        let s = model.settings
        List {
            if let p = model.problem { Section { Label(p, systemImage: "exclamationmark.triangle.fill").font(.footnote).foregroundStyle(.red) } }
            if let c = engine.credential { account(c) }
            Section {
                Toggle("Medicine reminders", isOn: $reminders.on)
            } header: {
                Text("This device")
            } footer: {
                Text(reminders.on && reminders.allowed == false ? "Notifications are off for ioHealth in this device's Settings, so no reminder comes here."
                     : "A notification at each time a medicine is due, with a Taken button. Which device sends Health data is on the Sync page.")
            }
            if model.ready {
                Section {
                    Picker("Units", selection: Binding(get: { s.units }, set: { save(["units": $0]) })) {
                        Text("Automatic").tag("auto")
                        Text("Metric").tag("metric")
                        Text("Imperial").tag("imperial")
                    }
                    ForEach(SettingsView.sections, id: \.0) { sec in
                        Toggle(isOn: Binding(get: { s.sectionOn(sec.0) }, set: { on in
                            var hidden = s.hiddenSections
                            if on { hidden.remove(sec.0) } else { hidden.insert(sec.0) }
                            save(["hiddenSections": hidden.sorted()])
                        })) {
                            Text(sec.1)
                            Text(sec.2)
                        }
                    }
                    NavigationLink("Metrics shown") { ShownMetrics() }
                } header: {
                    Text("Display")
                } footer: {
                    Text("Turn off what you don't use to hide it everywhere, on the web too.")
                }
                Section {
                    Picker("Glucose unit", selection: Binding(get: { Fmt.gUnit }, set: { save(["glucoseUnit": $0]) })) {
                        Text("mg/dL").tag("mg/dL")
                        Text("mmol/L").tag("mmol/L")
                    }
                    LabeledContent("Glucose target, from (mg/dL)") { number($low, "70") }
                    LabeledContent("Glucose target, to (mg/dL)") { number($high, "180") }
                    LabeledContent("Maximum heart rate (bpm)") { MaxHrField(text: $maxHr) }
                    if dirty(s) {
                        Button("Save") {
                            save(["glucoseLow": SettingsView.parse(low) ?? 70, "glucoseHigh": SettingsView.parse(high) ?? 180,
                                  "maxHr": SettingsView.parse(maxHr).map { $0 as Any } ?? ""])
                        }
                    }
                } header: {
                    Text("Health")
                } footer: {
                    Text("The target range is usually 70–180 mg/dL (3.9–10.0 mmol/L). The maximum heart rate is for heart rate zones and training load; left empty, it is worked out for you.")
                }
                Section {
                    NavigationLink("Goals and alerts") { GoalsAndAlerts() }
                }
            }
            Section {
                LabeledContent("Version", value: version)
            } footer: {
                Text("Exports, and the settings of the server and of the suite, are in ioHealth on the web.")
            }
        }
        .navigationTitle("Settings")
        .confirmationDialog("Sign out of ioHealth?", isPresented: $asking, titleVisibility: .visible) {
            Button("Sign Out", role: .destructive) { Task { await engine.signOut() } }
        }
        .onAppear { fill(s) }
        .onChange(of: model.version) { _, _ in
            filled = false
            fill(model.settings)
        }
    }

    private func fill(_ s: HealthSettings) {
        guard !filled, model.ready else { return }
        low = SettingsView.plain(s.glucoseLow)
        high = SettingsView.plain(s.glucoseHigh)
        maxHr = s.maxHr.map(SettingsView.plain) ?? ""
        filled = true
    }

    private func dirty(_ s: HealthSettings) -> Bool {
        SettingsView.parse(low) != s.glucoseLow || SettingsView.parse(high) != s.glucoseHigh || SettingsView.parse(maxHr) != s.maxHr
    }

    private func number(_ text: Binding<String>, _ placeholder: String) -> some View {
        TextField(placeholder, text: text).keyboardType(.decimalPad).multilineTextAlignment(.trailing).frame(maxWidth: 90)
    }

    @ViewBuilder private func account(_ c: DeviceCredential) -> some View {
        Section {
            LabeledContent("Server", value: c.base.host() ?? c.base.absoluteString)
            LabeledContent("Signed in as", value: c.name)
            Button("Test connection") { Task { await testConnection() } }
            if let connectionCheck {
                Text(connectionCheck).font(.footnote).foregroundStyle(.secondary)
            }
            if let server = engine.server, server.isPlainRemote {
                Text("This address is plain http outside your own network: this device's password would travel unencrypted. Use an https address.")
                    .font(.footnote).foregroundStyle(.red)
            }
            Button("Sign Out", role: .destructive) { asking = true }
                .disabled(engine.isRunning)
        } header: {
            Text("Account")
        } footer: {
            Text("This device signs in with a password of its own. Signing out gives it back; you can also remove it in Settings › Account on the web.")
        }
    }

    private func testConnection() async {
        guard let server = engine.server else { return }
        connectionCheck = "Checking…"
        do {
            let version = try await SyncClient.check(server)
            connectionCheck = "Reached the server and signed in (schema version \(version))."
        } catch SyncError.unauthorized {
            connectionCheck = nil
            engine.lostSignIn()
        } catch {
            connectionCheck = "Couldn't reach \(server.baseURL.absoluteString): \(error.localizedDescription)"
        }
    }
}

/// The maximum heart rate, with the one worked out from the age or the highest recorded as what stands when it is empty.
private struct MaxHrField: View {
    @EnvironmentObject private var model: HealthModel
    @Binding var text: String
    @State private var worked = ""

    var body: some View {
        TextField(worked.isEmpty ? "—" : worked, text: $text).keyboardType(.numberPad).multilineTextAlignment(.trailing).frame(maxWidth: 90)
            .task {
                if let p = try? await model.api?.profile(), let hr = p.maxHr { worked = Fmt.num(hr) }
            }
    }
}

/// Every metric the account has data for, to hide or show everywhere.
private struct ShownMetrics: View {
    @EnvironmentObject private var model: HealthModel
    @State private var filter = ""

    var body: some View {
        let hidden = model.settings.hiddenTypes
        List {
            Loaded(load: { try await $0.types() }) { all in
                let sorted = all.sorted { HealthType.label($0.type).localizedCaseInsensitiveCompare(HealthType.label($1.type)) == .orderedAscending }
                let shown = sorted.filter { filter.isEmpty || HealthType.label($0.type).localizedCaseInsensitiveContains(filter) }
                ForEach(shown, id: \.type) { t in
                    Toggle(isOn: Binding(get: { !hidden.contains(t.type) }, set: { on in
                        var h = hidden
                        if on { h.remove(t.type) } else { h.insert(t.type) }
                        Task { await model.save(["hiddenTypes": h.sorted()]) }
                    })) {
                        Text(HealthType.label(t.type))
                        Text(Fmt.compact(Double(t.count)) + " samples")
                    }
                }
            }
        }
        .searchable(text: $filter, prompt: "Filter")
        .navigationTitle("Metrics shown")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            Button("Show all") { Task { await model.save(["hiddenTypes": [String]()]) } }.disabled(hidden.isEmpty)
        }
    }
}

/// Goals (a metric, at least or at most, a value in the units the app shows) and the thresholds of the dashboard's alerts.
private struct GoalsAndAlerts: View {
    @EnvironmentObject private var model: HealthModel
    @State private var goals: [Row] = []
    @State private var alerts: [String: String] = [:]
    @State private var filled = false

    struct Row: Identifiable {
        let id = UUID()
        var type: String
        var atMost: Bool
        var value: String
    }
    static let alertRows = [("tir", "Glucose time in range under (last 7 days)", "%"), ("lows", "Glucose lows in the last 7 days, at least", "lows"),
                            ("rhr", "Resting heart rate above your usual by", "bpm"), ("hrv", "Heart rate variability below your usual by", "%"),
                            ("sleep", "Sleep below your usual by", "min a night"), ("sync", "No sync from the iPhone for", "hours")]

    private var types: [TypeInfo] {
        model.types.values.filter { ["quantity", "category", "ring"].contains($0.kind) }
            .sorted { HealthType.label($0.type).localizedCaseInsensitiveCompare(HealthType.label($1.type)) == .orderedAscending }
    }

    /// Goals are kept as the web shows them, in the unit each metric was recorded in; here they are in the app's units.
    private func shown(_ type: String) -> HealthType.Shown { HealthType.shown(model.types[type]?.unit) }

    private func unit(_ type: String) -> String {
        guard let t = model.types[type] else { return "" }
        if type == "sleep_analysis" { return "hours a night" }
        let u = HealthType.shown(t.unit).unit
        return u + (t.cumulative || type.hasPrefix("activity_") ? " a day" : "")
    }

    private func save() {
        var a: [String: Any] = [:]
        for (k, v) in alerts {
            if let d = SettingsView.parse(v) { a[k] = d }
        }
        var g: [[String: Any]] = []
        for r in goals {
            if let v = SettingsView.parse(r.value) { g.append(["type": r.type, "dir": r.atMost ? "max" : "min", "value": shown(r.type).goalBack(v)]) }
        }
        Task { await model.save(["goals": g, "alerts": a]) }
    }

    var body: some View {
        let types = self.types
        Form {
            Section {
                ForEach($goals) { $g in
                    VStack(alignment: .leading, spacing: 6) {
                        Picker("Metric", selection: $g.type) {
                            ForEach(types, id: \.type) { t in Text(HealthType.label(t.type)).tag(t.type) }
                        }
                        HStack {
                            Picker("Direction", selection: $g.atMost) {
                                Text("at least").tag(false)
                                Text("at most").tag(true)
                            }
                            .labelsHidden()
                            TextField("value", text: $g.value).keyboardType(.decimalPad).multilineTextAlignment(.trailing)
                            Text(unit(g.type)).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
                .onDelete { goals.remove(atOffsets: $0) }
                Button("Add a goal") {
                    let used = Set(goals.map(\.type))
                    let first = ["step_count", "body_mass", "sleep_analysis", "apple_exercise_time"].first { model.has($0) && !used.contains($0) } ?? types.first?.type
                    if let first { goals.append(Row(type: first, atMost: first == "body_mass", value: "")) }
                }
            } header: {
                Text("Goals")
            } footer: {
                Text("Shown on the dashboard cards and in Metrics, with streaks. Swipe a goal to remove it.")
            }
            Section {
                ForEach(GoalsAndAlerts.alertRows, id: \.0) { row in
                    // the words on as many lines as they need rather than cut off ("Glucose time in range under (last 7…")
                    HStack(spacing: 8) {
                        Text(row.1).font(.subheadline).frame(maxWidth: .infinity, alignment: .leading)
                        HStack(spacing: 4) {
                            TextField(Fmt.num(HealthSettings.alertDefaults[row.0]), text: Binding(get: { alerts[row.0] ?? "" }, set: { alerts[row.0] = $0 }))
                                .keyboardType(.decimalPad).multilineTextAlignment(.trailing).frame(maxWidth: 60)
                            Text(row.2).font(.caption).foregroundStyle(.secondary)
                        }
                        .fixedSize()
                    }
                }
            } header: {
                Text("Alerts on the dashboard")
            } footer: {
                Text("Empty: the default in grey. 0 turns an alert off. “Your usual” is the last 7 days against the 4 weeks before.")
            }
        }
        .navigationTitle("Goals and alerts")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { Button("Save") { save() } }
        .onAppear {
            guard !filled else { return }
            let s = model.settings
            goals = s.goals.map { Row(type: $0.type, atMost: $0.atMost, value: SettingsView.plain((shown($0.type).goal($0.value) * 100).rounded() / 100)) }
            for (k, v) in s.alerts { alerts[k] = SettingsView.plain(v) }
            filled = true
        }
    }
}
