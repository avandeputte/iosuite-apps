import Foundation
import SwiftUI

// What ioThings' API answers (iothings/api.py, model.py and upkeep.py in the server). Days are YYYY-MM-DD.

struct Items<T: Decodable>: Decodable {
    var items: [T]
}

struct Done: Decodable {
    var ok: Bool?
}

/// A member of the suite's family (Settings › People › Family): the same people, colours and initials in every app.
struct Person: Decodable, Identifiable, Hashable {
    var id: Int
    var name: String
    var displayName: String
    var initials: String?
    var color: String?
    /// How many things are theirs (GET /api/summary only).
    var count: Int?

    var first: String { displayName.split(separator: " ").first.map(String.init) ?? displayName }
}

/// A place, in a tree: "House / Kitchen".
struct Place: Decodable, Identifiable, Hashable {
    var id: Int
    var parentId: Int?
    var name: String
    var description: String?
    var path: String
    var depth: Int?
    /// How many things (not archived) are in it, not counting the places inside it.
    var count: Int?
}

struct ThingLabel: Decodable, Identifiable, Hashable {
    var id: Int
    var name: String
    var color: String?
    var count: Int?
}

/// GET /api/summary: what is around every screen.
struct Summary: Decodable {
    struct Counts: Decodable {
        var items: Int
        var archived: Int
        var warrantySoon: Int
        var upkeepDue: Int
        var worth: Double
    }
    struct May: Decodable {
        var add: Bool
        var editAll: Bool
    }
    var counts: Counts
    var locations: [Place]
    var labels: [ThingLabel]
    var family: [Person]
    var currency: String
    var may: May
}

struct Warranty: Decodable, Hashable {
    /// lifetime, active, soon (within 30 days) or expired
    var state: String
    var daysLeft: Int?

    var text: String {
        switch state {
        case "lifetime": return "Lifetime warranty"
        case "expired": return "Warranty ended"
        default:
            guard let d = daysLeft else { return "Under warranty" }
            if d == 0 { return "Warranty ends today" }
            if state == "soon" { return "Warranty ends in \(d) day\(d == 1 ? "" : "s")" }
            return "Under warranty"
        }
    }

    var color: Color {
        switch state {
        case "soon": return .orange
        case "expired": return .secondary
        default: return .green
        }
    }
}

struct Field: Codable, Hashable {
    var name: String
    var value: String

    init(name: String, value: String) {
        self.name = name
        self.value = value
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = (try? c.decode(String.self, forKey: .name)) ?? ""
        if let s = try? c.decode(String.self, forKey: .value) {
            value = s
        } else if let n = try? c.decode(Double.self, forKey: .value) {
            value = n == n.rounded() ? String(Int(n)) : String(n)
        } else {
            value = ""
        }
    }
}

/// A photo, the manual, the receipt, the warranty or another file of a thing.
struct ThingFile: Decodable, Identifiable, Hashable {
    var id: Int
    /// photo, manual, receipt, warranty or other
    var kind: String
    var name: String
    var mime: String
    var size: Int
    var thumb: Bool
    /// "api/items/12/files/34", below the app's base address.
    var url: String

    var isPicture: Bool { mime.hasPrefix("image/") }
    var symbol: String {
        switch kind {
        case "photo": return "photo"
        case "manual": return "book"
        case "receipt": return "receipt"
        case "warranty": return "checkmark.shield"
        default: return mime == "application/pdf" ? "doc.richtext" : "doc"
        }
    }

    static let kinds: [(key: String, label: String)] = [("photo", "Photo"), ("manual", "Manual"), ("receipt", "Receipt"),
                                                        ("warranty", "Warranty"), ("other", "Other file")]
    static func label(_ kind: String) -> String { kinds.first { $0.key == kind }?.label ?? "File" }
}

/// What a thing needs every so often (the filter changed every 3 months).
struct Upkeep: Decodable, Identifiable, Hashable {
    struct Thing: Decodable, Hashable {
        var id: Int
        var name: String
        var photo: String?
    }
    struct TaskLink: Decodable, Hashable {
        var id: String?
        var url: String?
    }
    var id: Int
    var itemId: Int
    var title: String
    var everyN: Int
    /// day, week, month or year
    var everyUnit: String
    /// "every 3 months"
    var every: String
    var nextDue: String
    var notes: String?
    var daysLeft: Int
    var task: TaskLink?
    /// GET /api/upkeep only.
    var item: Thing?

    var dueText: String {
        switch daysLeft {
        case ..<(-1): return "\(-daysLeft) days late"
        case -1: return "Due yesterday"
        case 0: return "Due today"
        case 1: return "Due tomorrow"
        case 2...14: return "Due in \(daysLeft) days"
        default: return "Due " + Day.label(nextDue)
        }
    }

    var dueColor: Color { daysLeft < 0 ? .red : daysLeft <= 7 ? .orange : .secondary }
}

/// A line in a thing's maintenance log: a repair, a service, a part.
struct LogEntry: Decodable, Identifiable, Hashable {
    var id: Int
    var itemId: Int
    var upkeepId: Int?
    var date: String
    var title: String
    var notes: String?
    var cost: Double?
    var doneBy: String?
}

struct UpkeepDone: Decodable {
    var upkeep: Upkeep
}

/// A thing: as listed (without its files, upkeep and log) or in full.
struct Thing: Decodable, Identifiable, Hashable {
    struct Where: Decodable, Hashable {
        var id: Int
        var name: String
        var path: String
    }
    var id: Int
    var name: String
    var description: String?
    var quantity: Int
    var location: Where?
    var labels: [ThingLabel]
    var people: [Person]
    var manufacturer: String?
    var modelNumber: String?
    var serialNumber: String?
    var assetId: String?
    var purchaseDate: String?
    var purchasePrice: Double?
    var warrantyExpires: String?
    var lifetimeWarranty: Bool
    var warranty: Warranty?
    var insured: Bool
    var archived: Bool
    /// The first photo's address ("api/items/12/files/34"), or nil.
    var photo: String?
    var updated: String?
    var writable: Bool
    // in full only
    var url: String?
    var purchaseFrom: String?
    var warrantyDetails: String?
    var soldDate: String?
    var soldPrice: Double?
    var soldTo: String?
    var soldNotes: String?
    var notes: String?
    var fields: [Field]?
    var files: [ThingFile]?
    var upkeep: [Upkeep]?
    var maintenance: [LogEntry]?
    var createdBy: String?
    var canLog: Bool?

    var maker: String? {
        let s = [manufacturer, modelNumber].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " ")
        return s.isEmpty ? nil : s
    }
}

enum Day {
    private static let parser: DateFormatter = {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = .current
        f.dateFormat = "yyyy-MM-dd"
        return f
    }()

    static func date(_ day: String) -> Date { parser.date(from: String(day.prefix(10))) ?? .distantPast }
    static func string(_ date: Date) -> String { parser.string(from: date) }

    /// "Sat 28 Nov", with the year when it is not this one.
    static func label(_ day: String) -> String {
        let d = date(day)
        let same = Calendar.current.isDate(d, equalTo: Date(), toGranularity: .year)
        if Calendar.current.isDateInToday(d) { return "Today" }
        if Calendar.current.isDateInYesterday(d) { return "Yesterday" }
        return d.formatted(same ? .dateTime.weekday(.abbreviated).day().month(.abbreviated) : .dateTime.day().month(.abbreviated).year())
    }

    /// "12 March 2031"
    static func long(_ day: String) -> String { date(day).formatted(.dateTime.day().month(.wide).year()) }
}

enum Money {
    static func text(_ amount: Double, _ currency: String?) -> String {
        let cents = amount != amount.rounded()
        return amount.formatted(.currency(code: currency ?? "USD").precision(.fractionLength(cents ? 2 : 0)))
    }
}

extension Color {
    /// "#2a6f97"
    init?(hex: String?) {
        guard var s = hex?.trimmingCharacters(in: .whitespaces), s.hasPrefix("#") else { return nil }
        s.removeFirst()
        guard s.count == 6, let v = UInt32(s, radix: 16) else { return nil }
        self.init(red: Double((v >> 16) & 0xff) / 255, green: Double((v >> 8) & 0xff) / 255, blue: Double(v & 0xff) / 255)
    }
}
