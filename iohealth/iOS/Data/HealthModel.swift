import SwiftUI

/// What is around every screen: the account's settings on the web, the types it has data for, and when it last
/// synced (from whichever device). `version` counts up when the figures may have changed (a sync finished, a pull to
/// refresh): every screen reads again.
@MainActor
final class HealthModel: ObservableObject {
    static let shared = HealthModel()

    @Published private(set) var settings = HealthSettings()
    /// The types the account has data for and shows (Settings › Display on the web hides the others), by name.
    @Published private(set) var types: [String: TypeInfo] = [:]
    @Published private(set) var lastSync: LastSync?
    @Published private(set) var version = 0
    /// The settings and types were read at least once.
    @Published private(set) var ready = false
    @Published var problem: String?

    var api: HealthAPI? { SyncEngine.shared.credential.map(HealthAPI.init(credential:)) }

    func has(_ type: String) -> Bool { types[type] != nil }

    /// Reads the settings, the types and the last sync again, and has every screen read again.
    func reload() async {
        guard let api else { return }
        await ReplyCache.shared.clear()
        do {
            async let s = api.settings()
            async let t = api.types()
            let (settings, list) = try await (s, t)
            apply(settings)
            types = Dictionary(list.filter { !settings.hidden($0.type) }.map { ($0.type, $0) }, uniquingKeysWith: { a, _ in a })
            ready = true
            problem = nil
        } catch {
            failed(error)
        }
        lastSync = (try? await api.lastSync()) ?? lastSync
        version += 1
    }

    /// The same, when the last one was a while ago (the app came to the front).
    func reloadIfStale() async {
        if !ready || Date().timeIntervalSince(readAt) > 5 * 60 { await reload() }
    }

    private var readAt = Date.distantPast

    private func apply(_ s: HealthSettings) {
        settings = s
        readAt = Date()
        Fmt.imperial = s.units == "imperial" || (s.units != "metric" && Locale.current.measurementSystem != .metric)
        if let u = s.glucoseUnit { Fmt.mmol = u == "mmol/L" }
    }

    /// A glucose reply says the unit the readings were recorded in: the one shown until Settings says otherwise.
    func noteGlucoseUnit(_ recorded: String) {
        if settings.glucoseUnit == nil { Fmt.mmol = recorded == "mmol/L" }
    }

    /// Saves settings of the account's own (the names given), as Settings on the web does, and reads everything again.
    func save(_ changes: [String: Any]) async {
        guard let api else { return }
        do {
            try await api.save(settings: changes)
            await reload()
        } catch {
            failed(error)
        }
    }

    func synced(items: Int) async {
        if items > 0 { await reload() } else { lastSync = (try? await api?.lastSync()) ?? lastSync }
    }

    func failed(_ error: Error) {
        if error is CancellationError { return }
        if case APIError.signedOut = error {
            SyncEngine.shared.lostSignIn()
            return
        }
        problem = error.localizedDescription
    }

    func forget() async {
        await ReplyCache.shared.clear()
        await MedicineReminders.shared.clear()
        settings = HealthSettings()
        types = [:]
        lastSync = nil
        ready = false
        problem = nil
    }
}
