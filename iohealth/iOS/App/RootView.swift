import SwiftUI

/// The pages of the app, as the web app's menu names them.
enum Screen: String, CaseIterable, Identifiable {
    case dashboard, day, metrics, workouts, correlations, map, records, sleep, glucose, medicines, emergency, sync, settings

    var id: String { rawValue }
    var title: String {
        switch self {
        case .dashboard: return "Dashboard"
        case .day: return "Day"
        case .metrics: return "Metrics"
        case .workouts: return "Workouts"
        case .correlations: return "Correlations"
        case .map: return "Map"
        case .records: return "Records"
        case .sleep: return "Sleep"
        case .glucose: return "Glucose"
        case .medicines: return "Medicines"
        case .emergency: return "Emergency card"
        case .sync: return "Sync"
        case .settings: return "Settings"
        }
    }
    var icon: String {
        switch self {
        case .dashboard: return "square.grid.2x2"
        case .day: return "calendar"
        case .metrics: return "chart.xyaxis.line"
        case .workouts: return "figure.run"
        case .correlations: return "chart.dots.scatter"
        case .map: return "map"
        case .records: return "trophy"
        case .sleep: return "bed.double"
        case .glucose: return "drop"
        case .medicines: return "pills"
        case .emergency: return "staroflife"
        case .sync: return "arrow.triangle.2.circlepath"
        case .settings: return "gearshape"
        }
    }
    /// The pages of the tab bar on an iPhone; the rest is under More.
    static let tabs: [Screen] = [.dashboard, .day, .metrics, .workouts]
    /// The rest, in the groups of the web app's sidebar.
    static let groups: [(String, [Screen])] = [("Analysis", [.correlations, .map, .records]), ("Health", [.sleep, .glucose, .medicines, .emergency]),
                                               ("", [.sync, .settings])]

    /// Settings › Display hides the pages of a section that is not used.
    func shown(_ settings: HealthSettings) -> Bool {
        switch self {
        case .workouts, .map: return settings.sectionOn("workouts")
        case .records: return settings.sectionOn("records")
        case .sleep: return settings.sectionOn("sleep")
        case .glucose: return settings.sectionOn("glucose")
        default: return true
        }
    }
}

/// Where a tap inside a page leads.
enum Route: Hashable {
    case workout(String)
    /// yyyy-mm-dd
    case day(String)
    case metrics([String], range: String)
    case screen(Screen)
}

struct RootView: View {
    @EnvironmentObject private var engine: SyncEngine
    @EnvironmentObject private var model: HealthModel
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.horizontalSizeClass) private var sizeClass

    var body: some View {
        Group {
            if engine.credential == nil {
                SignInView()
            } else {
                VStack(spacing: 0) {
                    SyncBar()
                    Divider()
                    if sizeClass == .regular { SidebarLayout() } else { TabLayout() }
                }
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { opened() }
        }
        .task {
            // the first time: signed in the way the other ioSuite apps of this device are (shared/DeviceSignIn)
            if engine.credential == nil, let answer = await DeviceSignIn.signInWithOtherApp(.iohealth) {
                engine.signedIn(answer.credential)
            }
            opened()
        }
    }

    /// The app came to the front: the figures are read again when they are a while old, and this iPhone syncs when
    /// it is the one that does.
    private func opened() {
        guard engine.credential != nil else { return }
        Task {
            await model.reloadIfStale()
            await MedicineReminders.shared.refresh()
            guard engine.syncsHere, engine.autoSync, engine.authorized, !engine.isRunning else { return }
            if let last = engine.lastSynced, Date().timeIntervalSince(last) < 5 * 60 { return }
            await engine.syncNow(trigger: .launch, deadline: nil)
        }
    }
}

/// The sign-in of the ioSuite apps (shared/DeviceSignIn): the server's address for apps, the name and password, and
/// the code of two-step sign-in when the account has it. This device gets an app password of its own.
struct SignInView: View {
    @EnvironmentObject private var engine: SyncEngine

    var body: some View {
        NavigationStack {
            DeviceSignInForm(app: .iohealth, onSignedIn: { answer in engine.signedIn(answer.credential) })
                .safeAreaInset(edge: .top) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("ioHealth").font(.title2.bold())
                        Text("Your Apple Health data on your own server: rings, sleep, workouts and every metric.")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 20)
                    .padding(.vertical, 10)
                    .background(.bar)
                }
                .navigationTitle("Sign In")
                .navigationBarTitleDisplayMode(.inline)
        }
    }
}

/// On top of every screen: when the data was last sent, and Sync now. On a device that does not send Health data (an
/// iPad, or an iPhone whose switch is off) it says which device did, and reads the figures again.
struct SyncBar: View {
    @EnvironmentObject private var engine: SyncEngine
    @EnvironmentObject private var model: HealthModel
    @State private var refreshing = false

    var body: some View {
        HStack(spacing: 10) {
            status.font(.footnote).lineLimit(2).frame(maxWidth: .infinity, alignment: .leading)
            if engine.syncsHere {
                Button {
                    Task { await engine.syncNow(trigger: .manual, deadline: nil) }
                } label: {
                    Label("Sync now", systemImage: "arrow.triangle.2.circlepath")
                }
                .disabled(engine.isRunning)
            } else {
                Button {
                    Task {
                        refreshing = true
                        await model.reload()
                        refreshing = false
                    }
                } label: {
                    Label("Refresh", systemImage: "arrow.clockwise")
                }
                .disabled(refreshing)
            }
        }
        .buttonStyle(.borderedProminent)
        .controlSize(.small)
        .padding(.horizontal, 16)
        .padding(.vertical, 7)
        .background(.bar)
    }

    @ViewBuilder private var status: some View {
        switch engine.state {
        case .authorizing:
            Text("Waiting for Health permission…")
        case .syncing:
            HStack(spacing: 8) {
                ProgressView().controlSize(.small)
                Text(engine.currentType.isEmpty ? "Syncing…" : "Reading \(engine.currentType)… \(engine.sentCount.formatted()) sent").monospacedDigit()
            }
        case .failed(let m):
            Label(m, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red)
        case .paused(let n):
            Label("Sent \(n.formatted()) items; the rest goes next time.", systemImage: "pause.circle.fill").foregroundStyle(.orange)
        case .done(let n) where n > 0:
            Label("Synced just now · \(n.formatted()) items sent", systemImage: "checkmark.circle.fill").foregroundStyle(.green)
        default:
            if engine.syncsHere {
                if !engine.authorized {
                    Text("Sync now asks for your Health data first.").foregroundStyle(.secondary)
                } else if let d = engine.lastSynced {
                    Text("Synced \(Fmt.ago(d.timeIntervalSince1970)) from this iPhone").foregroundStyle(.secondary)
                } else {
                    Text("Not synced yet").foregroundStyle(.secondary)
                }
            } else if let l = model.lastSync {
                Text("Last sync \(Fmt.ago(l.at))" + (l.device.isEmpty ? "" : " from \(l.device)")).foregroundStyle(.secondary)
            } else {
                Text(SyncEngine.deviceCanSync ? "Sync is off on this iPhone" : "Health data is sent by your iPhone").foregroundStyle(.secondary)
            }
        }
    }
}

/// A page in a navigation stack of its own, with the pages a tap inside it leads to.
struct Stack<Content: View>: View {
    var content: Content
    init(@ViewBuilder content: () -> Content) { self.content = content() }

    var body: some View {
        NavigationStack {
            content.navigationDestination(for: Route.self) { route in
                switch route {
                case .workout(let id): WorkoutView(uuid: id)
                case .day(let date): DayView(date: date)
                case .metrics(let types, let range): MetricsView(types: types, range: range)
                case .screen(let s): ScreenView(screen: s)
                }
            }
        }
    }
}

struct ScreenView: View {
    var screen: Screen
    var body: some View {
        switch screen {
        case .dashboard: DashboardView()
        case .day: DayView(date: nil)
        case .metrics: MetricsView()
        case .workouts: WorkoutsView()
        case .correlations: CorrelationsView()
        case .map: RoutesMapView()
        case .records: RecordsView()
        case .sleep: SleepView()
        case .glucose: GlucoseView()
        case .medicines: MedicinesView()
        case .emergency: EmergencyView()
        case .sync: SyncView()
        case .settings: SettingsView()
        }
    }
}

/// An iPhone: the web app's bottom bar (Dashboard, Day, Metrics, Workouts) and the rest under More.
struct TabLayout: View {
    @EnvironmentObject private var model: HealthModel

    var body: some View {
        TabView {
            ForEach(Screen.tabs.filter { $0.shown(model.settings) }) { s in
                Stack { ScreenView(screen: s) }
                    .tabItem { Label(s.title, systemImage: s.icon) }
            }
            Stack {
                List {
                    ForEach(Screen.groups, id: \.0) { group in
                        Section(group.0) {
                            ForEach(group.1.filter { $0.shown(model.settings) }) { s in
                                NavigationLink(value: Route.screen(s)) { Label(s.title, systemImage: s.icon) }
                            }
                        }
                    }
                }
                .navigationTitle("More")
            }
            .tabItem { Label("More", systemImage: "ellipsis") }
        }
    }
}

/// An iPad: the web app's sidebar beside the page.
struct SidebarLayout: View {
    @EnvironmentObject private var model: HealthModel
    @State private var selection: Screen? = .dashboard

    var body: some View {
        NavigationSplitView {
            List(selection: $selection) {
                Section {
                    ForEach(Screen.tabs.filter { $0.shown(model.settings) }) { s in
                        Label(s.title, systemImage: s.icon).tag(s)
                    }
                }
                ForEach(Screen.groups, id: \.0) { group in
                    Section(group.0) {
                        ForEach(group.1.filter { $0.shown(model.settings) }) { s in
                            Label(s.title, systemImage: s.icon).tag(s)
                        }
                    }
                }
            }
            .navigationTitle("ioHealth")
        } detail: {
            Stack { ScreenView(screen: selection ?? .dashboard) }
                .id(selection)
        }
    }
}
