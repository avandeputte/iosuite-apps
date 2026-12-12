import PhotosUI
import QuickLook
import SwiftUI
import UniformTypeIdentifiers

/// One thing: its photos, where it is, whose it is, what it is, when and where it was bought, its warranty, its files,
/// its upkeep and its maintenance log.
struct ThingView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let id: Int

    @State private var thing: Thing?
    @State private var failure: String?
    @State private var editing = false
    @State private var askingDelete = false
    @State private var preview: URL?
    @State private var busy = false
    @State private var fileKind = "photo"
    @State private var takingPhoto = false
    @State private var scanning = false
    @State private var pickingPhoto = false
    @State private var picked: [PhotosPickerItem] = []
    @State private var pickingFile = false
    @State private var addingUpkeep = false
    @State private var editingUpkeep: Upkeep?
    @State private var doing: Upkeep?
    @State private var logging = false

    var body: some View {
        Group {
            if let t = thing {
                content(t)
            } else if let failure {
                ContentUnavailableView("Couldn't load the thing", systemImage: "wifi.exclamationmark", description: Text(failure))
            } else {
                ProgressView()
            }
        }
        .navigationTitle(thing?.name ?? "")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let t = thing, t.writable {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button("Edit") { editing = true }
                    Menu {
                        Button { change(["archived": !t.archived]) } label: {
                            SwiftUI.Label(t.archived ? "Take out of the archive" : "Archive: sold or gone", systemImage: "archivebox")
                        }
                        Button(role: .destructive) { askingDelete = true } label: { SwiftUI.Label("Delete…", systemImage: "trash") }
                    } label: {
                        Image(systemName: "ellipsis.circle")
                    }
                    .accessibilityLabel("More")
                }
            }
        }
        .overlay { if busy { ProgressView().padding(20).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14)) } }
        .sheet(isPresented: $editing) {
            if let t = thing {
                ThingEditor(thing: t) { changed in
                    thing = changed
                    model.changed()
                    Task { await load() }
                }
            }
        }
        .sheet(isPresented: $addingUpkeep) {
            UpkeepEditor(item: id, upkeep: nil) { _ in Task { await load(); model.changed() } }
        }
        .sheet(item: $editingUpkeep) { k in
            UpkeepEditor(item: id, upkeep: k) { _ in Task { await load(); model.changed() } }
        }
        .sheet(item: $doing) { k in
            DoneSheet(upkeep: k) { _ in Task { await load(); model.changed() } }
        }
        .sheet(isPresented: $logging) {
            LogEditor(item: id) { Task { await load() } }
        }
        .confirmationDialog("Delete this thing?", isPresented: $askingDelete, titleVisibility: .visible) {
            Button("Delete, with its files and log", role: .destructive) { delete() }
        } message: {
            Text("It cannot be undone. Archive a thing that is sold or thrown away instead, to keep its story.")
        }
        .quickLookPreview($preview)
        .fullScreenCover(isPresented: $takingPhoto) {
            CameraPicker { image in
                if let jpeg = image.jpeg(side: 2400, quality: 0.85) { Task { await addFiles([(jpeg, "image/jpeg", "jpg")]) } }
            }
            .ignoresSafeArea()
        }
        .fullScreenCover(isPresented: $scanning) {
            DocumentScanner { pages in
                let jpegs = pages.compactMap { $0.jpeg() }
                Task { await addFiles(jpegs.map { ($0, "image/jpeg", "jpg") }) }
            }
            .ignoresSafeArea()
        }
        .photosPicker(isPresented: $pickingPhoto, selection: $picked, maxSelectionCount: 10, matching: .images)
        .onChange(of: picked) { _, items in
            guard !items.isEmpty else { return }
            picked = []
            Task {
                var got: [(Data, String, String)] = []
                for item in items {
                    if let data = try? await item.loadTransferable(type: Data.self), let image = UIImage(data: data),
                       let jpeg = image.jpeg(side: 2400, quality: 0.85) {
                        got.append((jpeg, "image/jpeg", "jpg"))
                    }
                }
                await addFiles(got)
            }
        }
        .fileImporter(isPresented: $pickingFile, allowedContentTypes: [.pdf, .image, .data]) { result in
            guard case .success(let url) = result else { return }
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            guard let data = try? Data(contentsOf: url) else { return }
            let mime = UTType(filenameExtension: url.pathExtension)?.preferredMIMEType ?? "application/octet-stream"
            Task { await addFiles([(data, mime, url.pathExtension)]) }
        }
        .task { await load() }
        .refreshable { await load() }
    }

    @ViewBuilder
    private func content(_ t: Thing) -> some View {
        let photos = (t.files ?? []).filter { $0.kind == "photo" && $0.thumb }
        let others = (t.files ?? []).filter { !($0.kind == "photo" && $0.thumb) }
        List {
            Section {
                VStack(spacing: 8) {
                    if !photos.isEmpty {
                        TabView {
                            ForEach(photos) { f in
                                PhotoView(path: f.url, fit: true).onTapGesture { open(f) }
                            }
                        }
                        .tabViewStyle(.page(indexDisplayMode: photos.count > 1 ? .automatic : .never))
                        .frame(height: 260)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                    Text(t.quantity > 1 ? "\(t.name) ×\(t.quantity)" : t.name).font(.title3.bold()).multilineTextAlignment(.center)
                    if let m = t.maker { Text(m).font(.subheadline).foregroundStyle(.secondary) }
                    if t.archived { SwiftUI.Label("Archived", systemImage: "archivebox").font(.footnote).foregroundStyle(.secondary) }
                    if !t.labels.isEmpty { LabelChips(labels: t.labels).font(.footnote) }
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 4)
            }

            Section {
                if let p = t.location {
                    LabeledContent("Where") { Text(p.path) }
                }
                if !t.people.isEmpty {
                    LabeledContent("Whose") {
                        HStack(spacing: 6) {
                            ForEach(t.people) { PersonBadge(person: $0, size: 24) }
                            Text(ListFormatter.localizedString(byJoining: t.people.map(\.first)))
                        }
                    }
                }
                if let d = t.description, !d.isEmpty { Text(d).textSelection(.enabled) }
            }

            if hasDetails(t) {
                Section("Details") {
                    if let v = t.manufacturer, !v.isEmpty { LabeledContent("Made by", value: v) }
                    if let v = t.modelNumber, !v.isEmpty { copyable("Model", v) }
                    if let v = t.serialNumber, !v.isEmpty { copyable("Serial number", v) }
                    if let v = t.assetId, !v.isEmpty { LabeledContent("Asset id", value: v) }
                    if let v = t.url, !v.isEmpty, let u = URL(string: v) { Link(destination: u) { LabeledContent("Web page", value: u.host ?? v) } }
                    ForEach(Array((t.fields ?? []).enumerated()), id: \.offset) { _, f in
                        LabeledContent(f.name) { Text(f.value).textSelection(.enabled) }
                    }
                }
            }

            if t.purchaseDate != nil || t.purchasePrice != nil || t.purchaseFrom != nil || t.warranty != nil || t.insured {
                Section("Bought") {
                    if let d = t.purchaseDate { LabeledContent("On", value: Day.long(d)) }
                    if let p = t.purchasePrice { LabeledContent(t.quantity > 1 ? "Price, each" : "Price", value: Money.text(p, model.currency)) }
                    if let f = t.purchaseFrom, !f.isEmpty { LabeledContent("From", value: f) }
                    if let w = t.warranty {
                        LabeledContent("Warranty") {
                            VStack(alignment: .trailing) {
                                Text(w.text).foregroundStyle(w.color)
                                if let e = t.warrantyExpires, w.state != "lifetime" { Text(Day.long(e)).font(.footnote).foregroundStyle(.secondary) }
                            }
                        }
                    }
                    if let d = t.warrantyDetails, !d.isEmpty { Text(d).font(.callout).foregroundStyle(.secondary) }
                    if t.insured { SwiftUI.Label("Insured", systemImage: "checkmark.shield") }
                }
            }

            if t.soldDate != nil || t.soldPrice != nil || (t.soldTo ?? "").isEmpty == false {
                Section("Sold") {
                    if let d = t.soldDate { LabeledContent("On", value: Day.long(d)) }
                    if let p = t.soldPrice { LabeledContent("For", value: Money.text(p, model.currency)) }
                    if let s = t.soldTo, !s.isEmpty { LabeledContent("To", value: s) }
                    if let n = t.soldNotes, !n.isEmpty { Text(n).font(.callout) }
                }
            }

            if let n = t.notes, !n.isEmpty {
                Section("Notes") { Text(n).textSelection(.enabled) }
            }

            Section {
                ForEach(others) { f in fileRow(f, t) }
                ForEach(photos) { f in fileRow(f, t) }
                if t.writable { addFileMenu }
            } header: {
                Text("Photos and files")
            }

            Section {
                ForEach(t.upkeep ?? []) { k in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(k.title)
                            Text(k.every.prefix(1).uppercased() + k.every.dropFirst() + " · " + k.dueText)
                                .font(.footnote).foregroundStyle(k.dueColor)
                        }
                        Spacer()
                        if t.canLog ?? false { Button("Done") { doing = k }.buttonStyle(.bordered) }
                    }
                    .contentShape(Rectangle())
                    .onTapGesture { if t.canLog ?? false { editingUpkeep = k } }
                    .swipeActions {
                        if t.canLog ?? false {
                            Button(role: .destructive) { removeUpkeep(k) } label: { SwiftUI.Label("Remove", systemImage: "trash") }
                        }
                    }
                }
                if t.canLog ?? false {
                    Button { addingUpkeep = true } label: { SwiftUI.Label("Add upkeep", systemImage: "plus") }
                }
            } header: {
                Text("Upkeep")
            } footer: {
                if (t.upkeep ?? []).isEmpty, t.canLog ?? false { Text("What it needs every so often: the filter every 3 months, a service every year.") }
            }

            Section {
                ForEach(t.maintenance ?? []) { e in
                    VStack(alignment: .leading, spacing: 2) {
                        HStack {
                            Text(e.title)
                            Spacer()
                            if let c = e.cost { Text(Money.text(c, model.currency)).monospacedDigit().foregroundStyle(.secondary) }
                        }
                        Text([Day.label(e.date), e.doneBy].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · "))
                            .font(.footnote).foregroundStyle(.secondary)
                        if let n = e.notes, !n.isEmpty { Text(n).font(.footnote) }
                    }
                    .swipeActions {
                        if t.canLog ?? false {
                            Button(role: .destructive) { removeLog(e) } label: { SwiftUI.Label("Remove", systemImage: "trash") }
                        }
                    }
                }
                if t.canLog ?? false {
                    Button { logging = true } label: { SwiftUI.Label("Add to the log", systemImage: "plus") }
                }
            } header: {
                Text("Maintenance log")
            } footer: {
                if (t.maintenance ?? []).isEmpty, t.canLog ?? false { Text("A repair, a service, a part: what was done, when, by whom, and what it cost.") }
            }
        }
    }

    private func hasDetails(_ t: Thing) -> Bool {
        [t.manufacturer, t.modelNumber, t.serialNumber, t.assetId, t.url].contains { !($0 ?? "").isEmpty } || !(t.fields ?? []).isEmpty
    }

    private func copyable(_ title: String, _ value: String) -> some View {
        LabeledContent(title) {
            HStack(spacing: 8) {
                Text(value).monospaced().textSelection(.enabled)
                Button { UIPasteboard.general.string = value } label: { Image(systemName: "doc.on.doc") }
                    .buttonStyle(.borderless).accessibilityLabel("Copy")
            }
        }
    }

    private var addFileMenu: some View {
        Menu {
            Section("A photo of it") {
                if CameraPicker.available {
                    Button { fileKind = "photo"; takingPhoto = true } label: { SwiftUI.Label("Take a photo", systemImage: "camera") }
                }
                Button { fileKind = "photo"; pickingPhoto = true } label: { SwiftUI.Label("Choose photos", systemImage: "photo.on.rectangle") }
            }
            ForEach(ThingFile.kinds.filter { $0.key != "photo" }, id: \.key) { k in
                Menu(k.label) {
                    if DocumentScanner.available {
                        Button { fileKind = k.key; scanning = true } label: { SwiftUI.Label("Scan", systemImage: "doc.viewfinder") }
                    } else if CameraPicker.available {
                        Button { fileKind = k.key; takingPhoto = true } label: { SwiftUI.Label("Take a photo", systemImage: "camera") }
                    }
                    Button { fileKind = k.key; pickingPhoto = true } label: { SwiftUI.Label("Choose a photo", systemImage: "photo") }
                    Button { fileKind = k.key; pickingFile = true } label: { SwiftUI.Label("Choose a file", systemImage: "folder") }
                }
            }
        } label: {
            SwiftUI.Label("Add a photo or a file", systemImage: "plus")
        }
    }

    private func fileRow(_ f: ThingFile, _ t: Thing) -> some View {
        Button { open(f) } label: {
            HStack(spacing: 12) {
                if f.thumb {
                    PhotoView(path: f.url, small: true, symbol: f.symbol)
                        .frame(width: 44, height: 44)
                        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
                } else {
                    Image(systemName: f.symbol).font(.title2).frame(width: 44, height: 44)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(ThingFile.label(f.kind)).foregroundStyle(.primary)
                    Text(f.name + " · " + ByteCountFormatter.string(fromByteCount: Int64(f.size), countStyle: .file))
                        .font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                }
            }
        }
        .contextMenu {
            if t.writable {
                if f.kind == "photo", t.photo.map({ !$0.hasSuffix("/\(f.id)") }) ?? true {
                    Button { makeFirst(f) } label: { SwiftUI.Label("Show it first", systemImage: "arrow.up.to.line") }
                }
                Button(role: .destructive) { removeFile(f) } label: { SwiftUI.Label("Remove", systemImage: "trash") }
            }
        }
        .swipeActions {
            if t.writable { Button(role: .destructive) { removeFile(f) } label: { SwiftUI.Label("Remove", systemImage: "trash") } }
        }
    }

    // MARK: asking the server

    private func load() async {
        guard let api = model.api else { return }
        do {
            thing = try await api.thing(id)
            failure = nil
        } catch {
            if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
        }
    }

    private func run(_ work: @escaping (API) async throws -> Void) {
        guard let api = model.api else { return }
        Task {
            do {
                try await work(api)
                await load()
                model.changed()
            } catch {
                model.failed(error)
            }
        }
    }

    private func change(_ fields: [String: Any]) { run { _ = try await $0.change(id, fields) } }
    private func makeFirst(_ f: ThingFile) { run { try await $0.makeFirst(id, f.id) } }
    private func removeFile(_ f: ThingFile) { run { try await $0.deleteFile(id, f.id) } }
    private func removeUpkeep(_ k: Upkeep) { run { try await $0.deleteUpkeep(k.id) } }
    private func removeLog(_ e: LogEntry) { run { try await $0.deleteLog(e.id) } }

    private func delete() {
        guard let api = model.api else { return }
        Task {
            do {
                try await api.delete(id)
                model.changed()
                dismiss()
            } catch {
                model.failed(error)
            }
        }
    }

    private func addFiles(_ files: [(Data, String, String)]) async {
        guard let api = model.api, !files.isEmpty else { return }
        model.working = files.count > 1 ? "Sending \(files.count) files…" : "Sending…"
        defer { model.working = nil }
        for (data, mime, ext) in files {
            do {
                _ = try await api.addFile(id, data: data, mime: mime, ext: ext, kind: fileKind)
            } catch {
                model.failed(error)
                break
            }
        }
        await load()
        model.changed()
    }

    /// The file, fetched and shown with Quick Look; it is removed from the device when the app next starts.
    private func open(_ f: ThingFile) {
        guard let api = model.api else { return }
        busy = true
        Task {
            defer { busy = false }
            do {
                preview = try OpenedFiles.write(try await api.file(f), id: f.id, name: f.name)
            } catch {
                model.failed(error)
            }
        }
    }
}
