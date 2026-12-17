import Foundation

/// What the server's read API answers (iohealth/webapi.py). Times are Unix seconds.

struct TypeInfo: Decodable, Hashable {
    var type: String
    var kind: String
    var unit: String
    var count: Int
    var first: Double
    var last: Double
    var cumulative: Bool
}

struct SeriesPoint: Decodable, Hashable {
    var t: Double
    var v: Double
    var n: Int?
    var min: Double?
    var max: Double?
}

struct Series: Decodable {
    var type: String
    var unit: String
    var bucket: String
    var cumulative: Bool
    var points: [SeriesPoint]
}

struct ActivityDay: Decodable, Hashable {
    var date: String
    var move: Double?
    var moveGoal: Double?
    var exercise: Double?
    var exerciseGoal: Double?
    var stand: Double?
    var standGoal: Double?
}

struct SleepNight: Decodable, Hashable {
    struct Segment: Decodable, Hashable {
        var s: Double
        var e: Double
        var stage: String
    }
    var date: String
    var source: String?
    var start: Double
    var end: Double
    var asleep: Double
    var inBed: Double?
    var stages: [String: Double]
    var segments: [Segment]?

    func stage(_ k: String) -> Double? { stages[k] }
}

struct GlucoseReply: Decodable {
    struct Ranges: Decodable, Hashable {
        var veryLow: Double
        var low: Double
        var inRange: Double
        var high: Double
        var veryHigh: Double
    }
    struct Stats: Decodable {
        var readings: Int
        var perDay: Double
        var mean: Double
        var cv: Double
        var gmi: Double
        var min: Double
        var max: Double
        var lows: Int
        var ranges: Ranges
    }
    /// [time, mg/dL] and, for a meter, "before meal" or "after meal".
    struct Reading: Decodable, Hashable {
        var t: Double
        var mgdl: Double
        init(from decoder: Decoder) throws {
            var c = try decoder.unkeyedContainer()
            t = try c.decode(Double.self)
            mgdl = try c.decode(Double.self)
        }
    }
    var recordedUnit: String
    var target: [Double]
    var stats: Stats
    var readings: [Reading]
}

struct UsualFinding: Decodable, Hashable {
    var key: String
    var title: String
    var body: String
}

struct Profile: Decodable {
    var characteristics: [String: String]?
    var age: Int?
    var maxHr: Double?
    var restingHr: Double?
}

struct Workout: Decodable, Hashable, Identifiable {
    var uuid: String
    var activityType: String
    var start: Double
    var end: Double
    var duration: Double
    var source: String
    var distance: Double?
    var energy: Double?
    var hrAvg: Double?
    var hrMax: Double?
    var elevation: Double?
    var indoor: Bool?
    var hasRoute: Bool?
    var id: String { uuid }
}

/// One workout with everything recorded during it.
struct WorkoutDetail: Decodable {
    struct Statistic: Decodable, Hashable {
        var type: String?
        var unit: String?
        var average: Double?
        var minimum: Double?
        var maximum: Double?
        var sum: Double?
    }
    struct Event: Decodable, Hashable {
        var type: String?
        var start: Double?
        var end: Double?
    }
    struct Part: Decodable, Hashable {
        var activity_type: String?
        var start: Double?
        var end: Double?
    }
    struct Zone: Decodable, Hashable {
        var zone: Int
        var low: Double
        var high: Double
        var seconds: Double
    }
    struct Split: Decodable, Hashable {
        var index: Int
        var distance: Double
        var seconds: Double
        var gain: Double?
        var hr: Double?
    }
    struct Effort: Decodable, Hashable {
        var name: String
        var distance: Double
        var seconds: Double
    }
    /// A value of HealthKit's metadata: text as it is, anything else as its text.
    struct Loose: Decodable, Hashable {
        var text: String
        init(from decoder: Decoder) throws {
            let c = try decoder.singleValueContainer()
            if let s = try? c.decode(String.self) { text = s }
            else if let d = try? c.decode(Double.self) { text = String(d) }
            else if let b = try? c.decode(Bool.self) { text = b ? "1" : "0" }
            else { text = "" }
        }
    }

    var uuid: String
    var activityType: String
    var start: Double
    var end: Double
    var duration: Double
    var source: String
    var distance: Double?
    var energy: Double?
    var hrAvg: Double?
    var hrMax: Double?
    var elevation: Double?
    var indoor: Bool?
    var metadata: [String: Loose]?
    var statistics: [Statistic]?
    var events: [Event]?
    var activities: [Part]?
    /// type: [[time, value]]
    var series: [String: [[Double]]]?
    var maxHr: Double?
    var maxHrFrom: String?
    var zones: [Zone]?
    /// [time, latitude, longitude, altitude, metres from the start, speed, heart rate (-1: none)]
    var route: [[Double]]?
    var routeGain: Double?
    var splits: [String: [Split]]?
    var efforts: [Effort]?
}

/// A goal of Settings › Goals and alerts on the web: at least or at most a value, in the units shown.
struct Goal: Hashable {
    var type: String
    var atMost: Bool
    var value: Double

    func met(_ v: Double?) -> Bool {
        guard let v else { return false }
        return atMost ? v <= value : v >= value
    }
    var word: String { atMost ? "at most" : "at least" }
}

/// The account's own settings of the web app (GET /api/settings), as far as the app's screens follow them.
struct HealthSettings {
    var units = "auto"
    var goals: [Goal] = []
    var alerts: [String: Double] = [:]
    var hiddenSections: Set<String> = []
    var hiddenTypes: Set<String> = []
    var glucoseLow = 70.0
    var glucoseHigh = 180.0
    var glucoseUnit: String?
    var maxHr: Double?

    static let alertDefaults: [String: Double] = ["tir": 70, "lows": 1, "rhr": 5, "hrv": 15, "sleep": 45, "sync": 24]

    static func number(_ any: Any?) -> Double? {
        if let n = any as? NSNumber { return n.doubleValue }
        if let s = any as? String, let d = Double(s.trimmingCharacters(in: .whitespaces)), d.isFinite { return d }
        return nil
    }

    init() {}

    init(json: [String: Any]) {
        units = json["units"] as? String ?? "auto"
        for g in json["goals"] as? [[String: Any]] ?? [] {
            if let t = g["type"] as? String, let v = HealthSettings.number(g["value"]) {
                goals.append(Goal(type: t, atMost: g["dir"] as? String == "max", value: v))
            }
        }
        for (k, v) in json["alerts"] as? [String: Any] ?? [:] {
            if let d = HealthSettings.number(v) { alerts[k] = d }
        }
        hiddenSections = Set(json["hiddenSections"] as? [String] ?? [])
        hiddenTypes = Set(json["hiddenTypes"] as? [String] ?? [])
        if let v = HealthSettings.number(json["glucoseLow"]), v > 0 { glucoseLow = v }
        if let v = HealthSettings.number(json["glucoseHigh"]), v > 0 { glucoseHigh = v }
        glucoseUnit = json["glucoseUnit"] as? String
        if let v = HealthSettings.number(json["maxHr"]), v > 0 { maxHr = v }
    }

    func goal(_ type: String) -> Goal? { goals.first { $0.type == type } }
    func alert(_ k: String) -> Double { alerts[k] ?? HealthSettings.alertDefaults[k] ?? 0 }
    func sectionOn(_ name: String) -> Bool { !hiddenSections.contains(name) }
    func hidden(_ t: String) -> Bool {
        if hiddenTypes.contains(t) { return true }
        if t == "sleep_analysis" && !sectionOn("sleep") { return true }
        if t == "blood_glucose" && !sectionOn("glucose") { return true }
        if t.hasPrefix("activity_") && !sectionOn("activity") { return true }
        return false
    }
}

/// The account's latest upload, from whichever device sent it (GET /api/status).
struct LastSync: Equatable {
    var at: Double
    var device: String
}
