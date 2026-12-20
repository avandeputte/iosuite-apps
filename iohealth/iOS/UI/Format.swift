import SwiftUI

/// How the numbers are written, the same as the web app writes them (static/js/core.js).
enum Fmt {
    static func num(_ v: Double?, _ dec: Int = 0) -> String {
        guard let v, v.isFinite else { return "—" }
        return v.formatted(.number.precision(.fractionLength(max(0, dec))))
    }

    /// 12.3k, 1.2M; short numbers with as few decimals as they need.
    static func compact(_ v: Double?) -> String {
        guard let v, v.isFinite else { return "" }
        let a = abs(v)
        if a >= 1e6 { return num(v / 1e6, 1) + "M" }
        if a >= 1e4 { return num(v / 1e3, 0) + "k" }
        if a >= 100 { return num(v, 0) }
        return v.formatted(.number.precision(.fractionLength(0...(a >= 10 ? 1 : 2))))
    }

    /// 1:02:03 or 2:03; short: 1h 02m or 2m.
    static func duration(_ sec: Double?, short: Bool = false) -> String {
        guard let sec, sec.isFinite else { return "—" }
        let s = Int(sec.rounded()), hh = s / 3600, mm = s % 3600 / 60, ss = s % 60
        if short { return hh > 0 ? String(format: "%dh %02dm", hh, mm) : "\(mm)m" }
        return hh > 0 ? String(format: "%d:%02d:%02d", hh, mm, ss) : String(format: "%d:%02d", mm, ss)
    }

    static func hm(_ minutes: Double?) -> String {
        guard let minutes, minutes.isFinite else { return "—" }
        let m = Int(minutes.rounded())
        return String(format: "%dh %02dm", m / 60, m % 60)
    }

    static func date(_ t: Double?) -> String {
        guard let t else { return "—" }
        return Date(timeIntervalSince1970: t).formatted(.dateTime.day().month(.abbreviated).year())
    }
    static func dateShort(_ t: Double) -> String { Date(timeIntervalSince1970: t).formatted(.dateTime.day().month(.abbreviated)) }
    static func dateTime(_ t: Double) -> String {
        Date(timeIntervalSince1970: t).formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated).year().hour().minute())
    }
    static func time(_ t: Double) -> String { Date(timeIntervalSince1970: t).formatted(.dateTime.hour().minute()) }

    /// A time of day, in minutes from midnight, as the device writes times (22:53 or 10:53 PM).
    static func clock(_ minutes: Int) -> String {
        let m = (minutes % 1440 + 1440) % 1440
        return clockDate(m).formatted(.dateTime.hour().minute())
    }
    /// An hour of the day on an axis, as the device writes hours (22 or 10 PM).
    static func hour(_ h: Int) -> String { clockDate((h % 24 + 24) % 24 * 60).formatted(.dateTime.hour()) }
    private static func clockDate(_ minutes: Int) -> Date {
        Calendar.current.date(from: DateComponents(year: 2000, month: 1, day: 1, hour: minutes / 60, minute: minutes % 60)) ?? Date()
    }

    /// today, yesterday, or the date (with the year when it is not this year).
    static func dayAgo(_ t: Double) -> String {
        let d = Date(timeIntervalSince1970: t), cal = Calendar.current
        if cal.isDateInToday(d) { return "today" }
        if cal.isDateInYesterday(d) { return "yesterday" }
        return cal.component(.year, from: d) == cal.component(.year, from: Date()) ? dateShort(t) : date(t)
    }

    static func ago(_ t: Double) -> String {
        let d = Date().timeIntervalSince1970 - t
        if d < 90 { return "just now" }
        if d < 3600 { return "\(Int((d / 60).rounded())) min ago" }
        if d < 86400 { return "\(Int((d / 3600).rounded())) h ago" }
        return "\(Int((d / 86400).rounded())) days ago"
    }

    // MARK: distances, in the units of Settings › Units (automatic: the region's), as static/js/core.js: imperial()

    static var imperial = Locale.current.measurementSystem != .metric

    static func dist(_ m: Double?, _ dec: Int? = nil) -> String {
        guard let m else { return "—" }
        if imperial { return num(m / 1609.344, dec ?? 2) + " mi" }
        return m < 1000 && dec == nil ? num(m, 0) + " m" : num(m / 1000, dec ?? 2) + " km"
    }
    static func distParts(_ m: Double) -> (String, String) {
        imperial ? (num(m / 1609.344, 2), "mi") : (num(m / 1000, 2), "km")
    }
    static func pace(_ secPerKm: Double?) -> String {
        guard let s = secPerKm, s.isFinite, s > 0 else { return "—" }
        return duration(imperial ? s * 1.609344 : s) + (imperial ? " /mi" : " /km")
    }
    static func speed(_ mps: Double?) -> String {
        guard let mps else { return "—" }
        return imperial ? num(mps * 2.236936, 1) + " mph" : num(mps * 3.6, 1) + " km/h"
    }
    static func elev(_ m: Double?) -> String {
        guard let m else { return "—" }
        return imperial ? num(m * 3.28084, 0) + " ft" : num(m, 0) + " m"
    }
    static func kcal(_ k: Double?) -> String { k == nil ? "—" : num(k, 0) + " kcal" }

    // MARK: blood glucose, kept in mg/dL and shown in the unit of Settings › Health

    static var mmol = false
    static var gUnit: String { mmol ? "mmol/L" : "mg/dL" }
    static func gVal(_ mgdl: Double) -> Double { mmol ? mgdl / 18.0182 : mgdl }
    static func g(_ mgdl: Double?) -> String {
        guard let v = mgdl, v.isFinite else { return "—" }
        return num(gVal(v), mmol ? 1 : 0)
    }
    static func pct(_ f: Double?) -> String { num((f ?? 0) * 100, 0) + "%" }

    // MARK: days

    static let iso: DateFormatter = {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f
    }()
    /// The local day as yyyy-mm-dd.
    static func isoDate(_ d: Date) -> String { iso.string(from: d) }
    static func day(_ iso: String) -> Date? { Fmt.iso.date(from: iso) }
    static var today: String { isoDate(Date()) }
    static func daysAgo(_ n: Int) -> String {
        isoDate(Calendar.current.date(byAdding: .day, value: -n, to: Date()) ?? Date())
    }
}

/// The names, decimals and units of the health types (static/js/core.js: TYPES).
enum HealthType {
    static let known: [String: (String, Int)] = [
        "step_count": ("Steps", 0), "distance_walking_running": ("Walking + running distance", 2), "distance_cycling": ("Cycling distance", 1),
        "distance_swimming": ("Swimming distance", 0), "active_energy_burned": ("Active energy", 0), "basal_energy_burned": ("Resting energy", 0),
        "apple_exercise_time": ("Exercise minutes", 0), "apple_stand_time": ("Stand minutes", 0), "apple_move_time": ("Move minutes", 0),
        "flights_climbed": ("Flights climbed", 0), "heart_rate": ("Heart rate", 0), "resting_heart_rate": ("Resting heart rate", 0),
        "walking_heart_rate_average": ("Walking heart rate", 0), "heart_rate_variability_sdnn": ("Heart rate variability", 0),
        "heart_rate_recovery_one_minute": ("Cardio recovery", 0), "vo2_max": ("VO₂ max", 1), "body_mass": ("Weight", 1),
        "body_mass_index": ("Body mass index", 1), "body_fat_percentage": ("Body fat", 1), "lean_body_mass": ("Lean body mass", 1),
        "height": ("Height", 0), "waist_circumference": ("Waist", 1), "oxygen_saturation": ("Blood oxygen", 1), "respiratory_rate": ("Respiratory rate", 1),
        "body_temperature": ("Body temperature", 1), "apple_sleeping_wrist_temperature": ("Wrist temperature", 2),
        "blood_pressure_systolic": ("Blood pressure (systolic)", 0), "blood_pressure_diastolic": ("Blood pressure (diastolic)", 0),
        "blood_glucose": ("Blood glucose", 0), "insulin_delivery": ("Insulin", 1), "walking_speed": ("Walking speed", 2), "walking_step_length": ("Step length", 0),
        "walking_asymmetry_percentage": ("Walking asymmetry", 1), "walking_double_support_percentage": ("Double support time", 1),
        "apple_walking_steadiness": ("Walking steadiness", 0), "six_minute_walk_test_distance": ("Six-minute walk", 0),
        "stair_ascent_speed": ("Stair speed up", 2), "stair_descent_speed": ("Stair speed down", 2), "running_speed": ("Running speed", 2),
        "running_power": ("Running power", 0), "running_stride_length": ("Stride length", 2), "running_vertical_oscillation": ("Vertical oscillation", 1),
        "running_ground_contact_time": ("Ground contact time", 0), "cycling_power": ("Cycling power", 0), "cycling_cadence": ("Cycling cadence", 0),
        "cycling_speed": ("Cycling speed", 1), "cycling_functional_threshold_power": ("Cycling FTP", 0), "physical_effort": ("Physical effort", 1),
        "time_in_daylight": ("Time in daylight", 0), "environmental_audio_exposure": ("Environmental sound", 0),
        "headphone_audio_exposure": ("Headphone audio", 0), "sleep_analysis": ("Sleep", 1), "mindful_session": ("Mindful minutes", 0),
        "apple_stand_hour": ("Stand hours", 0), "dietary_energy_consumed": ("Dietary energy", 0), "dietary_water": ("Water", 0),
        "dietary_caffeine": ("Caffeine", 0), "dietary_carbohydrates": ("Carbohydrates", 0), "dietary_sugar": ("Sugar", 0), "dietary_fiber": ("Fiber", 0),
        "dietary_protein": ("Protein", 0), "number_of_alcoholic_beverages": ("Alcoholic drinks", 0),
        "uv_exposure": ("UV index", 0), "swimming_stroke_count": ("Swimming strokes", 0), "push_count": ("Wheelchair pushes", 0),
        "underwater_depth": ("Underwater depth", 1), "water_temperature": ("Water temperature", 1), "workout_effort_score": ("Workout effort", 1),
        "atrial_fibrillation_burden": ("AFib history", 1), "electrodermal_activity": ("Electrodermal activity", 2),
        "activity_move": ("Move ring", 0), "activity_move_goal": ("Move goal", 0), "activity_move_percent": ("Move ring % of goal", 0),
        "activity_exercise": ("Exercise ring", 0), "activity_exercise_goal": ("Exercise goal", 0), "activity_exercise_percent": ("Exercise ring % of goal", 0),
        "activity_stand": ("Stand ring", 0), "activity_stand_goal": ("Stand goal", 0), "activity_stand_percent": ("Stand ring % of goal", 0),
    ]

    static func label(_ t: String) -> String {
        if let k = known[t] { return k.0 }
        let s = t.replacingOccurrences(of: "_", with: " ")
        return s.prefix(1).uppercased() + s.dropFirst()
    }
    static func dec(_ t: String, unit: String? = nil) -> Int {
        if let unit, unit.lowercased().hasPrefix("mmol") { return 1 }
        return known[t]?.1 ?? 1
    }

    static let prettyUnits: [String: String] = ["count/min": "bpm", "count": "", "degC": "°C", "degF": "°F", "dBASPL": "dB",
        "mL/kg·min": "mL/kg/min", "mL/min·kg": "mL/kg/min", "ml/(kg*min)": "mL/kg/min", "mL/(kg·min)": "mL/kg/min",
        "kcal/hr·kg": "kcal/h/kg", "kcal/(kg*hr)": "kcal/h/kg"]
    private static func name(_ u: String) -> String {
        if u.lowercased().hasPrefix("mmol<") { return "mmol/L" }
        return prettyUnits[u] ?? u
    }

    /// A value in the unit it was recorded in, as it is shown: lengths, weights, temperatures and speeds in the units of
    /// Settings › Units (the same as the workouts: km or mi, kg or lb, °C or °F), HealthKit's fractions out of 100.
    struct Shown {
        var unit: String
        var k = 1.0
        var add = 0.0
        func v(_ x: Double) -> Double { x * k + add }
        /// A difference (a trend, a gap to a goal): scaled, not shifted.
        func d(_ x: Double) -> Double { x * k }
        /// A value typed in the shown unit, in the recorded one (a goal).
        func back(_ x: Double) -> Double { (x - add) / k }
        /// A goal of Settings, kept as the web shows it (in the recorded unit, percentages out of 100), as shown here.
        func goal(_ x: Double) -> Double { unit == "%" ? x : v(x) }
        func goalBack(_ x: Double) -> Double { unit == "%" ? x : back(x) }
    }

    static func shown(_ recorded: String?) -> Shown {
        guard let u = recorded else { return Shown(unit: "") }
        let imp = Fmt.imperial
        switch u {
        case "%": return Shown(unit: "%", k: 100)
        case "km": return imp ? Shown(unit: "mi", k: 1 / 1.609344) : Shown(unit: "km")
        case "mi": return imp ? Shown(unit: "mi") : Shown(unit: "km", k: 1.609344)
        case "m": return imp ? Shown(unit: "ft", k: 3.28084) : Shown(unit: "m")
        case "ft": return imp ? Shown(unit: "ft") : Shown(unit: "m", k: 0.3048)
        case "cm": return imp ? Shown(unit: "in", k: 1 / 2.54) : Shown(unit: "cm")
        case "in": return imp ? Shown(unit: "in") : Shown(unit: "cm", k: 2.54)
        case "kg": return imp ? Shown(unit: "lb", k: 2.20462262) : Shown(unit: "kg")
        case "lb": return imp ? Shown(unit: "lb") : Shown(unit: "kg", k: 0.45359237)
        case "degC": return imp ? Shown(unit: "°F", k: 1.8, add: 32) : Shown(unit: "°C")
        case "degF": return imp ? Shown(unit: "°F") : Shown(unit: "°C", k: 5.0 / 9, add: -160.0 / 9)
        case "m/s": return imp ? Shown(unit: "mph", k: 2.236936) : Shown(unit: "km/h", k: 3.6)
        case "km/hr": return imp ? Shown(unit: "mph", k: 1 / 1.609344) : Shown(unit: "km/h")
        case "mi/hr": return imp ? Shown(unit: "mph") : Shown(unit: "km/h", k: 1.609344)
        default: return Shown(unit: name(u))
        }
    }

    static let common = ["blood_glucose", "step_count", "active_energy_burned", "apple_exercise_time", "distance_walking_running", "flights_climbed",
        "heart_rate", "resting_heart_rate", "heart_rate_variability_sdnn", "walking_heart_rate_average", "vo2_max", "body_mass",
        "body_fat_percentage", "oxygen_saturation", "respiratory_rate", "apple_sleeping_wrist_temperature", "time_in_daylight",
        "walking_speed", "running_power"]
}

enum Activity {
    static let names = ["highIntensityIntervalTraining": "HIIT", "traditionalStrengthTraining": "Strength training",
        "functionalStrengthTraining": "Functional strength", "mixedCardio": "Mixed cardio", "crossTraining": "Cross training",
        "preparationAndRecovery": "Recovery", "mindAndBody": "Mind & body", "swimBikeRun": "Multisport", "stairClimbing": "Stair climbing",
        "coreTraining": "Core training", "cardioDance": "Dance", "socialDance": "Social dance", "wheelchairWalkPace": "Wheelchair walk",
        "wheelchairRunPace": "Wheelchair run", "other": "Other"]

    /// "traditionalStrengthTraining" as "Strength training", "paddleSports" as "Paddle sports".
    static func name(_ a: String) -> String {
        if let n = names[a] { return n }
        if a.isEmpty { return "Workout" }
        var out = ""
        for (i, c) in a.enumerated() {
            if c.isUppercase, i > 0 { out += " " }
            out.append(c)
        }
        return out.prefix(1).uppercased() + out.dropFirst()
    }

    static let colors: [String: UInt32] = ["running": 0xe8445a, "walking": 0x16a34a, "hiking": 0x65a30d, "cycling": 0x2563eb, "swimming": 0x06b6d4,
        "traditionalStrengthTraining": 0x8b5cf6, "functionalStrengthTraining": 0xa855f7, "highIntensityIntervalTraining": 0xf97316,
        "yoga": 0xdb2777, "rowing": 0x0ea5e9, "elliptical": 0xf59e0b, "mixedCardio": 0xef4444, "coreTraining": 0xc026d3]

    static func color(_ a: String) -> Color {
        if let c = colors[a] { return Color(hex: c) }
        var x: UInt32 = 0
        for u in a.unicodeScalars { x = x &* 31 &+ u.value }
        return Palette.colors[Int(x % UInt32(Palette.colors.count))]
    }

    static let pace: Set<String> = ["running", "walking", "hiking", "wheelchairRunPace", "wheelchairWalkPace", "trackAndField"]
}

enum Palette {
    static let colors: [Color] = [0xe8445a, 0x2563eb, 0x16a34a, 0xf59e0b, 0x8b5cf6, 0x06b6d4, 0xdb2777, 0x65a30d, 0xf97316, 0x0f766e].map { Color(hex: $0) }
    static func color(_ i: Int) -> Color { colors[i % colors.count] }
    static let brand = Color(hex: 0xe8445a)
    static let move = Color(hex: 0xfa114f), exercise = Color(hex: 0x92e82a), stand = Color(hex: 0x1eeaef)
    static let ok = Color(hex: 0x16a34a), warn = Color(hex: 0xf59e0b), bad = Color(hex: 0xdc2626)
    static let sleep = Color(hex: 0x8b5cf6), workout = Color(hex: 0xf97316)
}

extension Color {
    init(hex: UInt32) {
        self.init(.sRGB, red: Double((hex >> 16) & 0xff) / 255, green: Double((hex >> 8) & 0xff) / 255, blue: Double(hex & 0xff) / 255, opacity: 1)
    }
}

enum Stats {
    /// The least-squares slope per day of points (seconds, value); nil for fewer than three.
    static func slopePerDay(_ points: [(Double, Double)]) -> Double? {
        let n = Double(points.count)
        guard points.count >= 3 else { return nil }
        var sx = 0.0, sy = 0.0, sxx = 0.0, sxy = 0.0
        for (t, v) in points {
            let x = t / 86400
            sx += x; sy += v; sxx += x * x; sxy += x * v
        }
        let d = n * sxx - sx * sx
        return d != 0 ? (n * sxy - sx * sy) / d : nil
    }

    static func mean(_ xs: [Double]) -> Double? { xs.isEmpty ? nil : xs.reduce(0, +) / Double(xs.count) }
}
