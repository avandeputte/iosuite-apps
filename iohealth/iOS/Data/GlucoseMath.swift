import Foundation

/// How glucose moves around a workout or a meal (static/js/glucose.js): the curve on a five-minute grid, against the
/// level in the half hour before.
enum GlucoseMath {
    static let step = 5.0

    /// The index of the first time that is not before t, in sorted times.
    static func lowerBound(_ xs: [Double], _ t: Double) -> Int {
        var lo = 0, hi = xs.count
        while lo < hi {
            let mid = (lo + hi) / 2
            if xs[mid] < t { lo = mid + 1 } else { hi = mid }
        }
        return lo
    }

    /// Glucose (mg/dL) at time t: between two readings up to 20 minutes apart, else the nearest within 7.5 minutes.
    static func at(_ rt: [Double], _ rv: [Double], _ t: Double) -> Double? {
        let b = lowerBound(rt, t), a = b - 1
        if a >= 0, b < rt.count, rt[b] - rt[a] <= 1200 {
            return rt[b] == rt[a] ? rv[a] : rv[a] + (rv[b] - rv[a]) * (t - rt[a]) / (rt[b] - rt[a])
        }
        if b < rt.count, rt[b] - t <= 450 { return rv[b] }
        if a >= 0, t - rt[a] <= 450 { return rv[a] }
        return nil
    }

    struct Response {
        var t: Double
        /// Minutes from t, every five.
        var mins: [Double]
        var vals: [Double?]
        /// The average of the 30 minutes before.
        var base: Double

        func at(_ m: Double) -> Double? {
            guard let i = mins.firstIndex(of: (m / GlucoseMath.step).rounded() * GlucoseMath.step) else { return nil }
            return vals[i]
        }
        func within(_ a: Double, _ b: Double) -> [Double] {
            zip(mins, vals).compactMap { m, v in m >= a && m <= b ? v : nil }
        }
        /// The change from the level before, at m minutes.
        func change(_ m: Double) -> Double? { at(m).map { $0 - base } }
    }

    /// The curve from `before` minutes before t to `after` minutes after it; nil when the readings don't cover it well.
    static func response(_ rt: [Double], _ rv: [Double], at t: Double, before: Double = 60, after: Double = 180) -> Response? {
        var mins: [Double] = [], vals: [Double?] = []
        var m = -before
        while m <= after {
            mins.append(m)
            vals.append(at(rt, rv, t + m * 60))
            m += step
        }
        let pre = zip(mins, vals).compactMap { m, v in m >= -30 && m <= 0 ? v : nil }
        let have = vals.compactMap { $0 }.count
        if pre.count < 3 || Double(have) < Double(vals.count) * 0.6 { return nil }
        return Response(t: t, mins: mins, vals: vals, base: pre.reduce(0, +) / Double(pre.count))
    }

    struct Meal {
        var t: Double
        var carbs: Double
    }

    /// Carbohydrate entries less than 30 minutes apart are one meal; those of at least 10 g count.
    static func meals(_ points: [SeriesPoint]) -> [Meal] {
        var out: [Meal] = []
        for p in points {
            if let last = out.last, p.t - last.t <= 1800 { out[out.count - 1].carbs += p.v } else { out.append(Meal(t: p.t, carbs: p.v)) }
        }
        return out.filter { $0.carbs >= 10 }
    }

    /// "+30 min", "−1 h", "0"
    static func minutes(_ m: Double) -> String {
        if m == 0 { return "0" }
        let a = abs(m), sign = m < 0 ? "−" : "+"
        return sign + (a >= 60 && a.truncatingRemainder(dividingBy: 60) == 0 ? Fmt.num(a / 60) + " h" : Fmt.num(a) + " min")
    }

    /// A change in the unit shown, with its sign.
    static func delta(_ v: Double?) -> String {
        guard let v, v.isFinite else { return "—" }
        return (v > 0 ? "+" : v < 0 ? "−" : "") + Fmt.g(abs(v))
    }
}
