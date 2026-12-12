import Foundation

/// The one sign-in of the ioSuite apps (shared/DeviceSignIn). ioDocs' folder on a suite address is /docs; at a
/// hostname of its own (no folder) the sign-in is checked to have reached ioDocs (GET api/auth/me with the new app
/// password). Nothing of the papers is kept on the device: every screen asks the server.
extension DeviceApp {
    static let iodocs = DeviceApp(name: "ioDocs", folder: "docs", keychainService: "net.iothing.iodocs",
                                   accessGroup: nil, defaults: .standard, verifyPlain: { base, password in
        var r = URLRequest(url: base.appendingPathComponent("api/auth/me"), timeoutInterval: 10)
        r.setValue("Bearer " + password, forHTTPHeaderField: "Authorization")
        r.setValue("application/json", forHTTPHeaderField: "Accept")
        guard let (data, resp) = try? await DeviceSignIn.session.data(for: r), (resp as? HTTPURLResponse)?.statusCode == 200,
              let j = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return false }
        return j["app"] as? String == "iodocs"
    })
}

enum Account {
    static var store: DeviceCredentialStore { DeviceCredentialStore(app: .iodocs) }
    static func load() -> DeviceCredential? { store.load() }
    /// Forgets the app password; the address and name stay, for the sign-in screen.
    static func clear() { store.forgetPassword() }
}
