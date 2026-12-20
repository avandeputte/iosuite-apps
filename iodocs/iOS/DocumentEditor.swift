import SwiftUI

/// A new document typed in, or a change to one: its kind, title, number, dates, reminder, whose it is, who sees it,
/// notes and its own fields.
struct DocumentEditor: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    /// nil: a new one.
    let document: Document?
    var person: Int?
    var kind: String?
    let onSaved: (Document) -> Void

    @State private var title = ""
    @State private var kindKey = "other"
    @State private var number = ""
    @State private var issuer = ""
    @State private var country = ""
    @State private var issued: Date?
    @State private var expires: Date?
    /// usual: the kind's; none; days: `days` before
    @State private var remind = "usual"
    @State private var days = 30
    @State private var people: Set<Int> = []
    @State private var visibility = "people"
    @State private var notes = ""
    @State private var fields: [Field] = []
    @State private var filled = false
    @State private var working = false
    @State private var failure: String?

    private var usual: Int? { model.kind(kindKey)?.remind }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("Kind", selection: $kindKey) {
                        ForEach(model.kinds) { k in Label(k.label, systemImage: k.symbol).tag(k.key) }
                    }
                    FieldRow(title: "Title", text: $title, prompt: "Ava’s passport")
                }
                Section {
                    FieldRow(title: "Number", text: $number).textInputAutocapitalization(.characters).autocorrectionDisabled()
                    FieldRow(title: "Issued by", text: $issuer)
                    FieldRow(title: "Country", text: $country)
                    OptionalDate(title: "Issued", date: $issued)
                    OptionalDate(title: "Expires", date: $expires)
                }
                if expires != nil {
                    Section {
                        Picker("Reminder", selection: $remind) {
                            Text(usual.map { "The usual: \($0) days before" } ?? "The usual: none").tag("usual")
                            Text("Days before…").tag("days")
                            Text("None").tag("none")
                        }
                        if remind == "days" {
                            Stepper("\(days) days before", value: $days, in: 1...1000, step: days >= 60 ? 30 : 7)
                        }
                    } footer: {
                        Text("Shown in To renew from then on, and in the morning notification on the web.")
                    }
                }
                Section {
                    if model.family.isEmpty {
                        Text("No family yet: a suite admin makes it on the web.").foregroundStyle(.secondary)
                    }
                    ForEach(model.family) { p in
                        Button {
                            if people.contains(p.id) { people.remove(p.id) } else { people.insert(p.id) }
                        } label: {
                            HStack(spacing: 10) {
                                PersonBadge(person: p)
                                Text(p.displayName).foregroundStyle(.primary)
                                Spacer()
                                if people.contains(p.id) { Image(systemName: "checkmark").foregroundStyle(.tint) }
                            }
                        }
                        .tint(.primary)
                    }
                } header: {
                    Text("Whose")
                } footer: {
                    Text("None ticked: the household’s own papers (the home insurance).")
                }
                Section {
                    Picker("Who sees it", selection: $visibility) {
                        ForEach(Visibility.allCases) { v in Text(v.label).tag(v.rawValue) }
                    }
                } footer: {
                    Text(Visibility(rawValue: visibility)?.hint ?? "")
                }
                Section("Notes") {
                    TextField("Notes", text: $notes, axis: .vertical).lineLimit(2...8)
                }
                Section {
                    ForEach($fields.indices, id: \.self) { i in
                        HStack {
                            TextField("Name", text: $fields[i].name).frame(maxWidth: 130)
                            TextField("Value", text: $fields[i].value)
                        }
                    }
                    .onDelete { fields.remove(atOffsets: $0) }
                    Button { fields.append(Field(name: "", value: "")) } label: { Label("Add a field", systemImage: "plus") }
                } header: {
                    Text("Own fields")
                } footer: {
                    Text("A policy’s deductible, the agent’s phone.")
                }
                if let failure { Section { Text(failure).foregroundStyle(.red).font(.callout) } }
            }
            .navigationTitle(document == nil ? "New document" : "Edit")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(document == nil ? "Add" : "Save") { save() }.disabled(working) }
            }
            .onAppear(perform: fill)
        }
    }

    private func fill() {
        guard !filled else { return }
        filled = true
        guard let d = document else {
            kindKey = kind ?? "passport"
            if let person { people = [person] }
            return
        }
        title = d.title
        kindKey = d.kind
        number = d.number ?? ""
        issuer = d.issuer ?? ""
        country = d.country ?? ""
        issued = d.issuedOn.map(Day.date)
        expires = d.expiresOn.map(Day.date)
        switch d.remindDays {
        case nil: remind = "usual"
        case 0: remind = "none"
        case let n?: remind = "days"; days = n
        }
        people = Set(d.people.map(\.id))
        visibility = d.visibility
        notes = d.notes ?? ""
        fields = d.fields
    }

    private func save() {
        guard let api = model.api else { return }
        var b: [String: Any] = [
            "kind": kindKey,
            "number": number.trimmingCharacters(in: .whitespaces),
            "issuer": issuer.trimmingCharacters(in: .whitespaces),
            "country": country.trimmingCharacters(in: .whitespaces),
            "issuedOn": issued.map(Day.string) ?? "",
            "expiresOn": expires.map(Day.string) ?? "",
            "remindDays": remind == "usual" ? "" : remind == "none" ? 0 : days,
            "people": Array(people),
            "visibility": visibility,
            "notes": notes,
            "fields": fields.filter { !$0.name.trimmingCharacters(in: .whitespaces).isEmpty }.map { ["name": $0.name, "value": $0.value] },
        ]
        let t = title.trimmingCharacters(in: .whitespaces)
        if !t.isEmpty || document != nil { b["title"] = t.isEmpty ? (model.kind(kindKey)?.label ?? "Document") : t }
        working = true
        failure = nil
        Task {
            defer { working = false }
            do {
                let d: Document
                if let document { d = try await api.change(document.id, b) } else { d = try await api.add(b) }
                onSaved(d)
                dismiss()
            } catch {
                if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
            }
        }
    }
}

/// A text field with its name before it, so a filled-in field still says what it is.
struct FieldRow: View {
    let title: String
    @Binding var text: String
    var prompt = ""

    var body: some View {
        LabeledContent(title) {
            TextField(title, text: $text, prompt: Text(prompt)).multilineTextAlignment(.trailing)
        }
    }
}
