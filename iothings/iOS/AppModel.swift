import SwiftUI

/// The signed-in account and what is around every screen: the places, the labels, the family and the currency.
@MainActor
final class AppModel: ObservableObject {
    @Published var credential: DeviceCredential?
    @Published var summary: Summary?
    @Published var problem: String?
    @Published var showSettings = false
    /// Counts up when a thing changed, was added or went: the lists ask again.
    @Published var changes = 0
    /// Something that takes a while, over the whole screen ("Sending the photo…").
    @Published var working: String?

    init() {
        credential = Account.load()
        // a file that was opened is on the device for as long as it is looked at: none stays from the last time
        OpenedFiles.clear()
    }

    var api: API? { credential.map(API.init(credential:)) }
    var places: [Place] { summary?.locations ?? [] }
    var labels: [ThingLabel] { summary?.labels ?? [] }
    var family: [Person] { summary?.family ?? [] }
    var currency: String { summary?.currency ?? "USD" }
    var mayAdd: Bool { summary?.may.add ?? false }
    var mayEditAll: Bool { summary?.may.editAll ?? false }

    func place(_ id: Int?) -> Place? { places.first { $0.id == id } }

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
        OpenedFiles.clear()
        Task { await PhotoStore.shared.forget() }
    }
}
