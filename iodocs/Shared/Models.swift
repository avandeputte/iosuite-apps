import Foundation
import SwiftUI

// What ioDocs' API answers (iodocs/api.py and iodocs/model.py in the server). Days are YYYY-MM-DD.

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
    /// How many documents you see are theirs (GET /api/summary only).
    var count: Int?

    var first: String { displayName.split(separator: " ").first.map(String.init) ?? displayName }
}

/// A kind of document, with the days before it expires that its reminder goes by default (nil: it does not expire).
struct Kind: Decodable, Identifiable, Hashable {
    var key: String
    var label: String
    var plural: String
    var remind: Int?
    var icon: String?
    var id: String { key }

    /// The web app's icon, as an SF Symbol.
    var symbol: String { Kind.symbol(icon) }

    static func symbol(_ icon: String?) -> String {
        switch icon {
        case "passport": return "book.closed"
        case "badge": return "person.text.rectangle"
        case "car": return "car"
        case "plane": return "airplane"
        case "home": return "house"
        case "shield": return "checkmark.shield"
        case "health": return "cross.case"
        case "cert": return "rosette"
        case "gavel": return "building.columns"
        case "receipt": return "doc.plaintext"
        case "school": return "graduationcap"
        case "card": return "creditcard"
        default: return "doc"
        }
    }
}

/// GET /api/summary: what is around every screen.
struct Summary: Decodable {
    struct Counts: Decodable {
        var documents: Int
        var soon: Int
        var expired: Int
        var archived: Int
        var kinds: [String: Int]
    }
    struct Reads: Decodable {
        var ocr: Bool?
        var barcodes: Bool?
    }
    struct May: Decodable {
        var add: Bool
        var editAll: Bool
    }
    var counts: Counts
    var family: [Person]
    var kinds: [Kind]
    var reads: Reads?
    var may: May

    /// Expired, or within their reminder.
    var toRenew: Int { counts.soon + counts.expired }
}

/// When a document expires, as the server sees it today.
struct Expiry: Decodable, Hashable {
    var on: String
    var days: Int
    /// expired, soon (within its reminder) or ok
    var state: String
    var remindFrom: String?

    var color: Color {
        switch state {
        case "expired": return .red
        case "soon": return .orange
        default: return .secondary
        }
    }

    /// "Expired 3 days ago", "Expires in 40 days", "Expires 12 Mar 2031".
    var text: String {
        switch days {
        case ..<(-1): return "Expired \(Day.ago(-days)) ago"
        case -1: return "Expired yesterday"
        case 0: return "Expires today"
        case 1: return "Expires tomorrow"
        case 2...60: return "Expires in \(days) days"
        default: return "Expires " + Day.long(on)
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

/// A scan, a photo or a PDF of a document, with what was read off it.
struct DocFile: Decodable, Identifiable, Hashable {
    var id: Int
    var name: String
    var mime: String
    var size: Int
    /// It has a small picture (size=small).
    var thumb: Bool
    /// "api/documents/12/files/34", below the app's base address.
    var url: String
    var added: String?
    var read: String?
    var hasText: Bool?

    var isPicture: Bool { mime.hasPrefix("image/") }
    var isPDF: Bool { mime == "application/pdf" }
    var canRead: Bool { isPicture || isPDF }
    var symbol: String { isPDF ? "doc.richtext" : isPicture ? "photo" : "doc" }
}

struct Renewed: Decodable, Hashable, Identifiable {
    var id: Int
    var title: String
    var expiresOn: String?
}

/// A document: as listed (without notes, files and renews) or in full.
struct Document: Decodable, Identifiable, Hashable {
    var id: Int
    var title: String
    var kind: String
    var kindLabel: String
    var number: String?
    var issuer: String?
    var country: String?
    var issuedOn: String?
    var expiresOn: String?
    /// Days before it expires that the reminder goes: nil for the kind's usual (remindDefault), 0 for none.
    var remindDays: Int?
    var remindDefault: Int?
    var expiry: Expiry?
    /// family, people or private
    var visibility: String
    var archived: Bool
    var renewedBy: Int?
    var people: [Person]
    var fields: [Field]
    /// The first picture's address ("api/documents/12/files/34"), or nil.
    var cover: String?
    var writable: Bool
    var mine: Bool?
    var created: String?
    var updated: String?
    var notes: String?
    var files: [DocFile]?
    var renews: [Renewed]?

    var whose: String {
        people.isEmpty ? "The household's" : ListFormatter.localizedString(byJoining: people.map(\.first))
    }

    var visibilityText: String { Visibility(rawValue: visibility)?.label ?? visibility }
}

enum Visibility: String, CaseIterable, Identifiable {
    case family, people, `private`
    var id: String { rawValue }
    var label: String {
        switch self {
        case .family: return "The family"
        case .people: return "Its people and the grown-ups"
        case .private: return "Private"
        }
    }
    var hint: String {
        switch self {
        case .family: return "Everyone with a role in ioDocs."
        case .people: return "The people it is for, whoever added it, and the editors and admins."
        case .private: return "Only the people it is for and whoever added it, not even an admin."
        }
    }
}

/// What a scan said: filled in where the document said nothing, and what it says otherwise, to take or leave.
struct ReadAnswer: Decodable {
    struct Differs: Decodable, Hashable, Identifiable {
        var field: String
        var label: String
        var value: AnyValue
        var shown: String?
        var current: AnyValue?
        var id: String { field }
    }
    var file: DocFile?
    var filled: [String]?
    var differs: [Differs]?
    var error: String?
}

/// A string or a number, as JSON has it.
struct AnyValue: Decodable, Hashable {
    var text: String
    var json: Any { text }

    init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        if let s = try? c.decode(String.self) { text = s }
        else if let n = try? c.decode(Int.self) { text = String(n) }
        else if let d = try? c.decode(Double.self) { text = String(d) }
        else { text = "" }
    }

    static func == (a: AnyValue, b: AnyValue) -> Bool { a.text == b.text }
    func hash(into h: inout Hasher) { h.combine(text) }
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

    /// "12 March 2031"
    static func long(_ day: String) -> String { date(day).formatted(.dateTime.day().month(.wide).year()) }

    /// "3 days", "5 months", "2 years"
    static func ago(_ days: Int) -> String {
        if days < 60 { return "\(days) days" }
        if days < 730 { return "\(days / 30) months" }
        return "\(days / 365) years"
    }
}

extension Color {
    /// "#a03a6a"
    init?(hex: String?) {
        guard var s = hex?.trimmingCharacters(in: .whitespaces), s.hasPrefix("#") else { return nil }
        s.removeFirst()
        guard s.count == 6, let v = UInt32(s, radix: 16) else { return nil }
        self.init(red: Double((v >> 16) & 0xff) / 255, green: Double((v >> 8) & 0xff) / 255, blue: Double(v & 0xff) / 255)
    }
}
