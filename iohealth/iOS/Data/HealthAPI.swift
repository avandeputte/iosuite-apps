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

/// What was read a moment ago, so that going from one screen to the next does not ask again. Emptied when a sync
/// finishes and when the person pulls to refresh.
actor ReplyCache {
    static let shared = ReplyCache()
    private var kept: [String: (at: Date, data: Data)] = [:]

    func get(_ key: String, within: TimeInterval) -> Data? {
        guard let hit = kept[key], Date().timeIntervalSince(hit.at) < within else { return nil }
        return hit.data
    }
    func put(_ key: String, _ data: Data) {
        if kept.count > 300 { kept.removeAll() }
        kept[key] = (Date(), data)
    }
    func clear() { kept.removeAll() }
}

/// ioHealth's read API (`/api/…` below the app's base address), called with the app password the sign-in made for
/// this device (shared/DeviceSignIn) as a Bearer token. The address for devices serves the calls listed in the
/// server's iohealth/app.json ("devices"): a call added here has to be added there. Every figure is the account's own.
struct HealthAPI {
    var credential: DeviceCredential

    static let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 30
        c.timeoutIntervalForResource = 120
        c.httpCookieStorage = nil
        c.httpShouldSetCookies = false
        c.urlCache = nil
        return URLSession(configuration: c)
    }()

    private static func message(_ data: Data) -> String {
        guard let j = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return "" }
        return j["detail"] as? String ?? j["error"] as? String ?? ""
    }

    private static func q(_ s: String) -> String {
        var ok = CharacterSet.urlQueryAllowed
        ok.remove(charactersIn: "&+=?#")
        return s.addingPercentEncoding(withAllowedCharacters: ok) ?? ""
    }

    /// GET api/<path> with the parameters and the device's time zone (days are the person's own). `keep`: how many
    /// seconds an answer read before still serves (0: always asked).
    func data(_ path: String, _ params: [String: String] = [:], keep: TimeInterval = 120) async throws -> Data {
        var all = params
        all["tz"] = TimeZone.current.identifier
        let query = all.keys.sorted().map { $0 + "=" + HealthAPI.q(all[$0] ?? "") }.joined(separator: "&")
        let url = DeviceSignIn.url(credential.base, "api/" + path + "?" + query)
        let key = credential.name + " " + url.absoluteString
        if keep > 0, let hit = await ReplyCache.shared.get(key, within: keep) { return hit }
        var req = URLRequest(url: url)
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        let data = try await run(req)
        await ReplyCache.shared.put(key, data)
        return data
    }

    /// POST, PUT, PATCH or DELETE api/<path>, with a JSON body when there is one: what the person keeps themselves
    /// (their settings, medicines, allergies and emergency card). What was read before is forgotten.
    @discardableResult
    func send(_ method: String, _ path: String, _ body: [String: Any]? = nil) async throws -> Data {
        var req = URLRequest(url: DeviceSignIn.url(credential.base, "api/" + path + "?tz=" + HealthAPI.q(TimeZone.current.identifier)))
        req.httpMethod = method
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        if let body {
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let data = try await run(req)
        await ReplyCache.shared.clear()
        return data
    }

    private func run(_ request: URLRequest) async throws -> Data {
        var req = request
        credential.authorize(&req)
        let host = credential.base.host ?? "the server"
        let data: Data, http: HTTPURLResponse
        do {
            let (d, resp) = try await HealthAPI.session.data(for: req)
            guard let h = resp as? HTTPURLResponse else { throw APIError.unreachable("The server did not answer.") }
            data = d; http = h
        } catch let e as APIError {
            throw e
        } catch let e as URLError {
            if e.code == .cancelled { throw CancellationError() }
            throw APIError.unreachable(DeviceSignIn.explain(e, host: host))
        } catch {
            throw APIError.unreachable("Couldn't reach \(host): \(error.localizedDescription)")
        }
        switch http.statusCode {
        case 200..<300: return data
        case 401: throw APIError.signedOut
        case 404 where HealthAPI.message(data).isEmpty:
            throw APIError.server(404, "The server does not know this. Is it up to date?")
        default: throw APIError.server(http.statusCode, HealthAPI.message(data))
        }
    }

    static func decode<T: Decodable>(_ d: Data) throws -> T {
        do { return try JSONDecoder().decode(T.self, from: d) } catch {
            throw APIError.unreachable("The server's answer could not be read. Is it up to date?")
        }
    }

    func get<T: Decodable>(_ path: String, _ params: [String: String] = [:], keep: TimeInterval = 120) async throws -> T {
        try HealthAPI.decode(try await data(path, params, keep: keep))
    }

    func object(_ path: String, keep: TimeInterval = 0) async throws -> [String: Any] {
        (try? JSONSerialization.jsonObject(with: try await data(path, keep: keep))) as? [String: Any] ?? [:]
    }

    // MARK: the calls

    func settings() async throws -> HealthSettings { HealthSettings(json: try await object("settings")) }

    func lastSync() async throws -> LastSync? {
        let st = try await object("status")
        guard let l = st["lastSync"] as? [String: Any],
              let at = HealthSettings.number(l["finished"]) ?? HealthSettings.number(l["started"]), at > 0 else { return nil }
        return LastSync(at: at, device: l["device"] as? String ?? "")
    }

    func types() async throws -> [TypeInfo] { try await get("types", keep: 600) }

    /// from, to: a local day (yyyy-mm-dd, to inclusive) or Unix seconds. bucket: raw, hour, day, week, month, year.
    func series(_ type: String, from: String, to: String, bucket: String) async throws -> Series {
        try await get("series", ["type": type, "from": from, "to": to, "bucket": bucket])
    }

    func activity(from: String, to: String) async throws -> [ActivityDay] { try await get("activity", ["from": from, "to": to]) }

    func sleep(from: String, to: String) async throws -> [SleepNight] { try await get("sleep", ["from": from, "to": to]) }

    /// The night that ended on this day, with its stages over time; nil when there is none.
    func night(_ date: String) async throws -> SleepNight? {
        do { return try await get("sleep", ["date": date]) } catch APIError.server(404, _) { return nil }
    }

    func glucose(from: String, to: String, low: Double, high: Double) async throws -> GlucoseReply {
        try await get("glucose", ["from": from, "to": to, "low": String(low), "high": String(high)])
    }

    func usual() async throws -> [UsualFinding] { try await get("usual", keep: 0) }

    func profile() async throws -> Profile { try await get("profile") }

    /// Newest first; without from: all of them.
    func workouts(from: String? = nil, to: String? = nil) async throws -> [Workout] {
        var p: [String: String] = [:]
        if let from { p["from"] = from }
        if let to { p["to"] = to }
        return try await get("workouts", p)
    }

    /// maxHr: the one in Settings, for the heart rate zones (without it the server works one out, as the web does).
    func workout(_ uuid: String, maxHr: Double? = nil) async throws -> WorkoutDetail {
        try await get("workouts/" + (uuid.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(.init(charactersIn: "-"))) ?? uuid),
                      maxHr.map { ["maxHr": String(Int($0.rounded()))] } ?? [:])
    }

    /// The routes of the workouts from..to (of one activity), thinned for a map of all of them.
    func routes(from: String, to: String? = nil, type: String = "") async throws -> [RouteLine] {
        var p = ["from": from]
        if let to { p["to"] = to }
        if !type.isEmpty { p["type"] = type }
        return try await get("routes", p, keep: 600)
    }

    func records() async throws -> RecordsReply { try await get("records", keep: 600) }

    func efforts(_ type: String = "running") async throws -> [BestEffort] { try await get("records/efforts", ["type": type], keep: 600) }

    /// Saves settings of the account's own (the names given; the others stay), as the web app's Settings does.
    func save(settings: [String: Any]) async throws { try await send("PUT", "settings", settings) }

    // MARK: medicines and allergies

    func medicines(date: String) async throws -> MedicinesReply { try await get("medicines", ["date": date], keep: 0) }

    func medicineHistory(days: Int = 30) async throws -> MedicineHistory { try await get("medicines/history", ["days": String(days)], keep: 0) }

    /// id nil: a new one.
    func save(medicine id: Int?, _ fields: [String: Any]) async throws {
        if let id { try await send("PATCH", "medicines/\(id)", fields) } else { try await send("POST", "medicines", fields) }
    }

    func delete(medicine id: Int) async throws { try await send("DELETE", "medicines/\(id)") }

    /// Ticks a dose (slot nil: one taken now, of a medicine taken when needed); taken and skipped both false unticks it.
    func tick(medicine id: Int, day: String? = nil, slot: String? = nil, taken: Bool = true, skipped: Bool = false) async throws {
        var b: [String: Any] = ["taken": taken, "skipped": skipped]
        if let day { b["day"] = day }
        if let slot { b["slot"] = slot }
        try await send("POST", "medicines/\(id)/doses", b)
    }

    /// Every dose due at this time of this day that is not ticked yet, ticked taken (a reminder's Taken button).
    func taken(day: String, slot: String) async throws { try await send("POST", "medicines/taken", ["day": day, "slot": slot]) }

    func save(allergy id: Int?, _ fields: [String: Any]) async throws {
        if let id { try await send("PATCH", "allergies/\(id)", fields) } else { try await send("POST", "allergies", fields) }
    }

    func delete(allergy id: Int) async throws { try await send("DELETE", "allergies/\(id)") }

    // MARK: the emergency card

    func emergency() async throws -> EmergencyCard { try await get("emergency", keep: 0) }

    /// The fields given; the others stay.
    func save(emergency fields: [String: Any]) async throws { try await send("PUT", "emergency", fields) }

    /// Which card in ioContact is the person's own (nil: none).
    func setMe(contact id: Int?) async throws { try await send("PUT", "emergency/me", ["contactId": id.map { $0 as Any } ?? NSNull()]) }

    func contacts(matching q: String) async throws -> [EmergencyCard.Who] {
        let found: Found<EmergencyCard.Who> = try await get("emergency/contacts", ["q": q], keep: 0)
        return found.items
    }

    /// The person's papers in ioDocs, health insurance first.
    func papers() async throws -> [EmergencyCard.Paper] {
        let found: Found<EmergencyCard.Paper> = try await get("emergency/documents", keep: 60)
        return found.items
    }
}
