import SwiftUI

@main
struct IOHealthApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(SyncEngine.shared)
                .environmentObject(HealthModel.shared)
                .tint(Palette.brand)
        }
    }
}
