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

/// ioDocs' API (`/api/…` below the app's base address), called with the app password the sign-in made for this
/// device (shared/DeviceSignIn) as a Bearer token. The address for devices serves the calls listed in the server's
/// iodocs/app.json ("devices"): a call added here has to be added there. The server answers as the person signed in:
/// a document they may not see is never in an answer.
struct API {
    var credential: DeviceCredential

    static let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 25
        // reading a scan (OCR, a passport's zone) can take a while on a small server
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

    // MARK: documents

    /// Which documents a list shows.
    struct Query: Hashable {
        var q = ""
        var kind: String?
        var person: Int?
        /// nil: those not archived; expiring (expired or within their reminder), expired, archived or all
        var status: String?
        /// expires (the soonest first, as nil), title, new, updated or kind
        var sort: String?
    }

    func documents(_ query: Query) async throws -> [Document] {
        var parts = ["limit=500"]
        let words = query.q.trimmingCharacters(in: .whitespaces)
        if !words.isEmpty { parts.append("q=" + API.q(words)) }
        if let k = query.kind { parts.append("kind=" + k) }
        if let p = query.person { parts.append("person=\(p)") }
        if let s = query.status { parts.append("status=" + s) }
        if let s = query.sort { parts.append("sort=" + s) }
        let got: Items<Document> = try await call("GET", "api/documents?" + parts.joined(separator: "&"))
        return got.items
    }

    func document(_ id: Int) async throws -> Document { try await call("GET", "api/documents/\(id)") }

    /// {title?, kind?, number?, issuer?, country?, issuedOn?, expiresOn?, remindDays?, visibility?, people?, notes?,
    /// fields?, archived?}
    func add(_ fields: [String: Any]) async throws -> Document { try await call("POST", "api/documents", json: fields) }

    /// The fields given change; the others stay. people replaces the people.
    func change(_ id: Int, _ fields: [String: Any]) async throws -> Document {
        try await call("PATCH", "api/documents/\(id)", json: fields)
    }

    func delete(_ id: Int) async throws { let _: Done = try await call("DELETE", "api/documents/\(id)") }

    /// The new one in its place ({number?, issuedOn?, expiresOn?, …}); this one is archived. The new document.
    func renew(_ id: Int, _ fields: [String: Any]) async throws -> Document {
        try await call("POST", "api/documents/\(id)/renew", json: fields)
    }

    // MARK: files

    /// The file as the body; read: read it at once and fill in the document where it says nothing yet.
    func addFile(_ doc: Int, data: Data, mime: String, ext: String?, read: Bool = true) async throws -> ReadAnswer {
        var path = "api/documents/\(doc)/files?read=\(read)"
        if let ext, !ext.isEmpty { path += "&ext=" + API.q(ext.lowercased()) }
        return try API.decode(try await self.data("POST", path, body: data, type: mime, timeout: 180))
    }

    /// Read the file again and fill in the document where it says nothing yet.
    func readFile(_ doc: Int, _ file: Int) async throws -> ReadAnswer {
        try await call("POST", "api/documents/\(doc)/files/\(file)/read", timeout: 180)
    }

    func file(_ f: DocFile) async throws -> Data { try await data("GET", f.url) }

    /// Puts it first: with a picture, the cover.
    func makeFirst(_ doc: Int, _ file: Int) async throws {
        let _: DocFile = try await call("PATCH", "api/documents/\(doc)/files/\(file)", json: ["first": true])
    }

    func deleteFile(_ doc: Int, _ file: Int) async throws {
        let _: Done = try await call("DELETE", "api/documents/\(doc)/files/\(file)")
    }
}
