import SwiftUI

/// A thing to open.
struct ThingRef: Hashable {
    var id: Int
}

/// The Things tab: every thing still here, searchable and narrowed by place, label and whose.
struct ThingsTab: View {
    @State private var path = NavigationPath()

    var body: some View {
        NavigationStack(path: $path) {
            ThingList(title: "Things", base: API.Query(), path: $path)
                .navigationDestination(for: ThingRef.self) { ThingView(id: $0.id) }
                .toolbar { ToolbarItem(placement: .topBarLeading) { SettingsButton() } }
        }
    }
}

struct ThingList: View {
    @EnvironmentObject private var model: AppModel
    let title: String
    let base: API.Query
    @Binding var path: NavigationPath

    @State private var query = API.Query()
    @State private var words = ""
    @State private var things: [Thing] = []
    @State private var loaded = false
    @State private var failure: String?
    @State private var adding = false

    private var asked: API.Query {
        var q = query
        q.q = words
        if let l = base.location { q.location = l }
        if base.warrantySoon { q.warrantySoon = true }
        return q
    }

    private var narrowed: Bool {
        query.label != nil || query.person != nil || query.archived != nil || query.warrantySoon || query.sort != nil
            || (base.location == nil && query.location != nil)
    }

    var body: some View {
        List {
            if let failure, things.isEmpty {
                ContentUnavailableView("Couldn't load the things", systemImage: "wifi.exclamationmark", description: Text(failure))
            } else if loaded, things.isEmpty {
                if !words.isEmpty {
                    ContentUnavailableView.search(text: words)
                } else {
                    ContentUnavailableView(base.location != nil ? "Nothing here" : "No things", systemImage: "shippingbox",
                                           description: Text(narrowed ? "None that fit." : model.mayAdd ? "Add one with +." : "Nothing yet."))
                }
            }
            ForEach(things) { t in
                NavigationLink(value: ThingRef(id: t.id)) { ThingRow(thing: t, showPlace: base.location == nil) }
            }
        }
        .listStyle(.plain)
        .navigationTitle(title)
        .searchable(text: $words, prompt: "Search things")
        .refreshable { await load() }
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                filterMenu
                if model.mayAdd {
                    Button { adding = true } label: { Image(systemName: "plus") }.accessibilityLabel("New thing")
                }
            }
        }
        .sheet(isPresented: $adding) {
            ThingEditor(thing: nil, place: base.location) { t in
                model.changed()
                path.append(ThingRef(id: t.id))
            }
        }
        .task(id: asked) {
            if !words.isEmpty { try? await Task.sleep(for: .milliseconds(300)) }
            guard !Task.isCancelled else { return }
            await load()
        }
        .onChange(of: model.changes) { _, _ in Task { await load() } }
    }

    private var filterMenu: some View {
        Menu {
            if base.location == nil, !model.places.isEmpty {
                Picker("Place", selection: $query.location) {
                    Text("Everywhere").tag(Int?.none)
                    ForEach(model.places) { p in Text(p.path).tag(Optional(p.id)) }
                }
                .pickerStyle(.menu)
            }
            if !model.labels.isEmpty {
                Picker("Label", selection: $query.label) {
                    Text("Any label").tag(Int?.none)
                    ForEach(model.labels) { l in Text(l.name).tag(Optional(l.id)) }
                }
                .pickerStyle(.menu)
            }
            if !model.family.isEmpty {
                Picker("Whose", selection: $query.person) {
                    Text("Everyone’s").tag(Int?.none)
                    ForEach(model.family) { p in Text(p.displayName).tag(Optional(p.id)) }
                }
                .pickerStyle(.menu)
            }
            Picker("Sort", selection: $query.sort) {
                Text("Name").tag(String?.none)
                Text("Newest").tag(Optional("new"))
                Text("Changed lately").tag(Optional("updated"))
                Text("Warranty ends").tag(Optional("warranty"))
                Text("Price").tag(Optional("price"))
                Text("Bought lately").tag(Optional("bought"))
            }
            .pickerStyle(.menu)
            Toggle("Warranty ends soon", isOn: $query.warrantySoon)
            Picker("Show", selection: $query.archived) {
                Text("Still here").tag(String?.none)
                Text("Archived").tag(Optional("only"))
                Text("All, archived too").tag(Optional("also"))
            }
            .pickerStyle(.menu)
            if narrowed {
                Button("Show all", role: .destructive) { query = API.Query() }
            }
        } label: {
            Image(systemName: narrowed ? "line.3.horizontal.decrease.circle.fill" : "line.3.horizontal.decrease.circle")
        }
        .accessibilityLabel("Filter")
    }

    private func load() async {
        guard let api = model.api else { return }
        do {
            things = try await api.things(asked)
            failure = nil
        } catch {
            if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
        }
        loaded = true
    }
}

struct ThingRow: View {
    @EnvironmentObject private var model: AppModel
    let thing: Thing
    var showPlace = true

    var body: some View {
        HStack(spacing: 12) {
            PhotoView(path: thing.photo, small: true, symbol: "shippingbox")
                .frame(width: 52, height: 52)
                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 4) {
                    Text(thing.name).font(.headline).lineLimit(1)
                    if thing.quantity > 1 { Text("×\(thing.quantity)").font(.subheadline).foregroundStyle(.secondary) }
                }
                let line = [showPlace ? thing.location?.path : nil, thing.maker].compactMap { $0 }.joined(separator: " · ")
                if !line.isEmpty { Text(line).font(.subheadline).foregroundStyle(.secondary).lineLimit(1) }
                if thing.archived {
                    SwiftUI.Label("Archived", systemImage: "archivebox").font(.footnote).foregroundStyle(.secondary)
                } else if let w = thing.warranty, w.state == "soon" {
                    Text(w.text).font(.footnote.weight(.semibold)).foregroundStyle(w.color)
                } else if !thing.labels.isEmpty {
                    LabelChips(labels: thing.labels).font(.caption)
                }
            }
            Spacer(minLength: 0)
            if !thing.people.isEmpty {
                HStack(spacing: -6) { ForEach(thing.people.prefix(3)) { PersonBadge(person: $0, size: 22) } }
            }
        }
        .padding(.vertical, 2)
    }
}

/// A thing's labels, in their colours.
struct LabelChips: View {
    let labels: [ThingLabel]

    var body: some View {
        HStack(spacing: 4) {
            ForEach(labels.prefix(4)) { l in
                Text(l.name)
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(Capsule().fill((Color(hex: l.color) ?? .gray).opacity(0.2)))
                    .foregroundStyle(Color(hex: l.color) ?? .secondary)
                    .lineLimit(1)
            }
        }
    }
}

/// The places as a tree (House / Kitchen), each with how many things are in it; tap one for what is there.
struct PlacesTab: View {
    @EnvironmentObject private var model: AppModel
    @State private var path = NavigationPath()
    @State private var adding = false

    var body: some View {
        NavigationStack(path: $path) {
            List {
                if model.places.isEmpty {
                    ContentUnavailableView("No places yet", systemImage: "house",
                                           description: Text(model.mayAdd ? "Add the house, its rooms, the garage with +." : "Nothing yet."))
                }
                ForEach(model.places) { p in
                    NavigationLink(value: p) {
                        HStack {
                            Text(p.name).padding(.leading, CGFloat(p.depth ?? 0) * 18)
                            Spacer()
                            if let n = p.count, n > 0 { Text("\(n)").foregroundStyle(.secondary).monospacedDigit() }
                        }
                    }
                }
                if let s = model.summary, s.counts.warrantySoon > 0 {
                    Section {
                        NavigationLink(value: WarrantySoon()) {
                            SwiftUI.Label("Warranty ends soon (\(s.counts.warrantySoon))", systemImage: "checkmark.shield")
                        }
                    }
                }
            }
            .navigationTitle("Places")
            .refreshable { await model.refresh() }
            .navigationDestination(for: Place.self) { p in
                ThingList(title: p.name, base: API.Query(location: p.id), path: $path)
            }
            .navigationDestination(for: WarrantySoon.self) { _ in
                ThingList(title: "Warranty ends soon", base: API.Query(warrantySoon: true), path: $path)
            }
            .navigationDestination(for: ThingRef.self) { ThingView(id: $0.id) }
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { SettingsButton() }
                if model.mayAdd {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { adding = true } label: { Image(systemName: "plus") }.accessibilityLabel("New place")
                    }
                }
            }
            .sheet(isPresented: $adding) { PlaceEditor { _ in model.changed() } }
        }
    }
}

struct WarrantySoon: Hashable {}

/// A new place, at the top or inside another one.
struct PlaceEditor: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    var parent: Int?
    let onSaved: (Place) -> Void

    @State private var name = ""
    @State private var inside: Int?
    @State private var working = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            Form {
                TextField("Name (Kitchen, Garage)", text: $name)
                Picker("Inside", selection: $inside) {
                    Text("Nothing: a place of its own").tag(Int?.none)
                    ForEach(model.places) { p in Text(p.path).tag(Optional(p.id)) }
                }
                if let failure { Text(failure).foregroundStyle(.red).font(.callout) }
            }
            .navigationTitle("New place")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Add") { save() }.disabled(working || name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
            .onAppear { inside = parent }
        }
    }

    private func save() {
        guard let api = model.api else { return }
        working = true
        Task {
            defer { working = false }
            do {
                let p = try await api.addPlace(name: name.trimmingCharacters(in: .whitespaces), parent: inside)
                await model.refresh()
                onSaved(p)
                dismiss()
            } catch {
                if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
            }
        }
    }
}

/// Every upkeep of the things still here, the soonest first: tap Done when it is done.
struct UpkeepTab: View {
    @EnvironmentObject private var model: AppModel
    @State private var path = NavigationPath()
    @State private var items: [Upkeep] = []
    @State private var loaded = false
    @State private var failure: String?
    @State private var doing: Upkeep?

    private var late: [Upkeep] { items.filter { $0.daysLeft < 0 } }
    private var soon: [Upkeep] { items.filter { (0...30).contains($0.daysLeft) } }
    private var later: [Upkeep] { items.filter { $0.daysLeft > 30 } }

    var body: some View {
        NavigationStack(path: $path) {
            List {
                if let failure, items.isEmpty {
                    ContentUnavailableView("Couldn't load the upkeep", systemImage: "wifi.exclamationmark", description: Text(failure))
                } else if loaded, items.isEmpty {
                    ContentUnavailableView("No upkeep", systemImage: "wrench.and.screwdriver",
                                           description: Text("What a thing needs every so often (the filter, every 3 months) is added on the thing."))
                }
                section("Late", late)
                section("Within a month", soon)
                section("Later", later)
            }
            .navigationTitle("Upkeep")
            .refreshable { await load() }
            .navigationDestination(for: ThingRef.self) { ThingView(id: $0.id) }
            .toolbar { ToolbarItem(placement: .topBarLeading) { SettingsButton() } }
            .sheet(item: $doing) { k in
                DoneSheet(upkeep: k) { _ in
                    model.changed()
                }
            }
            .task { await load() }
            .onChange(of: model.changes) { _, _ in Task { await load() } }
        }
    }

    @ViewBuilder
    private func section(_ title: String, _ list: [Upkeep]) -> some View {
        if !list.isEmpty {
            Section(title) {
                ForEach(list) { k in
                    HStack(spacing: 12) {
                        NavigationLink(value: ThingRef(id: k.itemId)) {
                            HStack(spacing: 12) {
                                PhotoView(path: k.item?.photo, small: true, symbol: "wrench.and.screwdriver")
                                    .frame(width: 44, height: 44)
                                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(k.title).font(.headline).lineLimit(1)
                                    Text([k.item?.name, k.every].compactMap { $0 }.joined(separator: " · "))
                                        .font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                                    Text(k.dueText).font(.footnote.weight(k.daysLeft <= 7 ? .semibold : .regular)).foregroundStyle(k.dueColor)
                                }
                            }
                        }
                        if model.mayAdd {
                            Button("Done") { doing = k }.buttonStyle(.bordered)
                        }
                    }
                }
            }
        }
    }

    private func load() async {
        guard let api = model.api else { return }
        do {
            items = try await api.upkeep()
            failure = nil
        } catch {
            if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
        }
        loaded = true
    }
}
