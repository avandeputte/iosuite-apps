import SwiftUI
import UserNotifications

/// Medicine reminders as this device's own notifications, with a Taken button: at each time a medicine is due
/// (Medicines › a medicine › Remind me at these times), on every iPhone and iPad signed in, whether it syncs or not.
/// They are planned from the medicines on the server each time the app is opened, a sync runs or a medicine changes.
///
/// A medicine without an end repeats every week on its days, so the reminders keep coming when the app is not opened;
/// one with a start or an end is planned day by day for the two weeks ahead. iOS plans whole weeks, so a dose ticked
/// before its time still reminds that day.
@MainActor
final class MedicineReminders: NSObject, ObservableObject, UNUserNotificationCenterDelegate {
    static let shared = MedicineReminders()
    nonisolated static let category = "medicine", takenAction = "taken", prefix = "medicine-"
    /// iOS keeps 64 planned notifications per app.
    static let most = 60

    /// The switch of this device (Settings).
    @Published var on: Bool {
        didSet {
            UserDefaults.standard.set(on, forKey: "medicineReminders")
            Task { await refresh() }
        }
    }
    /// Notifications are allowed for the app; nil: not asked yet.
    @Published private(set) var allowed: Bool?
    /// How many reminders are planned.
    @Published private(set) var planned = 0

    private override init() {
        on = UserDefaults.standard.object(forKey: "medicineReminders") as? Bool ?? true
        super.init()
    }

    /// As the app starts: the Taken button, and the reminders shown while the app is open.
    func start() {
        let center = UNUserNotificationCenter.current()
        center.delegate = self
        let taken = UNNotificationAction(identifier: MedicineReminders.takenAction, title: "Taken", options: [])
        center.setNotificationCategories([UNNotificationCategory(identifier: MedicineReminders.category, actions: [taken], intentIdentifiers: [], options: [])])
    }

    /// Reads the medicines and plans the reminders again. What is planned stays when the server does not answer.
    func refresh() async {
        guard on, let api = HealthModel.shared.api else {
            await clear()
            return
        }
        if let reply = try? await api.medicines(date: Fmt.today) { await plan(reply.medicines) }
    }

    func clear() async {
        let center = UNUserNotificationCenter.current()
        let mine = await center.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(MedicineReminders.prefix) }
        center.removePendingNotificationRequests(withIdentifiers: mine)
        planned = 0
    }

    private func plan(_ medicines: [Medicine]) async {
        let today = Fmt.today
        let reminding = medicines.filter { $0.remind && !$0.times.isEmpty && $0.stoppedOn == nil && ($0.endOn == nil || $0.endOn! >= today) }
        guard !reminding.isEmpty else {
            await clear()
            return
        }
        let center = UNUserNotificationCenter.current()
        if await center.notificationSettings().authorizationStatus == .notDetermined {
            _ = try? await center.requestAuthorization(options: [.alert, .sound])
        }
        let status = await center.notificationSettings().authorizationStatus
        allowed = status == .authorized || status == .provisional || status == .ephemeral
        guard allowed == true else {
            await clear()
            return
        }

        var requests: [UNNotificationRequest] = []
        // every week: the medicines without a start still to come or an end, by weekday and time
        let always = reminding.filter { ($0.startOn == nil || $0.startOn! <= today) && $0.endOn == nil }
        var weekly: [String: [Medicine]] = [:]
        for m in always {
            for d in m.days {
                for slot in m.times { weekly["\(d) \(slot)", default: []].append(m) }
            }
        }
        for key in weekly.keys.sorted() {
            let parts = key.split(separator: " ").map(String.init)
            guard parts.count == 2, let day = Int(parts[0]), var at = MedicineReminders.clock(parts[1]) else { continue }
            at.weekday = (day + 1) % 7 + 1  // the server counts Monday 0 … Sunday 6; the calendar Sunday 1 … Saturday 7
            requests.append(request("w\(key)", weekly[key] ?? [], slot: parts[1], at: at, repeats: true))
        }
        // day by day: the ones with a start or an end, two weeks ahead
        let cal = Calendar.current
        for ahead in 0..<14 {
            guard let date = cal.date(byAdding: .day, value: ahead, to: Date()) else { continue }
            let iso = Fmt.isoDate(date), weekday = (cal.component(.weekday, from: date) + 5) % 7
            let parts = cal.dateComponents([.year, .month, .day], from: date)
            var slots: [String: [Medicine]] = [:]
            for m in reminding where !always.contains(m) && m.taken(on: iso) && m.days.contains(weekday) {
                for slot in m.times { slots[slot, default: []].append(m) }
            }
            for slot in slots.keys.sorted() {
                guard var at = MedicineReminders.clock(slot) else { continue }
                at.year = parts.year; at.month = parts.month; at.day = parts.day
                if let when = cal.date(from: at), when > Date() {
                    requests.append(request("d\(iso) \(slot)", slots[slot] ?? [], slot: slot, at: at, repeats: false))
                }
            }
        }
        await clear()
        for r in requests.prefix(MedicineReminders.most) { try? await center.add(r) }
        planned = min(requests.count, MedicineReminders.most)
    }

    /// The hour and minute of "08:30".
    nonisolated static func clock(_ slot: String) -> DateComponents? {
        let p = slot.split(separator: ":").compactMap { Int($0) }
        guard p.count == 2 else { return nil }
        return DateComponents(hour: p[0], minute: p[1])
    }

    private func request(_ id: String, _ medicines: [Medicine], slot: String, at: DateComponents, repeats: Bool) -> UNNotificationRequest {
        let names = medicines.map(\.name)
        let content = UNMutableNotificationContent()
        content.title = "Time for " + (names.count < 2 ? names.joined() : names.dropLast().joined(separator: ", ") + " and " + (names.last ?? ""))
        let lines = medicines.map { m in [medicines.count > 1 ? m.name : "", m.dose, m.note].filter { !$0.isEmpty }.joined(separator: " · ") }.filter { !$0.isEmpty }
        content.body = lines.isEmpty ? "Due at \(slot)" : lines.joined(separator: "\n")
        content.sound = .default
        content.categoryIdentifier = MedicineReminders.category
        content.threadIdentifier = "medicines"
        content.userInfo = ["slot": slot]
        return UNNotificationRequest(identifier: MedicineReminders.prefix + id, content: content, trigger: UNCalendarNotificationTrigger(dateMatching: at, repeats: repeats))
    }

    /// The Taken button of a reminder: every dose due at that time that day, ticked on the server.
    private func taken(day: String, slot: String) async {
        do {
            guard let api = HealthModel.shared.api else { throw APIError.signedOut }
            try await api.taken(day: day, slot: slot)
        } catch {
            let content = UNMutableNotificationContent()
            content.title = "Not ticked"
            content.body = "The server could not be reached. Open ioHealth and tick the dose under Medicines."
            _ = try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "medicine-failed", content: content, trigger: nil))
        }
    }

    // MARK: UNUserNotificationCenterDelegate

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .list, .sound]
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        let content = response.notification.request.content
        guard content.categoryIdentifier == MedicineReminders.category, response.actionIdentifier == MedicineReminders.takenAction,
              let slot = content.userInfo["slot"] as? String else { return }
        let day = Fmt.isoDate(response.notification.date)
        await MedicineReminders.shared.taken(day: day, slot: slot)
    }
}
