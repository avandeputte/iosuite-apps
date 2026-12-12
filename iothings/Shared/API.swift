import Foundation

enum APIError: LocalizedError {
    case signedOut
    case server(Int, String)
    case unreachable(String)

    var errorDescription: String? {
        switch self {
        case .signedOut: return "The server no longer accepts this device's sign-in. Sign in again."
        case .server(let code, let msg): return msg.isEmpty ? "The server answered with an error (\(code))." : msg
        case .unreachable(let msg): return msg
        }
    }
}

/// ioThings' API (`/api/…` below the app's base address), called with the app password the sign-in made for this
/// device (shared/DeviceSignIn) as a Bearer token. The address for devices serves the calls listed in the server's
/// iothings/app.json ("devices"): a call added here has to be added there. Everything is the household's: whoever has a
/// role in ioThings sees every thing; what they may change is the server's business.
struct API {
    var credential: DeviceCredential

    static let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 25
        c.timeoutIntervalForResource = 180
        c.httpCookieStorage = nil
        c.httpShouldSetCookies = false
        c.urlCache = nil
        return URLSession(configuration: c)
    }()

    func url(_ path: String) -> URL { DeviceSignIn.url(credential.base, path) }

    private static func message(_ data: Data) -> String {
        guard let j = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return "" }
        return j["detail"] as? String ?? j["error"] as? String ?? ""
    }

    func data(_ method: String, _ path: String, body: Data? = nil, type: String = "application/json",
              timeout: TimeInterval = 25) async throws -> Data {
        var req = URLRequest(url: url(path), timeoutInterval: timeout)
        req.httpMethod = method
        credential.authorize(&req)
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        if let body {
            req.httpBody = body
            req.setValue(type, forHTTPHeaderField: "Content-Type")
        }
        let data: Data, http: HTTPURLResponse
        do {
            let (d, resp) = try await API.session.data(for: req)
            guard let h = resp as? HTTPURLResponse else { throw APIError.unreachable("The server did not answer.") }
            data = d; http = h
        } catch let e as APIError {
            throw e
        } catch let e as URLError {
            throw APIError.unreachable(DeviceSignIn.explain(e, host: credential.base.host ?? "the server"))
        } catch {
            throw APIError.unreachable("Couldn't reach \(credential.base.host ?? "the server"): \(error.localizedDescription)")
        }
        switch http.statusCode {
        case 200..<300: return data
        case 401: throw APIError.signedOut
        case 404 where API.message(data).isEmpty:
            throw APIError.server(404, "The server does not know this. Is it up to date?")
        default: throw APIError.server(http.statusCode, API.message(data))
        }
    }

    static func decode<T: Decodable>(_ data: Data) throws -> T {
        do { return try JSONDecoder().decode(T.self, from: data) } catch {
            throw APIError.unreachable("The server's answer could not be read. Is it up to date?")
        }
    }

    func call<T: Decodable>(_ method: String, _ path: String, json: Any? = nil, timeout: TimeInterval = 25) async throws -> T {
        let body = try json.map { try JSONSerialization.data(withJSONObject: $0) }
        return try API.decode(try await data(method, path, body: body, timeout: timeout))
    }

    private static func q(_ s: String) -> String {
        var ok = CharacterSet.urlQueryAllowed
        ok.remove(charactersIn: "&+=?#")
        return s.addingPercentEncoding(withAllowedCharacters: ok) ?? ""
    }

    func summary() async throws -> Summary { try await call("GET", "api/summary") }

    // MARK: things

    /// Which things a list shows.
    struct Query: Hashable {
        var q = ""
        /// In this place or one inside it.
        var location: Int?
        var label: Int?
        var person: Int?
        /// nil: the ones still here; only (the archived ones) or also
        var archived: String?
        /// Those whose warranty ends within 30 days.
        var warrantySoon = false
        /// name (as nil), new, updated, warranty, price or bought
        var sort: String?
    }

    func things(_ query: Query) async throws -> [Thing] {
        var parts = ["limit=500"]
        let words = query.q.trimmingCharacters(in: .whitespaces)
        if !words.isEmpty { parts.append("q=" + API.q(words)) }
        if let l = query.location { parts.append("location=\(l)") }
        if let l = query.label { parts.append("label=\(l)") }
        if let p = query.person { parts.append("person=\(p)") }
        if let a = query.archived { parts.append("archived=" + a) }
        if query.warrantySoon { parts.append("warranty=soon") }
        if let s = query.sort { parts.append("sort=" + s) }
        let got: Items<Thing> = try await call("GET", "api/items?" + parts.joined(separator: "&"))
        return got.items
    }

    func thing(_ id: Int) async throws -> Thing { try await call("GET", "api/items/\(id)") }

    /// {name, description?, quantity?, locationId?, labels?, people?, manufacturer?, modelNumber?, serialNumber?, …}
    func add(_ fields: [String: Any]) async throws -> Thing { try await call("POST", "api/items", json: fields) }

    /// The fields given change; the others stay. labels replaces the labels, people the people.
    func change(_ id: Int, _ fields: [String: Any]) async throws -> Thing {
        try await call("PATCH", "api/items/\(id)", json: fields)
    }

    func delete(_ id: Int) async throws { let _: Done = try await call("DELETE", "api/items/\(id)") }

    // MARK: files

    /// The file as the body; kind: photo, manual, receipt, warranty or other.
    func addFile(_ item: Int, data: Data, mime: String, ext: String?, kind: String) async throws -> ThingFile {
        var path = "api/items/\(item)/files?kind=" + kind
        if let ext, !ext.isEmpty { path += "&ext=" + API.q(ext.lowercased()) }
        return try API.decode(try await self.data("POST", path, body: data, type: mime, timeout: 120))
    }

    func file(_ f: ThingFile) async throws -> Data { try await data("GET", f.url) }

    /// Puts it first: a photo, the one the lists show.
    func makeFirst(_ item: Int, _ file: Int) async throws {
        let _: ThingFile = try await call("PATCH", "api/items/\(item)/files/\(file)", json: ["first": true])
    }

    func deleteFile(_ item: Int, _ file: Int) async throws {
        let _: Done = try await call("DELETE", "api/items/\(item)/files/\(file)")
    }

    // MARK: places

    func places() async throws -> [Place] {
        let got: Items<Place> = try await call("GET", "api/locations")
        return got.items
    }

    /// A new place, inside another one with parentId.
    func addPlace(name: String, parent: Int?) async throws -> Place {
        var b: [String: Any] = ["name": name]
        if let parent { b["parentId"] = parent }
        return try await call("POST", "api/locations", json: b)
    }

    // MARK: upkeep and the maintenance log

    /// Every upkeep, the soonest first (within: only those due by then, the late ones included).
    func upkeep(within: Int? = nil) async throws -> [Upkeep] {
        let got: Items<Upkeep> = try await call("GET", "api/upkeep" + (within.map { "?within=\($0)" } ?? ""))
        return got.items
    }

    /// {title, everyN, everyUnit, nextDue, notes?}
    func addUpkeep(_ item: Int, _ fields: [String: Any]) async throws -> Upkeep {
        try await call("POST", "api/items/\(item)/upkeep", json: fields)
    }

    func changeUpkeep(_ id: Int, _ fields: [String: Any]) async throws -> Upkeep {
        try await call("PATCH", "api/upkeep/\(id)", json: fields)
    }

    func deleteUpkeep(_ id: Int) async throws { let _: Done = try await call("DELETE", "api/upkeep/\(id)") }

    /// It was done ({date?, notes?, cost?, doneBy?}): a line in the log, and it moves on to the next day.
    func done(_ id: Int, _ fields: [String: Any]) async throws -> Upkeep {
        let got: UpkeepDone = try await call("POST", "api/upkeep/\(id)/done", json: fields)
        return got.upkeep
    }

    /// {date?, title, notes?, cost?, doneBy?}
    func log(_ item: Int, _ fields: [String: Any]) async throws -> LogEntry {
        try await call("POST", "api/items/\(item)/maintenance", json: fields)
    }

    func deleteLog(_ id: Int) async throws { let _: Done = try await call("DELETE", "api/maintenance/\(id)") }
}
