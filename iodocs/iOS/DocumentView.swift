import PhotosUI
import QuickLook
import SwiftUI
import UniformTypeIdentifiers

/// One document: its scans, whose it is, its number (shown on demand), its dates and reminder, its own fields.
struct DocumentView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State var id: Int
    /// What reading its scans gave, when it was just added from them.
    @State var justRead: ReadSummary?

    @State private var document: Document?
    @State private var failure: String?
    @State private var showNumber = false
    @State private var editing = false
    @State private var renewing = false
    @State private var askingDelete = false
    @State private var preview: URL?
    @State private var busy = false
    @State private var scanning = false
    @State private var takingPhoto = false
    @State private var pickingPhoto = false
    @State private var picked: [PhotosPickerItem] = []
    @State private var pickingFile = false

    private var writable: Bool { document?.writable ?? false }

    var body: some View {
        Group {
            if let d = document {
                content(d)
            } else if let failure {
                ContentUnavailableView("Couldn't load the document", systemImage: "wifi.exclamationmark", description: Text(failure))
            } else {
                ProgressView()
            }
        }
        .navigationTitle(document?.title ?? "")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let d = document, d.writable {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button("Edit") { editing = true }
                    Menu {
                        if !d.archived {
                            Button { renewing = true } label: { Label("Renew…", systemImage: "arrow.triangle.2.circlepath") }
                        }
                        Button { change(["archived": !d.archived]) } label: {
                            Label(d.archived ? "Take out of the archive" : "Archive", systemImage: "archivebox")
                        }
                        Button(role: .destructive) { askingDelete = true } label: { Label("Delete…", systemImage: "trash") }
                    } label: {
                        Image(systemName: "ellipsis.circle")
                    }
                    .accessibilityLabel("More")
                }
            }
        }
        .overlay { if busy { ProgressView().padding(20).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14)) } }
        .sheet(isPresented: $editing) {
            if let d = document {
                DocumentEditor(document: d) { changed in
                    document = changed
                    model.changed()
                }
            }
        }
        .sheet(isPresented: $renewing) {
            if let d = document {
                RenewSheet(document: d) { new in
                    model.changed()
                    justRead = nil
                    showNumber = false
                    document = new
                    id = new.id
                }
            }
        }
        .confirmationDialog("Delete this document?", isPresented: $askingDelete, titleVisibility: .visible) {
            Button("Delete, with its files", role: .destructive) { delete() }
        } message: {
            Text("It cannot be undone. Archive an old one instead to keep it.")
        }
        .quickLookPreview($preview)
        .fullScreenCover(isPresented: $scanning) {
            DocumentScanner { pages in
                let jpegs = pages.compactMap { $0.jpeg() }
                Task { await addFiles(jpegs.map { ($0, "image/jpeg", "jpg") }) }
            }
            .ignoresSafeArea()
        }
        .fullScreenCover(isPresented: $takingPhoto) {
            CameraPicker { image in
                if let jpeg = image.jpeg() { Task { await addFiles([(jpeg, "image/jpeg", "jpg")]) } }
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
        .task(id: id) { await load() }
        .refreshable { await load() }
    }

    @ViewBuilder
    private func content(_ d: Document) -> some View {
        List {
            Section {
                VStack(spacing: 10) {
                    if let cover = d.cover {
                        PhotoView(path: cover, fit: true)
                            .frame(maxHeight: 240)
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            .onTapGesture { if let f = d.files?.first(where: { cover.hasSuffix("/\($0.id)") }) { open(f) } }
                    } else {
                        Image(systemName: Kind.symbol(model.kind(d.kind)?.icon)).font(.system(size: 44)).foregroundStyle(.tint)
                            .frame(height: 70)
                    }
                    Text(d.title).font(.title3.bold()).multilineTextAlignment(.center)
                    Text(d.kindLabel).font(.subheadline).foregroundStyle(.secondary)
                    if d.archived {
                        Label(d.renewedBy != nil ? "Archived: renewed" : "Archived", systemImage: "archivebox")
                            .font(.footnote).foregroundStyle(.secondary)
                    } else if let e = d.expiry {
                        Text(e.text).font(.callout.weight(.semibold)).foregroundStyle(e.state == "ok" ? Color.green : e.color)
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 6)
            }

            if let r = justRead, !(r.filled.isEmpty && r.differs.isEmpty && r.problems.isEmpty) {
                readSection(r, d)
            }

            Section {
                if let n = d.number, !n.isEmpty {
                    LabeledContent("Number") {
                        HStack(spacing: 10) {
                            Text(showNumber ? n : Document.masked(n)).monospaced().textSelection(.enabled)
                            Button(showNumber ? "Hide" : "Show") { showNumber.toggle() }.buttonStyle(.borderless)
                            Button { UIPasteboard.general.string = n } label: { Image(systemName: "doc.on.doc") }
                                .buttonStyle(.borderless).accessibilityLabel("Copy the number")
                        }
                    }
                }
                if let v = d.issuer, !v.isEmpty { LabeledContent("Issued by", value: v) }
                if let v = d.country, !v.isEmpty { LabeledContent("Country", value: v) }
                if let v = d.issuedOn { LabeledContent("Issued", value: Day.long(v)) }
                if let v = d.expiresOn { LabeledContent("Expires", value: Day.long(v)) }
                if d.expiresOn != nil { LabeledContent("Reminder", value: reminder(d)) }
                ForEach(Array(d.fields.enumerated()), id: \.offset) { _, f in
                    LabeledContent(f.name) { Text(f.value).textSelection(.enabled) }
                }
            }

            Section {
                if d.people.isEmpty {
                    Label("The household’s own", systemImage: "house")
                } else {
                    ForEach(d.people) { p in
                        HStack(spacing: 10) { PersonBadge(person: p); Text(p.displayName) }
                    }
                }
                LabeledContent("Who sees it", value: d.visibilityText)
            } header: {
                Text("Whose")
            }

            if let notes = d.notes, !notes.isEmpty {
                Section("Notes") { Text(notes).textSelection(.enabled) }
            }

            Section {
                ForEach(d.files ?? []) { f in fileRow(f, d) }
                if d.writable {
                    Menu {
                        if DocumentScanner.available {
                            Button { scanning = true } label: { Label("Scan", systemImage: "doc.viewfinder") }
                        } else if CameraPicker.available {
                            Button { takingPhoto = true } label: { Label("Take a photo", systemImage: "camera") }
                        }
                        Button { pickingPhoto = true } label: { Label("Choose photos", systemImage: "photo.on.rectangle") }
                        Button { pickingFile = true } label: { Label("Choose a file", systemImage: "folder") }
                    } label: {
                        Label("Add a scan or a file", systemImage: "plus")
                    }
                }
            } header: {
                Text("Scans and files")
            } footer: {
                if d.writable { Text("A scan is read on the server and fills in what the document does not say yet.") }
            }

            if d.renewedBy != nil || !(d.renews ?? []).isEmpty {
                Section("Renewals") {
                    if let newer = d.renewedBy {
                        NavigationLink(value: Opened(id: newer)) { Label("The one that renewed it", systemImage: "arrow.up.forward") }
                    }
                    ForEach(d.renews ?? []) { r in
                        NavigationLink(value: Opened(id: r.id)) {
                            VStack(alignment: .leading) {
                                Text(r.title)
                                if let e = r.expiresOn { Text("Expired " + Day.long(e)).font(.footnote).foregroundStyle(.secondary) }
                            }
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func readSection(_ r: ReadSummary, _ d: Document) -> some View {
        Section {
            if !r.filled.isEmpty {
                Label("Filled in: " + ListFormatter.localizedString(byJoining: r.filled), systemImage: "text.viewfinder")
            }
            ForEach(r.differs) { x in
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(x.label).font(.subheadline.weight(.semibold))
                        Text("The scan says \(x.shown ?? x.value.text)").font(.footnote)
                        if let c = x.current { Text("Now \(c.text)").font(.footnote).foregroundStyle(.secondary) }
                    }
                    Spacer()
                    if d.writable {
                        Button("Use") {
                            change([x.field: x.value.text])
                            justRead?.differs.removeAll { $0.field == x.field }
                        }
                        .buttonStyle(.bordered)
                    }
                }
            }
            ForEach(r.problems, id: \.self) { p in
                Label(p, systemImage: "exclamationmark.triangle").font(.footnote).foregroundStyle(.orange)
            }
        } header: {
            Text("Read from the scan")
        } footer: {
            Text("Check what was read against the paper. Edit changes anything.")
        }
    }

    private func fileRow(_ f: DocFile, _ d: Document) -> some View {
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
                    Text(f.name).foregroundStyle(.primary).lineLimit(1)
                    Text(ByteCountFormatter.string(fromByteCount: Int64(f.size), countStyle: .file) + (f.read != nil ? " · read" : ""))
                        .font(.footnote).foregroundStyle(.secondary)
                }
            }
        }
        .contextMenu {
            if d.writable {
                if f.canRead {
                    Button { readAgain(f) } label: { Label("Read again", systemImage: "text.viewfinder") }
                }
                if f.isPicture, d.cover.map({ !$0.hasSuffix("/\(f.id)") }) ?? true {
                    Button { makeCover(f) } label: { Label("Put first", systemImage: "arrow.up.to.line") }
                }
                Button(role: .destructive) { removeFile(f) } label: { Label("Remove", systemImage: "trash") }
            }
        }
        .swipeActions {
            if d.writable { Button(role: .destructive) { removeFile(f) } label: { Label("Remove", systemImage: "trash") } }
        }
    }

    private func reminder(_ d: Document) -> String {
        let days = d.remindDays ?? d.remindDefault
        guard let days, days > 0 else { return "None" }
        let ahead = days % 30 == 0 && days >= 60 ? "\(days / 30) months" : "\(days) days"
        return ahead + " before" + (d.remindDays == nil ? " (the usual)" : "")
    }

    // MARK: asking the server

    private func load() async {
        guard let api = model.api else { return }
        do {
            document = try await api.document(id)
            failure = nil
        } catch {
            if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
        }
    }

    private func change(_ fields: [String: Any]) {
        guard let api = model.api else { return }
        Task {
            do {
                document = try await api.change(id, fields)
                model.changed()
            } catch {
                model.failed(error)
            }
        }
    }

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
        model.working = "Reading the scan…"
        defer { model.working = nil }
        var read = ReadSummary()
        for (data, mime, ext) in files {
            do {
                let a = try await api.addFile(id, data: data, mime: mime, ext: ext)
                read.filled += (a.filled ?? []).filter { !read.filled.contains($0) }
                read.differs += (a.differs ?? []).filter { x in !read.differs.contains { $0.field == x.field } }
                if let e = a.error { read.problems.append(e) }
            } catch {
                if case APIError.signedOut = error { model.failed(error); return }
                read.problems.append(error.localizedDescription)
            }
        }
        justRead = read
        await load()
        model.changed()
    }

    private func readAgain(_ f: DocFile) {
        guard let api = model.api else { return }
        Task {
            model.working = "Reading the scan…"
            defer { model.working = nil }
            do {
                let a = try await api.readFile(id, f.id)
                justRead = ReadSummary(filled: a.filled ?? [], differs: a.differs ?? [], problems: a.error.map { [$0] } ?? [])
                if justRead?.filled.isEmpty == true, justRead?.differs.isEmpty == true, justRead?.problems.isEmpty == true {
                    justRead?.problems = ["Nothing new was read off it."]
                }
                await load()
                model.changed()
            } catch {
                model.failed(error)
            }
        }
    }

    private func makeCover(_ f: DocFile) {
        guard let api = model.api else { return }
        Task {
            do {
                try await api.makeFirst(id, f.id)
                await load()
                model.changed()
            } catch {
                model.failed(error)
            }
        }
    }

    private func removeFile(_ f: DocFile) {
        guard let api = model.api else { return }
        Task {
            do {
                try await api.deleteFile(id, f.id)
                await load()
                model.changed()
            } catch {
                model.failed(error)
            }
        }
    }

    /// The file, fetched and shown with Quick Look; it is removed from the device when the app next starts.
    private func open(_ f: DocFile) {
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

extension Document {
    /// "•••• 4567", as on the web: someone may be looking over a shoulder.
    static func masked(_ n: String) -> String { n.count > 4 ? "•••• " + n.suffix(4) : "••••" }
}

/// The new one in place of this one (a new passport): its number and dates, or left empty to scan it next. This one
/// is archived and linked to it; the kind, title, issuer, people, who sees it and the reminder carry over.
struct RenewSheet: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let document: Document
    let onRenewed: (Document) -> Void

    @State private var number = ""
    @State private var issued: Date?
    @State private var expires: Date?
    @State private var working = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    FieldRow(title: "Number", text: $number).textInputAutocapitalization(.characters).autocorrectionDisabled()
                    OptionalDate(title: "Issued", date: $issued)
                    OptionalDate(title: "Expires", date: $expires)
                } footer: {
                    Text("Or leave them empty and scan the new one: what is read off it fills them in. “\(document.title)” is archived and linked to the new one.")
                }
                if let failure { Section { Text(failure).foregroundStyle(.red).font(.callout) } }
            }
            .navigationTitle("Renew")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Renew") { renew() }.disabled(working) }
            }
        }
    }

    private func renew() {
        guard let api = model.api else { return }
        var fields: [String: Any] = [:]
        let n = number.trimmingCharacters(in: .whitespaces)
        if !n.isEmpty { fields["number"] = n }
        if let issued { fields["issuedOn"] = Day.string(issued) }
        if let expires { fields["expiresOn"] = Day.string(expires) }
        working = true
        Task {
            defer { working = false }
            do {
                onRenewed(try await api.renew(document.id, fields))
                dismiss()
            } catch {
                if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
            }
        }
    }
}

/// A day that may be none: "None" until a day is picked, with a way back to none.
struct OptionalDate: View {
    let title: String
    @Binding var date: Date?

    var body: some View {
        if let d = date {
            HStack {
                DatePicker(title, selection: Binding(get: { d }, set: { date = $0 }), displayedComponents: .date)
                Button { date = nil } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("No day")
            }
        } else {
            Button { date = Date() } label: {
                LabeledContent(title) { Text("None").foregroundStyle(.secondary) }
            }
            .foregroundStyle(.primary)
        }
    }
}
