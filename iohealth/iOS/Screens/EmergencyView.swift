import SwiftUI
import UIKit

/// The emergency card: what someone helping you needs to know, on a wallet-size card to print (or share as a PDF),
/// cut out and fold. Front: name, date of birth, blood type, allergies, conditions, organ donation. Back: medicines,
/// doctors, people to call, health insurance. The doctors and people come from ioContact and the insurance from
/// ioDocs, read as you, so the card only shows what you see there.
struct EmergencyView: View {
    @EnvironmentObject private var model: HealthModel
    @State private var turn = 0
    @State private var problem: String?

    var body: some View {
        Page {
            if let problem { Label(problem, systemImage: "exclamationmark.triangle.fill").font(.footnote).foregroundStyle(.red) }
            Loaded(turn: turn, load: { try await $0.emergency() }) { card in
                EmergencyPage(card: card, act: act)
            }
        }
        .navigationTitle("Emergency card")
    }

    @MainActor private func act(_ work: @escaping (HealthAPI) async throws -> Void) async -> String? {
        guard let api = model.api else { return "Not signed in." }
        var failed: String?
        do {
            try await work(api)
        } catch {
            if case APIError.signedOut = error { model.failed(error) }
            failed = error.localizedDescription
        }
        problem = failed
        turn += 1
        return failed
    }
}

private struct EmergencyPage: View {
    var card: EmergencyCard
    var act: Act
    @State private var pdf: URL?
    @State private var frontFits = true
    @State private var backFits = true

    static let most = 4

    /// Everything the card shows: the PDF is made again whenever any of it changes (a doctor, a paper, an allergy's reaction...).
    static func drawn(_ c: EmergencyCard) -> String {
        [c.person.name ?? "", c.person.born ?? "", c.bloodType ?? "", c.organDonor, c.conditions, c.notes, c.printed,
         "\(c.allergies)", "\(c.medicines)", "\(c.doctors)", "\(c.contacts)", "\(c.documents)"].joined(separator: "|")
    }

    static func counts(_ card: EmergencyCard) -> String {
        let a = card.allergies.count, m = card.medicines.count
        let allergies = (a == 0 ? "No" : String(a)) + (a == 1 ? " allergy" : " allergies")
        let medicines = (m == 0 ? "no" : String(m)) + (m == 1 ? " medicine" : " medicines")
        return allergies + " and " + medicines + " on the card."
    }

    var body: some View {
        Card {
            HStack {
                Spacer(minLength: 0)
                if let pdf {
                    ShareLink(item: pdf) { Label("Share", systemImage: "square.and.arrow.up") }
                    Button { EmergencyPrint.print(pdf) } label: { Label("Print the card", systemImage: "printer") }.buttonStyle(.borderedProminent)
                }
            }
            .buttonStyle(.bordered)
            .controlSize(.small)
            Columns(minimum: 300, spacing: 10) {
                Fitted(size: CardSide.size) { CardSide(card: card, front: true) { frontFits = $0 } }
                Fitted(size: CardSide.size) { CardSide(card: card, front: false) { backFits = $0 } }
            }
            if !frontFits || !backFits {
                Text("There is more than fits on the card: what does not fit is cut off. Shorten the conditions or the note, or take some medicines off the card (on the Medicines page).")
                    .font(.footnote).foregroundStyle(.red)
            }
            Text("Printed at its real size: cut along the outer edge, fold along the middle line, and keep it with your ID.")
                .font(.caption).foregroundStyle(.secondary)
        }
        .task(id: EmergencyPage.drawn(card)) {
            pdf = EmergencyPrint.pdf(card)
        }
        Columns(minimum: 420) {
            VStack(spacing: 14) {
                AboutCard(card: card, act: act)
                Card("From the Medicines page") {
                    Text(EmergencyPage.counts(card)).font(.subheadline)
                    NavigationLink(value: Route.screen(.medicines)) { Text("Change them").font(.subheadline) }
                    Text("A medicine you take goes on the card unless you turn off “On my emergency card” on it.").font(.caption).foregroundStyle(.secondary)
                }
            }
            VStack(spacing: 14) {
                PeopleCard(card: card, act: act)
                PapersCard(card: card, act: act)
            }
        }
    }
}

/// Draws something of a fixed size at the width there is, as large as the column lets it be.
private struct Fitted<Content: View>: View {
    var size: CGSize
    var content: Content

    init(size: CGSize, @ViewBuilder content: () -> Content) {
        self.size = size
        self.content = content()
    }

    var body: some View {
        Color.clear
            .aspectRatio(size.width / size.height, contentMode: .fit)
            .overlay(alignment: .topLeading) {
                GeometryReader { geo in
                    content.frame(width: size.width, height: size.height).scaleEffect(geo.size.width / size.width, anchor: .topLeading)
                }
            }
    }
}

/// One side of the card, drawn four points to the millimetre (85.6 × 54 mm).
struct CardSide: View {
    var card: EmergencyCard
    var front: Bool
    /// Told whether everything fits on the side.
    var fits: ((Bool) -> Void)?

    static let size = CGSize(width: 342.4, height: 216)
    static let red = Color(hex: 0xc81e3a)

    private static func day(_ iso: String) -> String {
        Fmt.day(iso).map { $0.formatted(.dateTime.year().month(.abbreviated).day()) } ?? iso
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if front {
                HStack(spacing: 6) {
                    Image(systemName: "cross.fill").font(.system(size: 11, weight: .bold))
                    Text("Emergency medical information").font(.system(size: 11, weight: .bold))
                    Spacer(minLength: 0)
                }
                .foregroundStyle(.white)
                .padding(.horizontal, 12)
                .frame(height: 24)
                .background(CardSide.red)
            }
            // as the web's card (static/app.css .ec-body): what does not fit is cut off at the side's edge, and the page says so
            GeometryReader { room in
                VStack(alignment: .leading, spacing: 4.4) {
                    if front { frontBody } else { backBody }
                }
                .fixedSize(horizontal: false, vertical: true)
                .onGeometryChange(for: Bool.self, of: { $0.size.height > room.size.height + 1 }) { fits?(!$0) }
            }
            .padding(EdgeInsets(top: 8, leading: 12, bottom: 6.4, trailing: 12))
            .clipped()
        }
        .frame(width: CardSide.size.width, height: CardSide.size.height)
        // the date on the back stays in its corner, over whatever is under it (.ec-foot)
        .overlay(alignment: .bottomTrailing) {
            if !front {
                Text("Updated " + CardSide.day(card.printed)).font(.system(size: 7)).foregroundStyle(Color(white: 0.45))
                    .padding(.leading, 4).background(Color.white)
                    .padding(.trailing, 12).padding(.bottom, 4.8)
            }
        }
        .foregroundStyle(.black)
        .background(Color.white)
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(Color(white: 0.6), lineWidth: 0.8))
    }

    /// A titled part of a side: its lines close together, as the web's .ec-sec.
    private func section<Lines: View>(_ t: String, @ViewBuilder lines: () -> Lines) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(t.uppercased()).font(.system(size: 7.6, weight: .heavy)).kerning(0.4).foregroundStyle(CardSide.red)
                .frame(maxWidth: .infinity, alignment: .leading)
                .overlay(alignment: .bottom) { Rectangle().fill(Color(hex: 0xe3a1a1)).frame(height: 0.8) }
                .padding(.bottom, 1.6)
            lines()
        }
    }
    private func line(_ bold: String, _ rest: String = "", dim: String = "", bad: Bool = false) -> some View {
        (Text(bold).fontWeight(.bold) + Text(rest) + Text(dim).foregroundColor(Color(white: 0.33)))
            .font(.system(size: 9.2)).lineSpacing(0.8).foregroundStyle(bad ? CardSide.red : .black)
            .fixedSize(horizontal: false, vertical: true)
    }

    @ViewBuilder private var frontBody: some View {
        VStack(alignment: .leading, spacing: 2.4) {
            Text(card.person.name ?? "").font(.system(size: 14.8, weight: .heavy)).lineLimit(1).minimumScaleFactor(0.6)
            let facts = [card.person.born.map { "Born " + CardSide.day($0) }, (card.bloodType ?? "").isEmpty ? nil : "Blood type " + (card.bloodType ?? ""),
                         card.organDonor.isEmpty ? nil : "Organ donor: " + card.organDonor].compactMap { $0 }
            if !facts.isEmpty { Text(facts.joined(separator: "   ")).font(.system(size: 9.2)).foregroundStyle(Color(white: 0.2)) }
        }
        section("Allergies") {
            if card.allergies.isEmpty { line("", "No known allergies") }
            ForEach(card.allergies) { a in
                let more = [MedicineText.severity[a.severity]?.lowercased(), a.reaction.isEmpty ? nil : a.reaction].compactMap { $0 }.joined(separator: ": ")
                line(a.name, more.isEmpty ? "" : " (" + more + ")", bad: a.severity == "severe")
            }
        }
        if !card.conditions.isEmpty { section("Conditions") { line("", card.conditions) } }
        if !card.notes.isEmpty { section("Also") { line("", card.notes) } }
    }

    @ViewBuilder private var backBody: some View {
        let doctors = card.doctors.filter { $0.found == true }, people = card.contacts.filter { $0.found == true }
        let papers = card.documents.filter { $0.found == true }
        section("Medicines") {
            if card.medicines.isEmpty { line("", "None") }
            ForEach(card.medicines) { m in
                line(m.name, m.dose.isEmpty ? "" : " " + m.dose, dim: " " + MedicineText.howOften(times: m.times, days: m.days, asNeeded: m.asNeeded))
            }
        }
        if !doctors.isEmpty {
            section(doctors.count > 1 ? "Doctors" : "Doctor") { ForEach(doctors) { x in line(x.name ?? "", CardSide.who(x, org: true)) } }
        }
        if !people.isEmpty {
            section("In an emergency, call") { ForEach(people) { x in line(x.name ?? "", CardSide.who(x, org: false)) } }
        }
        if !papers.isEmpty {
            section("Insurance") {
                ForEach(papers) { d in
                    let title = (d.issuer ?? "").isEmpty ? (d.title ?? "") : (d.issuer ?? "")
                    let rest = ((d.number ?? "").isEmpty ? [] : [d.number ?? ""]) + (d.fields ?? []).map { $0.name + " " + $0.value }
                    line(title, rest.map { " · " + $0 }.joined())
                }
            }
        }
    }

    static func who(_ x: EmergencyCard.Who, org: Bool) -> String {
        var s = ""
        if org, let o = x.org, !o.isEmpty { s += ", " + o }
        if let r = x.relation, !r.isEmpty { s += ", " + r.lowercased() }
        if let p = x.phone, !p.isEmpty { s += " " + tel(p) }
        return s
    }
}

/// The card as a page to print: both sides at their real size, side by side, to cut out and fold.
enum EmergencyPrint {
    /// Points per millimetre on paper, against the four the card is drawn at.
    static let scale = (72 / 25.4) / 4

    private struct Sheet: View {
        var card: EmergencyCard
        var page: CGSize

        var body: some View {
            let w = CardSide.size.width * EmergencyPrint.scale, h = CardSide.size.height * EmergencyPrint.scale
            VStack(spacing: 14) {
                HStack(spacing: 0) {
                    CardSide(card: card, front: true).scaleEffect(EmergencyPrint.scale).frame(width: w, height: h)
                    Rectangle().fill(Color(white: 0.5)).frame(width: 0.5, height: h)
                    CardSide(card: card, front: false).scaleEffect(EmergencyPrint.scale).frame(width: w, height: h)
                }
                Text("Cut along the outer edge, fold along the middle line, and keep it with your ID.").font(.system(size: 9)).foregroundStyle(Color(white: 0.35))
                Spacer(minLength: 0)
            }
            .padding(.top, 60)
            .frame(width: page.width, height: page.height)
            .background(Color.white)
            .environment(\.colorScheme, .light)
        }
    }

    /// Writes the page as a PDF among the temporary files.
    @MainActor static func pdf(_ card: EmergencyCard) -> URL? {
        let letter = Locale.current.measurementSystem == .us
        let page = letter ? CGSize(width: 612, height: 792) : CGSize(width: 595, height: 842)
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("Emergency card.pdf")
        let renderer = ImageRenderer(content: Sheet(card: card, page: page))
        var made = false
        renderer.render { size, draw in
            var box = CGRect(origin: .zero, size: size)
            guard let context = CGContext(url as CFURL, mediaBox: &box, nil) else { return }
            context.beginPDFPage(nil)
            draw(context)
            context.endPDFPage()
            context.closePDF()
            made = true
        }
        return made ? url : nil
    }

    @MainActor static func print(_ url: URL) {
        // Asked for while the share sheet is still closing, the print sheet would be put on that sheet and never show,
        // and the shared controller would then ignore every later ask: wait for the closing, and clear a sheet that never showed.
        if closing() {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { print(url) }
            return
        }
        let info = UIPrintInfo(dictionary: nil)
        info.jobName = "Emergency card"
        info.outputType = .general
        let controller = UIPrintInteractionController.shared
        controller.printInfo = info
        controller.printingItem = url
        controller.dismiss(animated: false)
        controller.present(animated: true)
    }

    /// Whether a sheet on top of the app is on its way out.
    @MainActor private static func closing() -> Bool {
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
        var top = windows.first(where: \.isKeyWindow)?.rootViewController
        while let next = top?.presentedViewController {
            if next.isBeingDismissed { return true }
            top = next
        }
        return false
    }
}

/// Blood type, organ donation, conditions and a note: what the card says about you that no other page knows.
private struct AboutCard: View {
    var card: EmergencyCard
    var act: Act
    @State private var conditions = ""
    @State private var notes = ""
    @State private var filled = false

    static let blood = ["", "A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-"]

    private func save(_ fields: [String: Any]) {
        Task { _ = await act { try await $0.save(emergency: fields) } }
    }

    var body: some View {
        let k = card.kept
        Card("About you") {
            LabeledContent("Blood type") {
                Picker("Blood type", selection: Binding(get: { k.bloodType.isEmpty ? (card.bloodType ?? "") : k.bloodType }, set: { save(["bloodType": $0]) })) {
                    ForEach(AboutCard.blood, id: \.self) { b in Text(b.isEmpty ? "Not said" : b).tag(b) }
                }
                .labelsHidden()
            }
            LabeledContent("Organ donor") {
                Picker("Organ donor", selection: Binding(get: { k.organDonor }, set: { save(["organDonor": $0]) })) {
                    Text("Not said").tag("")
                    Text("Yes").tag("yes")
                    Text("No").tag("no")
                }
                .labelsHidden()
            }
            Text("Conditions").font(.caption).foregroundStyle(.secondary)
            TextField("Type 2 diabetes, asthma, pacemaker", text: $conditions, axis: .vertical).lineLimit(2...4).textFieldStyle(.roundedBorder)
            Text("Anything else").font(.caption).foregroundStyle(.secondary)
            TextField("Wears contact lenses; speaks Dutch and English", text: $notes, axis: .vertical).lineLimit(2...4).textFieldStyle(.roundedBorder)
            if conditions != k.conditions || notes != k.notes {
                Button("Save") { save(["conditions": conditions, "notes": notes]) }.buttonStyle(.borderedProminent).controlSize(.small)
            }
            if card.person.born == nil {
                Text("Your date of birth comes from the Health app on your iPhone once it has synced.").font(.caption).foregroundStyle(.secondary)
            }
        }
        .onAppear {
            if !filled {
                conditions = k.conditions
                notes = k.notes
                filled = true
            }
        }
    }
}

/// Your own card in ioContact, your doctors and the people to call.
private struct PeopleCard: View {
    var card: EmergencyCard
    var act: Act

    var body: some View {
        Card("Doctors and people to call") {
            if card.apps["iocontact"]?.on != true {
                EmptyNote("ioContact is not part of the suite: add it to put your doctor and the people to call on the card.")
            } else {
                if let p = card.problems.first(where: { $0.app == "iocontact" }) { Text(p.message).font(.caption).foregroundStyle(.red) }
                Text("You").font(.subheadline.weight(.semibold))
                if let me = card.me {
                    PickRow(text: Text(me.name).fontWeight(.semibold) + Text(" · your own card in ioContact").foregroundColor(.secondary)) {
                        Task { _ = await act { try await $0.setMe(contact: nil) } }
                    }
                } else {
                    Text("Pick your own card in ioContact: the card then carries your full name, and says what each person to call is to you (wife, son) from the relations on it.")
                        .font(.caption).foregroundStyle(.secondary)
                    ContactSearch(prompt: "Find your own card…", skip: []) { id in
                        Task { _ = await act { try await $0.setMe(contact: id) } }
                    }
                }
                picked("Doctors", "doctors", card.doctors, card.kept.doctors)
                picked("In an emergency, call", "contacts", card.contacts, card.kept.contacts)
                Text("From ioContact: the name and first phone number of each contact you pick, and for the people to call what they are to you, where your own card there says so.")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
    }

    @ViewBuilder private func picked(_ title: String, _ key: String, _ items: [EmergencyCard.Who], _ ids: [Int]) -> some View {
        Divider()
        Text(title).font(.subheadline.weight(.semibold))
        ForEach(items) { x in
            PickRow(text: PeopleCard.text(x)) {
                Task { _ = await act { try await $0.save(emergency: [key: ids.filter { $0 != x.id }]) } }
            }
        }
        if ids.count < EmergencyPage.most {
            ContactSearch(prompt: "Find a contact…", skip: ids) { id in
                Task { _ = await act { try await $0.save(emergency: [key: ids + [id]]) } }
            }
        }
    }

    static func text(_ x: EmergencyCard.Who) -> Text {
        guard x.found == true else {
            return Text(x.found == false ? "A contact you no longer see in ioContact" : "ioContact did not answer").foregroundColor(.secondary)
        }
        var rest = ""
        if let o = x.org, !o.isEmpty { rest += ", " + o }
        if let r = x.relation, !r.isEmpty { rest += ", " + r.lowercased() }
        let phone = (x.phone ?? "").isEmpty ? " · no phone number" : " · " + tel(x.phone ?? "")
        return Text(x.name ?? "").fontWeight(.semibold) + Text(rest) + Text(phone).foregroundColor(.secondary)
    }
}

/// Something picked for the card, with the button that takes it off.
private struct PickRow: View {
    var text: Text
    var remove: () -> Void

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            // on as many lines as it needs ("your own card in ioCo…" was cut off)
            text.font(.subheadline).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading)
            Button(action: remove) { Image(systemName: "xmark.circle.fill") }
                .buttonStyle(.plain).foregroundStyle(.secondary).accessibilityLabel("Take it off the card")
        }
    }
}

/// Finds a contact in ioContact by name as it is typed.
private struct ContactSearch: View {
    @EnvironmentObject private var model: HealthModel
    var prompt: String
    /// Contacts already picked.
    var skip: [Int]
    var pick: (Int) -> Void
    @State private var query = ""
    @State private var found: [EmergencyCard.Who] = []
    @State private var note: String?

    var body: some View {
        TextField(prompt, text: $query).textFieldStyle(.roundedBorder).autocorrectionDisabled()
            .task(id: query) {
                let q = query.trimmingCharacters(in: .whitespaces)
                guard !q.isEmpty, let api = model.api else {
                    found = []
                    note = nil
                    return
                }
                try? await Task.sleep(nanoseconds: 250_000_000)
                if Task.isCancelled { return }
                do {
                    found = Array(try await api.contacts(matching: q).filter { !skip.contains($0.id) }.prefix(8))
                    note = found.isEmpty ? "No contact found." : nil
                } catch {
                    if !(error is CancellationError) { note = error.localizedDescription }
                }
            }
        ForEach(found) { x in
            Button {
                query = ""
                pick(x.id)
            } label: {
                HStack {
                    (Text(x.name ?? "").fontWeight(.semibold) + Text((x.org ?? "").isEmpty ? "" : ", " + (x.org ?? ""))
                     + Text((x.phone ?? "").isEmpty ? "" : " · " + tel(x.phone ?? "")).foregroundColor(.secondary)).font(.subheadline)
                    Spacer(minLength: 8)
                    Image(systemName: "plus.circle").foregroundStyle(Palette.brand)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        if let note { Text(note).font(.caption).foregroundStyle(.secondary) }
    }
}

/// Your papers in ioDocs, health insurance first, to tick onto the card.
private struct PapersCard: View {
    var card: EmergencyCard
    var act: Act

    private func save(_ ids: [Int]) {
        Task { _ = await act { try await $0.save(emergency: ["documents": ids]) } }
    }

    var body: some View {
        let ids = card.kept.documents
        Card("Insurance") {
            if card.apps["iodocs"]?.on != true {
                EmptyNote("ioDocs is not part of the suite: add it to put your health insurance on the card.")
            } else {
                if let p = card.problems.first(where: { $0.app == "iodocs" }) { Text(p.message).font(.caption).foregroundStyle(.red) }
                Loaded(load: { try await $0.papers() }) { papers in
                    if papers.isEmpty { Text("No papers of yours in ioDocs yet.").font(.subheadline).foregroundStyle(.secondary) }
                    ForEach(papers) { d in
                        let on = ids.contains(d.id)
                        Button {
                            save(on ? ids.filter { $0 != d.id } : ids + [d.id])
                        } label: {
                            HStack(alignment: .firstTextBaseline) {
                                Image(systemName: on ? "checkmark.circle.fill" : "circle").foregroundStyle(on ? Palette.brand : Color.secondary)
                                (Text(d.title ?? "").fontWeight(.semibold) + Text(PapersCard.detail(d)).foregroundColor(.secondary)).font(.subheadline)
                                Spacer(minLength: 8)
                                if d.suggested == true { Badge("health") }
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .disabled(!on && ids.count >= EmergencyPage.most)
                    }
                    ForEach(card.documents.filter { gone in gone.found != true && !papers.contains { $0.id == gone.id } }) { d in
                        PickRow(text: Text("A paper you no longer see in ioDocs").foregroundColor(.secondary)) { save(ids.filter { $0 != d.id }) }
                    }
                }
                Text("Your papers in ioDocs, health insurance first. The card shows the insurer, the number and the first details of each one you tick.")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
    }

    static func detail(_ d: EmergencyCard.Paper) -> String {
        let parts = [d.issuer ?? "", d.number ?? ""].filter { !$0.isEmpty }
        return parts.isEmpty ? "" : " · " + parts.joined(separator: " · ")
    }
}

/// A phone number kept on one line (.ec-tel): its spaces don't break.
private func tel(_ p: String) -> String { p.replacingOccurrences(of: " ", with: "\u{00A0}") }
