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
        var sd: Double
        var ranges: Ranges
    }
    /// [time, mg/dL] and, for a meter, "before meal" or "after meal".
    struct Reading: Decodable, Hashable {
        var t: Double
        var mgdl: Double
        var meal: String?
        init(from decoder: Decoder) throws {
            var c = try decoder.unkeyedContainer()
            t = try c.decode(Double.self)
            mgdl = try c.decode(Double.self)
            meal = c.isAtEnd ? nil : try? c.decode(String.self)
        }
    }
    /// The readings of a quarter of an hour of the day, over every day of the period: the daily pattern.
    struct Bin: Decodable, Hashable {
        var minute: Double
        var p5: Double
        var p25: Double
        var p50: Double
        var p75: Double
        var p95: Double
    }
    struct Day: Decodable, Hashable {
        var date: String
        var n: Int
        var mean: Double
        var sd: Double
        var ranges: Ranges
    }
    var recordedUnit: String
    var target: [Double]
    var stats: Stats
    var readings: [Reading]
    var agp: [Bin]
    var days: [Day]
}

/// The GPS route of a workout, thinned for a map of many: points are [latitude, longitude].
struct RouteLine: Decodable, Identifiable {
    var uuid: String
    var activityType: String
    var start: Double
    var distance: Double
    var points: [[Double]]
    var id: String { uuid }
}

/// Bests per activity, best days, best health readings and ring streaks.
struct RecordsReply: Decodable {
    struct Record: Decodable, Hashable {
        /// workout, day or health
        var group: String
        var name: String
        var value: Double
        var unit: String?
        var when: Double
        var uuid: String?
        var type: String?
    }
    struct Total: Decodable, Hashable {
        var activityType: String
        var count: Int
        var duration: Double
        var distance: Double
        var energy: Double
        var first: Double
    }
    struct Ring: Decodable, Hashable {
        var ring: String
        var current: Int
        var longest: Int
        var longestEnded: String
        var daysClosed: Int
    }
    var records: [Record]
    var totals: [Total]
    var rings: [Ring]
}

/// The fastest stretch of a distance anywhere in the routes of an activity.
struct BestEffort: Decodable, Hashable {
    var name: String
    var distance: Double
    var seconds: Double
    var uuid: String
    var start: Double
}

// MARK: medicines and allergies (iohealth/meds.py)

struct Medicine: Decodable, Identifiable, Hashable {
    var id: Int
    var name: String
    var dose: String
    var reason: String
    var note: String
    /// HH:MM, the person's local time; none: taken when needed
    var times: [String]
    /// 0 Monday … 6 Sunday
    var days: [Int]
    var asNeeded: Bool
    var startOn: String?
    var endOn: String?
    var remind: Bool
    var onCard: Bool
    var stoppedOn: String?

    func taken(on day: String = Fmt.today) -> Bool {
        (startOn == nil || startOn! <= day) && (endOn == nil || day <= endOn!) && (stoppedOn == nil || day < stoppedOn!)
    }
}

struct Allergy: Decodable, Identifiable, Hashable {
    var id: Int
    var name: String
    var reaction: String
    /// severe, moderate, mild or ""
    var severity: String
    var note: String
}

struct MedicineDay: Decodable {
    struct Dose: Decodable, Hashable, Identifiable {
        var medicine: Int
        var name: String
        var dose: String
        var note: String
        var slot: String
        var at: Double
        var taken: Double?
        var skipped: Bool
        var id: String { "\(medicine) \(slot)" }
    }
    struct Extra: Decodable, Hashable, Identifiable {
        struct Taken: Decodable, Hashable {
            var at: Double
        }
        var medicine: Int
        var name: String
        var dose: String
        var note: String
        var taken: [Taken]
        var id: Int { medicine }
    }
    var date: String
    var doses: [Dose]
    var asNeeded: [Extra]
}

struct MedicinesReply: Decodable {
    var medicines: [Medicine]
    var allergies: [Allergy]
    var day: MedicineDay
}

struct MedicineHistory: Decodable {
    struct Count: Decodable, Hashable {
        var medicine: Int
        var due: Int
        var taken: Int
        var skipped: Int
    }
    struct Day: Decodable, Hashable {
        var date: String
        var medicines: [Count]
    }
    var to: String
    var days: [Day]
    var names: [String: String]
}

// MARK: the emergency card (iohealth/emergency.py)

struct EmergencyCard: Decodable {
    struct Person: Decodable {
        var name: String?
        var born: String?
    }
    struct Me: Decodable {
        var id: Int
        var name: String
    }
    /// A doctor or someone to call, from ioContact. found false: a contact the person no longer sees; nil: ioContact did not answer.
    struct Who: Decodable, Identifiable, Hashable {
        var id: Int
        var found: Bool?
        var name: String?
        var org: String?
        var phone: String?
        var relation: String?
    }
    struct Paper: Decodable, Identifiable, Hashable {
        struct Field: Decodable, Hashable {
            var name: String
            var value: String
        }
        var id: Int
        var found: Bool?
        var title: String?
        var issuer: String?
        var number: String?
        var fields: [Field]?
        var suggested: Bool?
    }
    struct OnCard: Decodable, Identifiable, Hashable {
        var id: Int
        var name: String
        var dose: String
        var times: [String]
        var days: [Int]
        var asNeeded: Bool
    }
    struct Kept: Decodable {
        var bloodType: String
        var organDonor: String
        var conditions: String
        var notes: String
        var doctors: [Int]
        var contacts: [Int]
        var documents: [Int]
    }
    struct Problem: Decodable, Hashable {
        var app: String
        var message: String
    }
    struct Other: Decodable {
        var on: Bool
    }
    var person: Person
    var me: Me?
    var bloodType: String?
    var organDonor: String
    var conditions: String
    var notes: String
    var allergies: [Allergy]
    var medicines: [OnCard]
    var doctors: [Who]
    var contacts: [Who]
    var documents: [Paper]
    var kept: Kept
    var problems: [Problem]
    var apps: [String: Other]
    var printed: String
}

struct Found<T: Decodable>: Decodable {
    var items: [T]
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
