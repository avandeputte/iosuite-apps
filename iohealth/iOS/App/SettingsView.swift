import SwiftUI

/// This device's sign-in, and where the rest of the settings is.
struct SettingsView: View {
    @EnvironmentObject private var engine: SyncEngine
    @State private var connectionCheck: String?
    @State private var asking = false

    private var version: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
    }

    var body: some View {
        List {
            if let c = engine.credential {
                Section {
                    LabeledContent("Server", value: c.base.host() ?? c.base.absoluteString)
                    LabeledContent("Signed in as", value: c.name)
                    Button("Test connection") { Task { await testConnection() } }
                    if let connectionCheck {
                        Text(connectionCheck).font(.footnote).foregroundStyle(.secondary)
                    }
                    if let server = engine.server, server.isPlainRemote {
                        Text("This address is plain http outside your own network: this device's password would travel unencrypted. Use an https address.")
                            .font(.footnote).foregroundStyle(.red)
                    }
                    Button("Sign Out", role: .destructive) { asking = true }
                        .disabled(engine.isRunning)
                } header: {
                    Text("Account")
                } footer: {
                    Text("This device signs in with a password of its own. Signing out gives it back; you can also remove it in Settings › Account on the web.")
                }
            }
            Section {
                LabeledContent("Version", value: version)
            } footer: {
                Text("Units, the pages and metrics shown, the glucose range, goals and alerts are set in Settings on the web, and the app follows them.")
            }
        }
        .navigationTitle("Settings")
        .confirmationDialog("Sign out of ioHealth?", isPresented: $asking, titleVisibility: .visible) {
            Button("Sign Out", role: .destructive) { Task { await engine.signOut() } }
        }
    }

    private func testConnection() async {
        guard let server = engine.server else { return }
        connectionCheck = "Checking…"
        do {
            let version = try await SyncClient.check(server)
            connectionCheck = "Reached the server and signed in (schema version \(version))."
        } catch SyncError.unauthorized {
            connectionCheck = nil
            engine.lostSignIn()
        } catch {
            connectionCheck = "Couldn't reach \(server.baseURL.absoluteString): \(error.localizedDescription)"
        }
    }
}
