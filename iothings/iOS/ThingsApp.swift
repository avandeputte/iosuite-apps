import SwiftUI

@main
struct ThingsApp: App {
    @StateObject private var model = AppModel()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .onChange(of: phase) { _, now in
                    if now == .active { Task { await model.refresh() } }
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
                    ThingsTab()
                        .tabItem { Label("Things", systemImage: "shippingbox") }
                    PlacesTab()
                        .tabItem { Label("Places", systemImage: "house") }
                    UpkeepTab()
                        .tabItem { Label("Upkeep", systemImage: "wrench.and.screwdriver") }
                        .badge(model.summary?.counts.upkeepDue ?? 0)
                }
                .task { await model.refresh() }
            }
        }
        .overlay {
            if let working = model.working {
                ZStack {
                    Color.black.opacity(0.25).ignoresSafeArea()
                    VStack(spacing: 14) {
                        ProgressView().controlSize(.large)
                        Text(working).font(.headline)
                    }
                    .padding(28)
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
            DeviceSignInForm(app: .iothings) { answer in
                Task { await model.signedIn(answer.credential) }
            }
            .safeAreaInset(edge: .top) {
                HStack(spacing: 12) {
                    Image("Mark")
                        .resizable()
                        .frame(width: 44, height: 44)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    VStack(alignment: .leading) {
                        Text("ioThings").font(.title2.bold())
                        Text("Everything you own: where it is, its warranty, its upkeep.")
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
                if let s = model.summary {
                    Section {
                        LabeledContent("Things", value: "\(s.counts.items)")
                        if s.counts.archived > 0 { LabeledContent("Archived", value: "\(s.counts.archived)") }
                        if s.counts.worth > 0 { LabeledContent("What they cost", value: Money.text(s.counts.worth, s.currency)) }
                    } footer: {
                        Text("What they cost: the purchase prices of the things still here, times how many.")
                    }
                }
                if let c = model.credential {
                    Section {
                        LabeledContent("Server", value: c.address.replacingOccurrences(of: "https://", with: ""))
                        LabeledContent("Signed in as", value: c.name)
                        Button("Sign out", role: .destructive) { asking = true }
                    } header: {
                        Text("Account")
                    } footer: {
                        Text("This device signs in with a password of its own. Signing out gives it back; you can also remove it in Settings › Account on the web.")
                    }
                }
                Section {
                    LabeledContent("Version", value: version)
                } footer: {
                    Text("Labels, importing from Homebox, the CSV and PDF exports, upkeep as tasks in ioTask and ioThings' settings are on the web.")
                }
            }
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
            .confirmationDialog("Sign out of ioThings?", isPresented: $asking, titleVisibility: .visible) {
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
