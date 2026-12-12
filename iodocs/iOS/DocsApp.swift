import SwiftUI

@main
struct DocsApp: App {
    @StateObject private var model = AppModel()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                // nothing of the papers in the app switcher's picture
                .overlay { if phase != .active || model.locked { LockCover().environmentObject(model) } }
                .onChange(of: phase) { _, now in
                    switch now {
                    case .background: model.leftScreen()
                    case .active:
                        if model.locked { model.unlock() } else { Task { await model.refresh() } }
                    default: break
                    }
                }
        }
    }
}

/// What covers the papers while the app is not in front, and until the person unlocks it.
struct LockCover: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        ZStack {
            Rectangle().fill(.background).ignoresSafeArea()
            VStack(spacing: 16) {
                Image("Mark").resizable().frame(width: 84, height: 84)
                    .clipShape(RoundedRectangle(cornerRadius: 19, style: .continuous))
                Text("ioDocs").font(.title2.bold())
                if model.locked {
                    Button("Unlock") { model.unlock() }.buttonStyle(.borderedProminent)
                }
            }
        }
    }
}

struct RootView: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        Group {
            if model.credential == nil {
                SignInView()
            } else {
                TabView {
                    DocumentsTab(title: "Documents", base: API.Query())
                        .tabItem { Label("Documents", systemImage: "doc.on.doc") }
                    DocumentsTab(title: "To renew", base: API.Query(status: "expiring"))
                        .tabItem { Label("To renew", systemImage: "clock.badge.exclamationmark") }
                        .badge(model.summary?.toRenew ?? 0)
                    PeopleTab()
                        .tabItem { Label("People", systemImage: "person.2") }
                }
                .task(id: model.locked) { if !model.locked { await model.refresh() } }
            }
        }
        .overlay {
            if let working = model.working {
                ZStack {
                    Color.black.opacity(0.25).ignoresSafeArea()
                    VStack(spacing: 14) {
                        ProgressView().controlSize(.large)
                        Text(working).font(.headline)
                        Text("The server reads the text, a passport’s machine-readable lines and a license’s barcode.")
                            .font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
                    }
                    .padding(28)
                    .frame(maxWidth: 320)
                    .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                }
            }
        }
        .sheet(isPresented: $model.showSettings) { SettingsView().environmentObject(model) }
        .alert("Something went wrong", isPresented: Binding(get: { model.problem != nil }, set: { if !$0 { model.problem = nil } })) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(model.problem ?? "")
        }
    }
}

/// The sign-in of the ioSuite apps (shared/DeviceSignIn): the server's address for apps, the name and password,
/// and the code of two-step sign-in when the account has it. This device gets an app password of its own.
struct SignInView: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        NavigationStack {
            DeviceSignInForm(app: .iodocs) { answer in
                Task { await model.signedIn(answer.credential) }
            }
            .safeAreaInset(edge: .top) {
                HStack(spacing: 12) {
                    Image("Mark")
                        .resizable()
                        .frame(width: 44, height: 44)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    VStack(alignment: .leading) {
                        Text("ioDocs").font(.title2.bold())
                        Text("The family's passports, licenses and policies.")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                    Spacer()
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 10)
                .background(.bar)
            }
            .navigationTitle("Sign In")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

struct SettingsView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var asking = false

    private var version: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Toggle("Ask for Face ID or the passcode", isOn: $model.lockOn).disabled(!AppModel.canLock)
                } footer: {
                    Text(AppModel.canLock ? "Each time the app is opened. Nothing of your papers is kept on this device, and nothing shows in the app switcher."
                         : "This device has no passcode, so the app cannot ask for it.")
                }
                if let c = model.credential {
                    Section {
                        LabeledContent("Server", value: c.address.replacingOccurrences(of: "https://", with: ""))
                        LabeledContent("Signed in as", value: c.name)
                        Button("Sign out", role: .destructive) { asking = true }
                    } header: {
                        Text("Account")
                    } footer: {
                        Text("This device signs in with a password of its own. Signing out gives it back; you can also remove it in Settings › Account on the web. You see the documents you see on the web: the family's, your own, and those of the people you keep the papers of.")
                    }
                }
                Section {
                    LabeledContent("Version", value: version)
                } footer: {
                    Text("Links to the other apps, the reminder notifications and ioDocs' settings are on the web.")
                }
            }
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
            .confirmationDialog("Sign out of ioDocs?", isPresented: $asking, titleVisibility: .visible) {
                Button("Sign out", role: .destructive) {
                    dismiss()
                    model.signOut()
                }
            }
        }
    }
}

/// The settings button of every tab.
struct SettingsButton: View {
    @EnvironmentObject private var model: AppModel
    var body: some View {
        Button { model.showSettings = true } label: { Image(systemName: "gearshape") }
            .accessibilityLabel("Settings")
    }
}
