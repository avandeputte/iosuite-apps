import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

/// A tab of documents: all of them (Documents), those to renew, or one person's.
struct DocumentsTab: View {
    let title: String
    let base: API.Query
    @State private var path = NavigationPath()

    var body: some View {
        NavigationStack(path: $path) {
            DocumentList(title: title, base: base, path: $path)
                .navigationDestination(for: Opened.self) { o in DocumentView(id: o.id, justRead: o.read) }
                .toolbar { ToolbarItem(placement: .topBarLeading) { SettingsButton() } }
        }
    }
}

/// A document to show, with what was read off its scans when it was just added from them.
struct Opened: Hashable {
    var id: Int
    var read: ReadSummary?
}

/// What reading the scans of a document just added gave: what was filled in, and what they say otherwise.
struct ReadSummary: Hashable {
    var filled: [String] = []
    var differs: [ReadAnswer.Differs] = []
    var problems: [String] = []
}

/// The documents of a query, searchable and narrowed by kind, person and sort; the button that adds one.
struct DocumentList: View {
    @EnvironmentObject private var model: AppModel
    let title: String
    let base: API.Query
    @Binding var path: NavigationPath

    @State private var query = API.Query()
    @State private var words = ""
    @State private var documents: [Document] = []
    @State private var loaded = false
    @State private var failure: String?

    private var asked: API.Query {
        var q = query
        q.q = words
        if base.status != nil, q.status == nil { q.status = base.status }
        if let p = base.person { q.person = p }
        return q
    }

    private var narrowed: Bool { query.kind != nil || query.person != nil || query.status != nil || query.sort != nil }

    var body: some View {
        List {
            if let failure, documents.isEmpty {
                ContentUnavailableView("Couldn't load the documents", systemImage: "wifi.exclamationmark", description: Text(failure))
            } else if loaded, documents.isEmpty {
                if !words.isEmpty {
                    ContentUnavailableView.search(text: words)
                } else if base.status == "expiring" {
                    ContentUnavailableView("Nothing to renew", systemImage: "checkmark.seal",
                                           description: Text("No document has expired or is within its reminder."))
                } else {
                    ContentUnavailableView("No documents", systemImage: "doc.on.doc",
                                           description: Text(narrowed ? "None of this kind." : model.mayAdd ? "Scan a passport, a license or a policy with +." : "Nothing you may see yet."))
                }
            }
            ForEach(documents) { d in
                NavigationLink(value: Opened(id: d.id)) { DocumentRow(document: d) }
            }
        }
        .listStyle(.plain)
        .navigationTitle(title)
        .searchable(text: $words, prompt: "Search documents")
        .refreshable { await load() }
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                filterMenu
                if model.mayAdd { AddDocumentButton(person: base.person ?? query.person, kind: query.kind) { path.append($0) } }
            }
        }
        .task(id: asked) {
            // typing: wait for a pause before asking
            if !words.isEmpty { try? await Task.sleep(for: .milliseconds(300)) }
            guard !Task.isCancelled else { return }
            await load()
        }
        .onChange(of: model.changes) { _, _ in Task { await load() } }
    }

    private var filterMenu: some View {
        Menu {
            Picker("Kind", selection: $query.kind) {
                Text("Every kind").tag(String?.none)
                ForEach(model.kinds.filter { (model.summary?.counts.kinds[$0.key] ?? 0) > 0 || $0.key == query.kind }) { k in
                    Label(k.plural, systemImage: k.symbol).tag(Optional(k.key))
                }
            }
            .pickerStyle(.menu)
            if base.person == nil, !model.family.isEmpty {
                Picker("Whose", selection: $query.person) {
                    Text("Everyone's").tag(Int?.none)
                    ForEach(model.family) { p in Text(p.displayName).tag(Optional(p.id)) }
                }
                .pickerStyle(.menu)
            }
            Picker("Sort", selection: $query.sort) {
                Text("Expires soonest").tag(String?.none)
                Text("Title").tag(Optional("title"))
                Text("Kind").tag(Optional("kind"))
                Text("Newest").tag(Optional("new"))
                Text("Changed lately").tag(Optional("updated"))
            }
            .pickerStyle(.menu)
            if base.status == nil {
                Picker("Show", selection: $query.status) {
                    Text("Current").tag(String?.none)
                    Text("Expired").tag(Optional("expired"))
                    Text("Archived").tag(Optional("archived"))
                    Text("All, archived too").tag(Optional("all"))
                }
                .pickerStyle(.menu)
            }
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
            documents = try await api.documents(asked)
            failure = nil
        } catch {
            if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
        }
        loaded = true
    }
}

struct DocumentRow: View {
    @EnvironmentObject private var model: AppModel
    let document: Document

    var body: some View {
        HStack(spacing: 12) {
            PhotoView(path: document.cover, small: true, symbol: Kind.symbol(model.kind(document.kind)?.icon))
                .frame(width: 52, height: 52)
                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            VStack(alignment: .leading, spacing: 3) {
                Text(document.title).font(.headline).lineLimit(1)
                Text([document.kindLabel, document.people.isEmpty ? nil : document.whose].compactMap { $0 }.joined(separator: " · "))
                    .font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                if document.archived {
                    Label("Archived", systemImage: "archivebox").font(.footnote).foregroundStyle(.secondary)
                } else if let e = document.expiry {
                    Text(e.text).font(.footnote.weight(e.state == "ok" ? .regular : .semibold)).foregroundStyle(e.color)
                }
            }
            Spacer(minLength: 0)
            if document.visibility == "private" {
                Image(systemName: "lock.fill").font(.footnote).foregroundStyle(.secondary).accessibilityLabel("Private")
            }
        }
        .padding(.vertical, 2)
    }
}

/// The family, each with how many documents are theirs: tap one for their documents.
struct PeopleTab: View {
    @EnvironmentObject private var model: AppModel
    @State private var path = NavigationPath()

    var body: some View {
        NavigationStack(path: $path) {
            List {
                if model.family.isEmpty {
                    ContentUnavailableView("No family yet", systemImage: "person.2",
                                           description: Text("A suite admin makes the family in Settings › People › Family on the web."))
                }
                ForEach(model.family) { p in
                    NavigationLink(value: p) {
                        HStack(spacing: 12) {
                            PersonBadge(person: p, size: 36)
                            Text(p.displayName)
                            Spacer()
                            Text("\(p.count ?? 0)").foregroundStyle(.secondary).monospacedDigit()
                        }
                    }
                }
            }
            .navigationTitle("People")
            .refreshable { await model.refresh() }
            .navigationDestination(for: Person.self) { p in
                DocumentList(title: p.first + "’s", base: API.Query(person: p.id), path: $path)
            }
            .navigationDestination(for: Opened.self) { o in DocumentView(id: o.id, justRead: o.read) }
            .toolbar { ToolbarItem(placement: .topBarLeading) { SettingsButton() } }
        }
    }
}

/// + : scan a document, take its picture, pick a photo or a file, or type it in. A scan is sent to the server, which
/// reads it (a passport's zone, a license's barcode, the text) and fills the document in.
struct AddDocumentButton: View {
    @EnvironmentObject private var model: AppModel
    var person: Int?
    var kind: String?
    let opened: (Opened) -> Void

    @State private var scanning = false
    @State private var takingPhoto = false
    @State private var pickingPhoto = false
    @State private var picked: [PhotosPickerItem] = []
    @State private var pickingFile = false
    @State private var typing = false
    @State private var busy = false

    var body: some View {
        Menu {
            if DocumentScanner.available {
                Button { scanning = true } label: { Label("Scan a document", systemImage: "doc.viewfinder") }
            } else if CameraPicker.available {
                Button { takingPhoto = true } label: { Label("Take a photo", systemImage: "camera") }
            }
            Button { pickingPhoto = true } label: { Label("Choose photos", systemImage: "photo.on.rectangle") }
            Button { pickingFile = true } label: { Label("Choose a file", systemImage: "folder") }
            Button { typing = true } label: { Label("Type it in", systemImage: "square.and.pencil") }
        } label: {
            Image(systemName: "plus")
        }
        .accessibilityLabel("Add a document")
        .disabled(busy)
        .fullScreenCover(isPresented: $scanning) {
            DocumentScanner { pages in
                let jpegs = pages.compactMap { $0.jpeg() }
                Task { await add(jpegs.map { ($0, "image/jpeg", "jpg") }) }
            }
            .ignoresSafeArea()
        }
        .fullScreenCover(isPresented: $takingPhoto) {
            CameraPicker { image in
                if let jpeg = image.jpeg() { Task { await add([(jpeg, "image/jpeg", "jpg")]) } }
            }
            .ignoresSafeArea()
        }
        .photosPicker(isPresented: $pickingPhoto, selection: $picked, maxSelectionCount: 6, matching: .images)
        .onChange(of: picked) { _, items in
            guard !items.isEmpty else { return }
            picked = []
            Task {
                var got: [(Data, String, String)] = []
                for item in items {
                    if let data = try? await item.loadTransferable(type: Data.self), let image = UIImage(data: data), let jpeg = image.jpeg() {
                        got.append((jpeg, "image/jpeg", "jpg"))
                    }
                }
                await add(got)
            }
        }
        .fileImporter(isPresented: $pickingFile, allowedContentTypes: [.pdf, .image]) { result in
            guard case .success(let url) = result else { return }
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            guard let data = try? Data(contentsOf: url) else { return }
            let mime = UTType(filenameExtension: url.pathExtension)?.preferredMIMEType ?? "application/octet-stream"
            Task { await add([(data, mime, url.pathExtension)]) }
        }
        .sheet(isPresented: $typing) {
            DocumentEditor(document: nil, person: person, kind: kind) { d in
                model.changed()
                opened(Opened(id: d.id))
            }
        }
    }

    /// A new document from these files: made, then each file sent and read; then it is opened.
    private func add(_ files: [(Data, String, String)]) async {
        guard let api = model.api, !files.isEmpty else { return }
        busy = true
        model.working = "Reading the scan…"
        defer { busy = false; model.working = nil }
        do {
            var fields: [String: Any] = ["title": "New document"]
            if let person { fields["people"] = [person] }
            if let kind { fields["kind"] = kind }
            let d = try await api.add(fields)
            var read = ReadSummary()
            for (data, mime, ext) in files {
                do {
                    let a = try await api.addFile(d.id, data: data, mime: mime, ext: ext)
                    read.filled += (a.filled ?? []).filter { !read.filled.contains($0) }
                    read.differs += (a.differs ?? []).filter { x in !read.differs.contains { $0.field == x.field } }
                    if let e = a.error { read.problems.append(e) }
                } catch {
                    read.problems.append(error.localizedDescription)
                }
            }
            model.changed()
            opened(Opened(id: d.id, read: read))
        } catch {
            model.failed(error)
        }
    }
}
