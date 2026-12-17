import SwiftUI

/// The Family / Mine switch: which library the app shows (LibraryChoice), with the pages built anew for the other
/// one, as the web app reloads its page.
@MainActor
final class LibrarySwitch: ObservableObject {
    static let shared = LibrarySwitch()

    @Published private(set) var mine = LibraryChoice.mine
    /// One more for every change of library: RootView builds the pages anew for it.
    @Published private(set) var turn = 0

    func show(mine: Bool) {
        guard mine != self.mine else { return }
        LibraryChoice.mine = mine
        changed()
    }

    /// The choice was changed elsewhere (signing out puts it back to the family's library): the pages follow.
    func follow() {
        if mine != LibraryChoice.mine { changed() }
    }

    private func changed() {
        mine = LibraryChoice.mine
        let r = Router.shared
        r.tab = .explore
        r.photosPath = []; r.peoplePath = []; r.placesPath = []; r.morePath = []
        r.placesCountry = nil; r.placesRegion = nil
        r.mapQuery = PhotoQuery()
        // answers kept for the other library are not this one's
        IopixClient.shared.session.configuration.urlCache?.removeAllCachedResponses()
        turn += 1
    }
}

/// The switch itself, at the top of Explore, of More and of the sidebar: for an account with a library of its own.
struct LibrarySwitchPicker: View {
    @ObservedObject private var queue = UploadQueue.shared
    @ObservedObject private var library = LibrarySwitch.shared

    var body: some View {
        if queue.account?.ownLibrary == true || library.mine {
            Picker("Library", selection: Binding(get: { library.mine }, set: { library.show(mine: $0) })) {
                Text("Family").tag(false)
                Text("Mine").tag(true)
            }
            .pickerStyle(.segmented)
            .accessibilityLabel("Library")
        }
    }
}

/// What an empty library of one's own says, in place of the pages of a library with photos.
struct EmptyOwnLibrary: View {
    var add: () -> Void

    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: "photo.on.rectangle.angled").font(.system(size: 44)).foregroundStyle(.secondary)
            Text("Your own library").font(.title3.weight(.semibold))
            Text("Photos you add here are yours alone: nobody else sees them, the family's admins included. You can give any of them to the family's library later.")
                .font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
            Button("Add photos", action: add).buttonStyle(.borderedProminent)
        }
        .frame(maxWidth: 420)
        .padding(.horizontal, 24).padding(.top, 60)
        .frame(maxWidth: .infinity)
    }
}

// MARK: - For the family

/// Photos of one's own for the family's library: a copy, or the photos themselves. An editor or admin gives them at
/// once; everybody else offers them, and one of the family's editors accepts or declines.
struct GiveSheet: View {
    let ids: [Int]
    /// The photos that left this library (given as themselves): the list on screen lets go of them.
    var done: (_ moved: [Int]) -> Void = { _ in }

    @ObservedObject private var queue = UploadQueue.shared
    @Environment(\.dismiss) private var dismiss
    @State private var move = false
    @State private var working = false
    @State private var problem: String?

    private var gives: Bool { queue.account?.familyWrite == true }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("The family gets", selection: $move) {
                        Text("A copy").tag(false)
                        Text(ids.count == 1 ? "The photo itself" : "The photos themselves").tag(true)
                    }
                    .pickerStyle(.inline)
                    .labelsHidden()
                } header: {
                    Text(ids.count == 1 ? "The family gets" : "For each of the \(ids.count.formatted()) photos, the family gets")
                } footer: {
                    Text(explanation)
                }
                if let problem { Section { Text(problem).foregroundStyle(.orange) } }
            }
            .navigationTitle(gives ? "Give to the family" : "Offer to the family")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(gives ? "Give" : "Offer") { Task { await send() } }.disabled(working)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private var explanation: String {
        let what = "The date, place, rating, title and caption go along, and so do the family's tags and the family's people on the faces. Tags and people of your own stay behind."
        let kept = move ? " The original goes to your trash once the family has it." : " Your own photo stays where it is."
        return (gives ? "" : "A parent sees what you offer on the Offers page, and accepts or declines it. ") + what + kept
    }

    private func send() async {
        working = true
        defer { working = false }
        do {
            let r = try await ManageAPI.post("api/family/give", ["ids": ids, "mode": move ? "move" : "copy"])
            if let offered = r["offered"] as? [Any] {
                BulkToast.shared.show(offered.count == 1 ? "Offered. A parent answers on the Offers page." : "\(offered.count.formatted()) photos offered. A parent answers on the Offers page.", seconds: 6)
                await queue.refreshAccount()  // the Offers page lists them now
                done([])
            } else {
                let given = (r["given"] as? [Any])?.count ?? 0
                let skipped = r["skipped"] as? [[String: Any]] ?? [], failed = r["failed"] as? [[String: Any]] ?? []
                var text = given == 1 ? "1 photo is in the family's library." : "\(given.formatted()) photos are in the family's library."
                if !skipped.isEmpty { text += skipped.count == 1 ? " 1 was there already." : " \(skipped.count.formatted()) were there already." }
                if let first = failed.first { text += " \(failed.count.formatted()) could not be given: \(first["error"] as? String ?? "")" }
                BulkToast.shared.show(text, seconds: 6)
                done(BulkAPI.ints(r["trashed"]))
            }
            dismiss()
        } catch {
            problem = error.localizedDescription
        }
    }
}

/// Offers: in the family's library, the photos people offer from their own, for an editor or admin to accept or
/// decline; in one's own library, what one offered and what became of it.
struct OffersScreen: View {
    @ObservedObject private var library = LibrarySwitch.shared

    var body: some View {
        Group {
            if library.mine { MyOffers() } else { FamilyOffers() }
        }
        .navigationTitle("Offers")
    }
}

private struct FamilyOffers: View {
    struct Offer: Identifiable, Hashable {
        let id: Int, name: String, owner: String, mode: String, at: Double, ratio: Double
        var image: String { "api/offers/\(id)/image" }
    }
    @State private var offers: [Offer] = []
    @State private var loaded = false
    @State private var problem: String?
    @State private var working = false
    @State private var looking: Offer?
    @State private var notice: Notice?

    var body: some View {
        List {
            Section {
                Text("Photos people offer the family's library from their own. Accepting takes a photo in as its owner asked: a copy, or the photo itself.")
                    .font(.footnote).foregroundStyle(.secondary)
                if let problem {
                    Text(problem).foregroundStyle(.secondary)
                } else if loaded && offers.isEmpty {
                    Text("No photo is waiting for an answer.").foregroundStyle(.secondary)
                }
            }
            ForEach(offers) { o in
                Section {
                    Button { looking = o } label: {
                        RemoteImage(path: o.image, fit: true).frame(maxWidth: .infinity).frame(height: 220)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Look at \(o.name)")
                    VStack(alignment: .leading, spacing: 2) {
                        Text(o.name).font(.subheadline.weight(.medium)).lineLimit(1)
                        Text("From \(o.owner.isEmpty ? "someone" : o.owner) · \(o.mode == "move" ? "the photo itself" : "a copy") · offered \(AdminFormat.when(o.at))")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                    HStack(spacing: 12) {
                        Button("Accept") { Task { await answer([o], accept: true) } }.buttonStyle(.borderedProminent)
                        Button("Decline") { Task { await answer([o], accept: false) } }.buttonStyle(.bordered)
                    }
                    .disabled(working)
                }
            }
        }
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                if offers.count > 1 {
                    Menu {
                        Button("Accept all \(offers.count.formatted())") { Task { await answer(offers, accept: true) } }
                        Button("Decline all \(offers.count.formatted())", role: .destructive) { Task { await answer(offers, accept: false) } }
                    } label: { Image(systemName: "ellipsis.circle") }
                    .disabled(working)
                }
            }
        }
        .task { await load() }
        .refreshable { await load() }
        .sheet(item: $looking) { o in
            NavigationStack {
                RemoteImage(path: o.image + "?size=p", fit: true)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Color.black)
                    .navigationTitle(o.name).navigationBarTitleDisplayMode(.inline)
                    .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { looking = nil } } }
            }
        }
        .notice($notice)
    }

    private func load() async {
        do {
            let j = try await ManageAPI.get("api/offers")
            offers = (j["offers"] as? [[String: Any]] ?? []).compactMap { o in
                guard let id = (o["id"] as? NSNumber)?.intValue else { return nil }
                let w = (o["w"] as? NSNumber)?.doubleValue ?? 0, h = (o["h"] as? NSNumber)?.doubleValue ?? 0
                return Offer(id: id, name: o["name"] as? String ?? "", owner: o["ownerName"] as? String ?? "", mode: o["mode"] as? String ?? "copy",
                             at: (o["at"] as? NSNumber)?.doubleValue ?? 0, ratio: h > 0 ? w / h : 1.4)
            }
            problem = nil
        } catch {
            problem = error.localizedDescription
        }
        loaded = true
    }

    /// The answer to each of these offers, one after the other; what could not be taken stays on the list, with the
    /// first reason said.
    private func answer(_ list: [Offer], accept: Bool) async {
        working = true
        defer { working = false }
        var done = 0, trouble: String?
        for o in list {
            do {
                let r = try await ManageAPI.post("api/offers/\(o.id)/\(accept ? "accept" : "decline")")
                if r["state"] as? String == "pending" {
                    let why = (r["failed"] as? [[String: Any]])?.first?["error"] as? String
                    trouble = trouble ?? "\(o.name) could not be taken: \(why ?? "try again")."
                } else {
                    done += 1
                    ImageCache.shared.forget(o.image)
                    ImageCache.shared.forget(o.image + "?size=p")
                }
            } catch {
                trouble = trouble ?? error.localizedDescription
            }
        }
        if let trouble {
            notice = Notice(text: trouble, failed: done == 0)
        } else if accept {
            BulkToast.shared.show(done == 1 ? "\(list[0].name) is in the family's library." : "\(done.formatted()) photos are in the family's library.")
        } else {
            BulkToast.shared.show(done == 1 ? "\(list[0].name) declined." : "\(done.formatted()) photos declined.")
        }
        await load()
        await UploadQueue.shared.refreshAccount()  // how many still wait
        if accept, done > 0 { NotificationCenter.default.post(name: .iopixPhotosChanged, object: nil) }
    }
}

private struct MyOffers: View {
    struct Offer: Identifiable, Hashable {
        let id: Int, photo: Int, mode: String, state: String, at: Double, decidedAt: Double?, by: String?
        var waits: Bool { state == "pending" }
        /// The photo is still in this library, unless it was accepted as itself (it is the family's now).
        var here: Bool { !(state == "accepted" && mode == "move") }
    }
    @State private var offers: [Offer] = []
    @State private var loaded = false
    @State private var problem: String?
    @State private var viewer: PagerStart?
    @EnvironmentObject private var store: LibraryStore
    @EnvironmentObject private var router: Router

    private var answered: [Offer] { offers.filter { !$0.waits } }

    var body: some View {
        List {
            Section {
                Text("The photos you offered the family's library, and what a parent answered. An offer that still waits can be taken back.")
                    .font(.footnote).foregroundStyle(.secondary)
                if let problem {
                    Text(problem).foregroundStyle(.secondary)
                } else if loaded && offers.isEmpty {
                    Text("You have not offered any photo. In your own library, select photos and choose Offer to the family.").foregroundStyle(.secondary)
                }
            }
            Section {
                ForEach(offers) { o in
                    HStack(spacing: 12) {
                        Group {
                            if o.here {
                                Button { viewer = PagerStart(list: PhotoList(ids: [o.photo]), index: 0) } label: { RemoteImage(path: "thumb/\(o.photo)") }
                                    .buttonStyle(.plain)
                            } else {
                                Color.secondary.opacity(0.12).overlay(Image(systemName: "checkmark").foregroundStyle(.secondary))
                            }
                        }
                        .frame(width: 56, height: 56).clipShape(RoundedRectangle(cornerRadius: 8))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(o.waits ? "Waiting for an answer" : o.state == "accepted" ? "In the family's library" : "Declined").font(.body)
                            Text(became(o)).font(.caption).foregroundStyle(.secondary)
                        }
                        Spacer(minLength: 0)
                        Button(o.waits ? "Take back" : "Clear") {
                            Task { await clear([o.id], o.waits ? "Offer taken back." : "Cleared.") }
                        }
                        .buttonStyle(.bordered).font(.footnote)
                    }
                }
            }
        }
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                if !answered.isEmpty {
                    Button("Clear answered") { Task { await clear(answered.map(\.id), "Answered offers cleared from the list.") } }
                }
            }
        }
        .task { await load() }
        .refreshable { await load() }
        .fullScreenCover(item: $viewer) { PhotoPager(start: $0).environmentObject(store).environmentObject(router) }
    }

    private func became(_ o: Offer) -> String {
        var text = "Offered \(AdminFormat.when(o.at)) as \(o.mode == "move" ? "the photo itself" : "a copy")"
        if !o.waits {
            text += " · \(o.state == "accepted" ? "accepted" : "declined")"
            if let by = o.by, !by.isEmpty { text += " by \(by)" }
            if let d = o.decidedAt, d > 0 { text += " \(AdminFormat.when(d))" }
        }
        return text
    }

    private func load() async {
        do {
            let j = try await ManageAPI.get("api/offers/mine")
            offers = (j["offers"] as? [[String: Any]] ?? []).compactMap { o in
                guard let id = (o["id"] as? NSNumber)?.intValue, let photo = (o["photo"] as? NSNumber)?.intValue else { return nil }
                return Offer(id: id, photo: photo, mode: o["mode"] as? String ?? "copy", state: o["state"] as? String ?? "pending",
                             at: (o["at"] as? NSNumber)?.doubleValue ?? 0, decidedAt: (o["decided_at"] as? NSNumber)?.doubleValue, by: o["by"] as? String)
            }
            problem = nil
        } catch {
            problem = error.localizedDescription
        }
        loaded = true
    }

    private func clear(_ ids: [Int], _ said: String) async {
        do {
            try await ManageAPI.post("api/offers/withdraw", ["ids": ids])
            BulkToast.shared.show(said)
        } catch {
            BulkToast.shared.show(error.localizedDescription, seconds: 6)
        }
        await load()
        await UploadQueue.shared.refreshAccount()
    }
}
