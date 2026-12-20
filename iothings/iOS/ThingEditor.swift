import PhotosUI
import SwiftUI

/// A new thing, or a change to one: what it is, where, whose, its labels, purchase and warranty, sale, notes and own fields.
struct ThingEditor: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    /// nil: a new one.
    let thing: Thing?
    var place: Int?
    let onSaved: (Thing) -> Void

    @State private var name = ""
    @State private var description = ""
    @State private var quantity = 1
    @State private var location: Int?
    @State private var labels: Set<Int> = []
    @State private var newLabels = ""
    @State private var people: Set<Int> = []
    @State private var manufacturer = ""
    @State private var modelNumber = ""
    @State private var serialNumber = ""
    @State private var assetId = ""
    @State private var url = ""
    @State private var bought: Date?
    @State private var price = ""
    @State private var from = ""
    @State private var warrantyEnds: Date?
    @State private var lifetime = false
    @State private var warrantyDetails = ""
    @State private var insured = false
    @State private var archived = false
    @State private var sold: Date?
    @State private var soldPrice = ""
    @State private var soldTo = ""
    @State private var notes = ""
    @State private var fields: [Field] = []
    @State private var photo: UIImage?
    @State private var takingPhoto = false
    @State private var picked: PhotosPickerItem?
    @State private var addingPlace = false
    @State private var filled = false
    @State private var working = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Name", text: $name)
                    TextField("Description", text: $description, axis: .vertical).lineLimit(1...4)
                    Stepper("How many: \(quantity)", value: $quantity, in: 0...100_000)
                }
                if thing == nil {
                    Section("Photo") {
                        if let photo {
                            Image(uiImage: photo).resizable().scaledToFit().frame(maxHeight: 180).frame(maxWidth: .infinity)
                            Button("No photo", role: .destructive) { self.photo = nil }
                        } else {
                            if CameraPicker.available {
                                Button { takingPhoto = true } label: { SwiftUI.Label("Take a photo", systemImage: "camera") }
                            }
                            PhotosPicker(selection: $picked, matching: .images) {
                                SwiftUI.Label("Choose a photo", systemImage: "photo")
                            }
                        }
                    }
                }
                Section {
                    Picker("Where", selection: $location) {
                        Text("Nowhere in particular").tag(Int?.none)
                        ForEach(model.places) { p in Text(p.path).tag(Optional(p.id)) }
                    }
                    .pickerStyle(.navigationLink)
                    if model.mayAdd {
                        Button { addingPlace = true } label: { SwiftUI.Label("New place…", systemImage: "plus") }
                    }
                }
                if !model.family.isEmpty {
                    Section("Whose") {
                        ForEach(model.family) { p in
                            Button { toggle(&people, p.id) } label: {
                                HStack(spacing: 10) {
                                    PersonBadge(person: p)
                                    Text(p.displayName).foregroundStyle(.primary)
                                    Spacer()
                                    if people.contains(p.id) { Image(systemName: "checkmark").foregroundStyle(.tint) }
                                }
                            }
                            .tint(.primary)
                        }
                    }
                }
                Section {
                    ForEach(model.labels) { l in
                        Button { toggle(&labels, l.id) } label: {
                            HStack {
                                Circle().fill(Color(hex: l.color) ?? .gray).frame(width: 10, height: 10)
                                Text(l.name).foregroundStyle(.primary)
                                Spacer()
                                if labels.contains(l.id) { Image(systemName: "checkmark").foregroundStyle(.tint) }
                            }
                        }
                        .tint(.primary)
                    }
                    TextField("New labels: tools, garden", text: $newLabels).textInputAutocapitalization(.never)
                } header: {
                    Text("Labels")
                } footer: {
                    Text("Commas between new labels.")
                }
                Section("Details") {
                    FieldRow(title: "Made by", text: $manufacturer)
                    FieldRow(title: "Model", text: $modelNumber).autocorrectionDisabled()
                    FieldRow(title: "Serial number", text: $serialNumber).autocorrectionDisabled().textInputAutocapitalization(.characters)
                    FieldRow(title: "Asset id", text: $assetId).autocorrectionDisabled()
                    FieldRow(title: "Web page", text: $url, prompt: "https://").keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                }
                Section("Bought") {
                    OptionalDate(title: "On", date: $bought)
                    FieldRow(title: quantity > 1 ? "Price, each" : "Price", text: $price, prompt: model.currency).keyboardType(.decimalPad)
                    FieldRow(title: "From", text: $from, prompt: "The shop")
                }
                Section("Warranty") {
                    Toggle("For life", isOn: $lifetime)
                    if !lifetime { OptionalDate(title: "Ends", date: $warrantyEnds) }
                    TextField("Details", text: $warrantyDetails, axis: .vertical).lineLimit(1...4)
                    Toggle("Insured", isOn: $insured)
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
                    Button { fields.append(Field(name: "", value: "")) } label: { SwiftUI.Label("Add a field", systemImage: "plus") }
                } header: {
                    Text("Own fields")
                }
                if thing != nil {
                    Section {
                        Toggle("Archived: sold or gone", isOn: $archived)
                        if archived {
                            OptionalDate(title: "Sold on", date: $sold)
                            FieldRow(title: "Sold for", text: $soldPrice, prompt: model.currency).keyboardType(.decimalPad)
                            FieldRow(title: "Sold to", text: $soldTo)
                        }
                    }
                }
                if let failure { Section { Text(failure).foregroundStyle(.red).font(.callout) } }
            }
            .navigationTitle(thing == nil ? "New thing" : "Edit")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(thing == nil ? "Add" : "Save") { save() }
                        .disabled(working || name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
            .onAppear(perform: fill)
            .fullScreenCover(isPresented: $takingPhoto) {
                CameraPicker { photo = $0 }.ignoresSafeArea()
            }
            .onChange(of: picked) { _, item in
                guard let item else { return }
                picked = nil
                Task {
                    if let data = try? await item.loadTransferable(type: Data.self), let image = UIImage(data: data) { photo = image }
                }
            }
            .sheet(isPresented: $addingPlace) {
                PlaceEditor(parent: location) { p in location = p.id }
            }
        }
    }

    private func toggle(_ set: inout Set<Int>, _ id: Int) {
        if set.contains(id) { set.remove(id) } else { set.insert(id) }
    }

    private static func amount(_ v: Double?) -> String {
        guard let v else { return "" }
        return v == v.rounded() ? String(Int(v)) : String(format: "%.2f", v)
    }

    private func fill() {
        guard !filled else { return }
        filled = true
        guard let t = thing else {
            location = place
            return
        }
        name = t.name
        description = t.description ?? ""
        quantity = t.quantity
        location = t.location?.id
        labels = Set(t.labels.map(\.id))
        people = Set(t.people.map(\.id))
        manufacturer = t.manufacturer ?? ""
        modelNumber = t.modelNumber ?? ""
        serialNumber = t.serialNumber ?? ""
        assetId = t.assetId ?? ""
        url = t.url ?? ""
        bought = t.purchaseDate.map(Day.date)
        price = ThingEditor.amount(t.purchasePrice)
        from = t.purchaseFrom ?? ""
        warrantyEnds = t.warrantyExpires.map(Day.date)
        lifetime = t.lifetimeWarranty
        warrantyDetails = t.warrantyDetails ?? ""
        insured = t.insured
        archived = t.archived
        sold = t.soldDate.map(Day.date)
        soldPrice = ThingEditor.amount(t.soldPrice)
        soldTo = t.soldTo ?? ""
        notes = t.notes ?? ""
        fields = t.fields ?? []
    }

    private func save() {
        guard let api = model.api else { return }
        let typed = newLabels.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        var b: [String: Any] = [
            "name": name.trimmingCharacters(in: .whitespaces),
            "description": description,
            "quantity": quantity,
            "locationId": location.map { $0 as Any } ?? NSNull(),
            "labels": labels.map { $0 as Any } + typed.map { $0 as Any },
            "people": Array(people),
            "manufacturer": manufacturer,
            "modelNumber": modelNumber,
            "serialNumber": serialNumber,
            "assetId": assetId,
            "url": url.trimmingCharacters(in: .whitespaces),
            "purchaseDate": bought.map(Day.string) ?? "",
            "purchasePrice": price.replacingOccurrences(of: " ", with: ""),
            "purchaseFrom": from,
            "warrantyExpires": lifetime ? "" : warrantyEnds.map(Day.string) ?? "",
            "lifetimeWarranty": lifetime,
            "warrantyDetails": warrantyDetails,
            "insured": insured,
            "notes": notes,
            "fields": fields.filter { !$0.name.trimmingCharacters(in: .whitespaces).isEmpty }.map { ["name": $0.name, "value": $0.value] },
        ]
        if thing != nil {
            b["archived"] = archived
            b["soldDate"] = archived ? sold.map(Day.string) ?? "" : ""
            b["soldPrice"] = archived ? soldPrice.replacingOccurrences(of: " ", with: "") : ""
            b["soldTo"] = archived ? soldTo : ""
        }
        working = true
        failure = nil
        let image = photo
        Task {
            defer { working = false }
            do {
                let t: Thing
                if let thing { t = try await api.change(thing.id, b) } else { t = try await api.add(b) }
                if let image, let jpeg = image.jpeg(side: 2400, quality: 0.85) {
                    _ = try? await api.addFile(t.id, data: jpeg, mime: "image/jpeg", ext: "jpg", kind: "photo")
                }
                if !typed.isEmpty { await model.refresh() }
                onSaved(t)
                dismiss()
            } catch {
                if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
            }
        }
    }
}

/// What a thing needs every so often: what, how often, and when next.
struct UpkeepEditor: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let item: Int
    /// nil: a new one.
    let upkeep: Upkeep?
    let onSaved: (Upkeep) -> Void

    @State private var title = ""
    @State private var everyN = 3
    @State private var unit = "month"
    @State private var next = Date()
    @State private var notes = ""
    @State private var filled = false
    @State private var working = false
    @State private var failure: String?

    private static let units = [("day", "days"), ("week", "weeks"), ("month", "months"), ("year", "years")]

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("What (change the filter)", text: $title)
                }
                Section("How often") {
                    Stepper("Every \(everyN)", value: $everyN, in: 1...365)
                    Picker("Unit", selection: $unit) {
                        ForEach(UpkeepEditor.units, id: \.0) { u in Text(everyN == 1 ? u.0 : u.1).tag(u.0) }
                    }
                    .pickerStyle(.segmented)
                    DatePicker("Next", selection: $next, displayedComponents: .date)
                }
                Section("Notes") {
                    TextField("The filter's size, where to buy it", text: $notes, axis: .vertical).lineLimit(1...5)
                }
                if let failure { Section { Text(failure).foregroundStyle(.red).font(.callout) } }
            }
            .navigationTitle(upkeep == nil ? "New upkeep" : "Upkeep")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(upkeep == nil ? "Add" : "Save") { save() }
                        .disabled(working || title.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
            .onAppear {
                guard !filled else { return }
                filled = true
                if let k = upkeep {
                    title = k.title
                    everyN = k.everyN
                    unit = k.everyUnit
                    next = Day.date(k.nextDue)
                    notes = k.notes ?? ""
                }
            }
        }
    }

    private func save() {
        guard let api = model.api else { return }
        let b: [String: Any] = ["title": title.trimmingCharacters(in: .whitespaces), "everyN": everyN, "everyUnit": unit,
                                "nextDue": Day.string(next), "notes": notes]
        working = true
        Task {
            defer { working = false }
            do {
                let k: Upkeep
                if let upkeep { k = try await api.changeUpkeep(upkeep.id, b) } else { k = try await api.addUpkeep(item, b) }
                onSaved(k)
                dismiss()
            } catch {
                if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
            }
        }
    }
}

/// An upkeep was done: a line in the thing's log, and the upkeep moves on to its next day.
struct DoneSheet: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let upkeep: Upkeep
    let onDone: (Upkeep) -> Void

    @State private var on = Date()
    @State private var cost = ""
    @State private var by = ""
    @State private var notes = ""
    @State private var working = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    DatePicker("Done on", selection: $on, in: ...Date(), displayedComponents: .date)
                    FieldRow(title: "Cost", text: $cost, prompt: model.currency).keyboardType(.decimalPad)
                    FieldRow(title: "Done by", text: $by, prompt: "Who")
                    TextField("Notes", text: $notes, axis: .vertical).lineLimit(1...4)
                } header: {
                    Text(upkeep.item.map { "\(upkeep.title) · \($0.name)" } ?? upkeep.title)
                } footer: {
                    Text("It goes in the maintenance log, and the next one is counted from that day.")
                }
                if let failure { Section { Text(failure).foregroundStyle(.red).font(.callout) } }
            }
            .navigationTitle("Mark as done")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Done") { save() }.disabled(working) }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func save() {
        guard let api = model.api else { return }
        var b: [String: Any] = ["date": Day.string(on)]
        let c = cost.replacingOccurrences(of: " ", with: "")
        if !c.isEmpty { b["cost"] = c }
        if !by.trimmingCharacters(in: .whitespaces).isEmpty { b["doneBy"] = by }
        if !notes.trimmingCharacters(in: .whitespaces).isEmpty { b["notes"] = notes }
        working = true
        Task {
            defer { working = false }
            do {
                onDone(try await api.done(upkeep.id, b))
                dismiss()
            } catch {
                if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
            }
        }
    }
}

/// A line in a thing's maintenance log: a repair, a service, a part.
struct LogEditor: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let item: Int
    let onSaved: () -> Void

    @State private var title = ""
    @State private var on = Date()
    @State private var cost = ""
    @State private var by = ""
    @State private var notes = ""
    @State private var working = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("What was done (new battery)", text: $title)
                    DatePicker("On", selection: $on, in: ...Date(), displayedComponents: .date)
                    FieldRow(title: "Cost", text: $cost, prompt: model.currency).keyboardType(.decimalPad)
                    FieldRow(title: "Done by", text: $by, prompt: "Who")
                    TextField("Notes", text: $notes, axis: .vertical).lineLimit(1...4)
                }
                if let failure { Section { Text(failure).foregroundStyle(.red).font(.callout) } }
            }
            .navigationTitle("Maintenance")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Add") { save() }.disabled(working || title.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
        }
    }

    private func save() {
        guard let api = model.api else { return }
        var b: [String: Any] = ["title": title.trimmingCharacters(in: .whitespaces), "date": Day.string(on)]
        let c = cost.replacingOccurrences(of: " ", with: "")
        if !c.isEmpty { b["cost"] = c }
        if !by.trimmingCharacters(in: .whitespaces).isEmpty { b["doneBy"] = by }
        if !notes.trimmingCharacters(in: .whitespaces).isEmpty { b["notes"] = notes }
        working = true
        Task {
            defer { working = false }
            do {
                _ = try await api.log(item, b)
                onSaved()
                dismiss()
            } catch {
                if case APIError.signedOut = error { model.failed(error) } else { failure = error.localizedDescription }
            }
        }
    }
}

/// A day that may be none: "None" until a day is picked, with a way back to none.
struct OptionalDate: View {
    let title: String
    @Binding var date: Date?

    var body: some View {
        if let d = date {
            HStack {
                DatePicker(title, selection: Binding(get: { d }, set: { date = $0 }), displayedComponents: .date)
                Button { date = nil } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("No day")
            }
        } else {
            Button { date = Date() } label: {
                LabeledContent(title) { Text("None").foregroundStyle(.secondary) }
            }
            .foregroundStyle(.primary)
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
