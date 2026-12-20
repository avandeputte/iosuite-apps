import SwiftUI

/// Settings › Backups: ioPix's data to download (its database, the library included, and the search index). The
/// suite's server (version, updates, MCP, log, restart) is the start page's Settings, not ioPix's.
struct AdminBackupsScreen: View {
    @ObservedObject var model: AdminModel
    @StateObject private var notice = AdminNotice()
    @State private var sharing: AdminSharedFile?
    @State private var downloading: String?

    private var appName: String { model.appName }

    var body: some View {
        Form {
            Section {
                Button(downloading != nil ? "Preparing…" : "\(appName) backup (zip)") { Task { await fetch("api/backup", "iopix-backup.zip", tag: "app") } }
            } footer: {
                Text("\(appName)’s database (the library, albums, the edit log and the analysis results) and its search index, as a zip. The photos and their sidecars are not in it: they are the photo folders themselves."
                     + " The server's version, updates and log are in the start page's Settings.")
            }
            .disabled(downloading != nil)
        }
        .navigationTitle("Backups")
        .sheet(item: $sharing, onDismiss: { if let f = sharing { try? FileManager.default.removeItem(at: f.url.deletingLastPathComponent()) } }) { ShareSheet(items: [$0.url]) }
        .adminNotice(notice)
    }

    /// The server makes the backup when asked with a POST (it writes a large dump), and sends it back.
    private func fetch(_ path: String, _ name: String, tag: String) async {
        downloading = tag
        defer { downloading = nil }
        do { sharing = AdminSharedFile(url: try await AdminAPI.download(path, fallbackName: name, method: "POST")) } catch { notice.fail(error) }
    }
}
