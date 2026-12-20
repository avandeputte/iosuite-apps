import LocalAuthentication
import SwiftUI

/// The signed-in account and what is around every screen. Nothing of the papers is kept on the device.
@MainActor
final class AppModel: ObservableObject {
    @Published var credential: DeviceCredential?
    @Published var summary: Summary?
    @Published var problem: String?
    @Published var showSettings = false
    /// Covered until the person shows it is them (Face ID, Touch ID or the device's passcode).
    @Published var locked = false
    @Published var lockOn: Bool {
        didSet { UserDefaults.standard.set(lockOn, forKey: "lock") }
    }
    /// Counts up when a document changed, was added or went: the lists ask again.
    @Published var changes = 0
    /// Something that takes a while, over the whole screen ("Reading the scan…").
    @Published var working: String?

    private var unlocking = false

    init() {
        lockOn = UserDefaults.standard.object(forKey: "lock") as? Bool ?? true
        credential = Account.load()
        // a file that was opened is on the device for as long as it is looked at: none stays from the last time
        OpenedFiles.clear()
        locked = credential != nil && lockOn && AppModel.canLock
    }

    var api: API? { credential.map(API.init(credential:)) }
    var kinds: [Kind] { summary?.kinds ?? [] }
    var family: [Person] { summary?.family ?? [] }
    var mayAdd: Bool { summary?.may.add ?? false }

    func kind(_ key: String?) -> Kind? { kinds.first { $0.key == key } }

    func failed(_ error: Error, quiet: Bool = false) {
        if case APIError.signedOut = error {
            forget()
            problem = error.localizedDescription
        } else if !quiet {
            problem = error.localizedDescription
        }
    }

    func signedIn(_ c: DeviceCredential) async {
        credential = c
        await refresh(quiet: false)
    }

    func refresh(quiet: Bool = true) async {
        guard let api else { return }
        do {
            summary = try await api.summary()
        } catch {
            failed(error, quiet: quiet)
        }
    }

    /// Something changed: the lists and the counts ask again.
    func changed() {
        changes += 1
        Task { await refresh() }
    }

    func signOut() {
        if let c = credential { Task { await DeviceSignIn.signOut(c) } }
        forget()
    }

    private func forget() {
        Account.clear()
        credential = nil
        summary = nil
        locked = false
        OpenedFiles.clear()
        Task { await PhotoStore.shared.forget() }
    }

    // MARK: the lock

    /// Whether the device has a way to tell it is its owner (a passcode, with or without Face ID or Touch ID).
    static var canLock: Bool { LAContext().canEvaluatePolicy(.deviceOwnerAuthentication, error: nil) }

    /// The app left the screen: covered again when it comes back.
    func leftScreen() {
        if credential != nil, lockOn, AppModel.canLock { locked = true }
    }

    func unlock() {
        guard locked, !unlocking else { return }
        unlocking = true
        let context = LAContext()
        context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "Show your documents") { ok, _ in
            Task { @MainActor in
                self.unlocking = false
                if ok { self.locked = false }
            }
        }
    }
}
