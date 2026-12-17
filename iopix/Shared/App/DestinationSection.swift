import SwiftUI

/// Settings › Folder in iopix: where uploads go.
struct DestinationSection: View {
    @EnvironmentObject private var queue: UploadQueue
    @State private var dest = Destination.current
    @State private var layouts: [ServerLayout] = []
    @State private var patterns: Bool?

    var body: some View {
        Section {
            // which library: the family's for those who may add to it, or their own; their own for everybody else
            if let a = queue.account, a.ownLibrary {
                if a.familyWrite {
                    Picker("Library", selection: Binding(get: { dest.own ?? false }, set: { dest.own = $0 })) {
                        Text("The family's").tag(false)
                        Text("My own").tag(true)
                    }
                } else {
                    LabeledContent("Library") { Text("My own").foregroundStyle(.secondary) }
                }
            }
            Picker("Put photos in", selection: $dest.kind) {
                Text("Folders by date").tag(Destination.Kind.layout)
                Text("Folders named my way").tag(Destination.Kind.pattern)
                Text("One folder").tag(Destination.Kind.folder)
            }
            switch dest.kind {
            case .layout:
                Picker("Layout", selection: $dest.layout) {
                    if layouts.isEmpty { Text("2026/202610").tag(dest.layout) }
                    else if !layouts.contains(where: { $0.key == dest.layout }) { Text(dest.layout).tag(dest.layout) }  // a layout this server no longer offers
                    ForEach(layouts) { Text($0.example).tag($0.key) }
                }
            case .pattern:
                TextField("Folder pattern", text: $dest.pattern, prompt: Text("{yyyy}/{yyyy}{mm}"))
                    #if os(iOS)
                    .textInputAutocapitalization(.never).autocorrectionDisabled()
                    #endif
                Text("{yyyy}, {mm} and {dd} stand for the year, month and day the photo was taken. Use / for a folder inside another.")
                    .font(.caption).foregroundStyle(.secondary)
            case .folder:
                TextField("Folder", text: $dest.folder, prompt: Text("Upload"))
                    #if os(iOS)
                    .autocorrectionDisabled()
                    #endif
            }
            LabeledContent("A photo taken today goes to") {
                Text(dest.example(layouts: layouts).isEmpty ? "—" : dest.example(layouts: layouts)).foregroundStyle(.secondary)
            }
            if dest.needsPatterns && patterns == false {
                Text("Your ioPix server needs an update before it can do this. Until then photos wait in the queue.")
                    .font(.caption).foregroundStyle(.orange)
            }
        } header: {
            Text("Folder in ioPix")
        } footer: {
            Text(ownNote + "Folders that don't exist yet are created in ioPix.").font(.caption).foregroundStyle(.secondary)
        }
        .task { await loadLayouts() }
        .onChange(of: dest) { _, d in
            Destination.current = d
            queue.kick()
        }
    }

    /// What the footer says first when the photos go to the person's own library.
    private var ownNote: String {
        guard let a = queue.account, a.ownLibrary, !a.familyWrite || dest.own == true else { return "" }
        return "Photos in your own library are yours alone; you can give any of them to the family's library later. "
    }

    private func loadLayouts() async {
        guard let r = try? await IopixClient.shared.layouts() else { return }
        layouts = r.layouts
        patterns = r.patterns
    }
}
