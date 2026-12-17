import SwiftUI

/// Sending Health data from this iPhone: the switch of this device, what is sent, and how the last sync went.
struct SyncView: View {
    @EnvironmentObject private var engine: SyncEngine
    @EnvironmentObject private var model: HealthModel
    @State private var enabledTypes = TypeSelection.allIDs.filter(TypeSelection.isEnabled).count

    var body: some View {
        List {
            if SyncEngine.deviceCanSync {
                Section {
                    Toggle("Sync from this iPhone", isOn: $engine.syncHere)
                        .onChange(of: engine.syncHere) { _, on in
                            if on && engine.authorized && engine.autoSync {
                                BackgroundSync.start(store: engine.reader.store)
                            } else if !on {
                                BackgroundSync.stop(store: engine.reader.store)
                            }
                        }
                } footer: {
                    Text("With the app on several iPhones, leave this on for one of them and turn it off on the others. A device where it is off sends nothing, by itself or by hand, and shows what the other one sent.")
                }
            } else {
                Section {
                    Label("Health data is sent by your iPhone", systemImage: "iphone")
                } footer: {
                    Text("This device shows what your iPhone sent to the server. Open ioHealth on the iPhone to sync.")
                }
            }

            Section("Last sync") {
                if engine.syncsHere { status }
                if let l = model.lastSync {
                    LabeledContent("On the server") {
                        VStack(alignment: .trailing) {
                            Text(Date(timeIntervalSince1970: l.at), format: .dateTime.day().month().hour().minute())
                            if !l.device.isEmpty { Text("from \(l.device)").font(.caption).foregroundStyle(.secondary) }
                        }
                    }
                } else if !engine.syncsHere {
                    Text("Nothing was sent yet.").foregroundStyle(.secondary)
                }
            }

            if engine.syncsHere {
                if !engine.authorized {
                    Section {
                        Button("Allow access to Health data") { Task { await engine.authorize() } }
                            .disabled(engine.state == .authorizing)
                    } footer: {
                        Text("Turn on every category on the next screen so the full history can be sent. Nothing leaves your phone except to your own server.")
                    }
                }

                Section {
                    Button("Sync now") {
                        Task { await engine.syncNow(trigger: .manual, deadline: nil) }
                    }
                    .disabled(engine.isRunning)
                    Toggle("Sync automatically", isOn: $engine.autoSync)
                        .onChange(of: engine.autoSync) { _, on in
                            if on { BackgroundSync.start(store: engine.reader.store) } else { BackgroundSync.stop(store: engine.reader.store) }
                        }
                    if let date = engine.lastSynced {
                        LabeledContent("Last synced from here") {
                            VStack(alignment: .trailing) {
                                Text(date, format: .dateTime.day().month().hour().minute())
                                if let t = engine.lastTrigger { Text(label(for: t)).font(.caption).foregroundStyle(.secondary) }
                            }
                        }
                    }
                } footer: {
                    Text("When on, the app syncs as soon as you open it, and iOS also wakes it in the background when new Health data arrives (roughly hourly, only while the phone is unlocked). If the server can't be reached, nothing is lost and the next sync catches up.")
                }

                Section {
                    NavigationLink {
                        DataTypesView(store: engine.reader.store) {
                            enabledTypes = TypeSelection.allIDs.filter(TypeSelection.isEnabled).count
                            if engine.autoSync { BackgroundSync.restart(store: engine.reader.store) }
                        }
                    } label: {
                        LabeledContent("Data types", value: "\(enabledTypes) of \(TypeSelection.allIDs.count) on")
                    }
                } footer: {
                    Text("Pick what gets synced. Switching a type off stops sending it; what was already sent stays on the server.")
                }

                Section {
                    Toggle("Send everything again", isOn: $engine.fullResync)
                } footer: {
                    Text("Normally only new or changed data is sent. Turn this on for a new or emptied database on the server.")
                }
            }
        }
        .navigationTitle("Sync")
    }

    private func label(for t: SyncEngine.Trigger) -> String {
        switch t {
        case .manual: return "started by you"
        case .launch: return "on opening the app"
        case .healthKit: return "in the background (new Health data)"
        case .backgroundRefresh: return "in the background (refresh)"
        }
    }

    @ViewBuilder private var status: some View {
        switch engine.state {
        case .idle: Text("Ready").foregroundStyle(.secondary)
        case .authorizing: Text("Waiting for Health permission…")
        case .syncing:
            VStack(alignment: .leading) {
                HStack { ProgressView(); Text("Reading \(engine.currentType)…") }
                Text("\(engine.sentCount.formatted()) items sent").font(.footnote).foregroundStyle(.secondary).monospacedDigit()
            }
        case .done(let n):
            Label("Done. \(n.formatted()) items sent.", systemImage: "checkmark.circle.fill").foregroundStyle(.green)
        case .paused(let n):
            Label("Sent \(n.formatted()) items before iOS ended the background window; the rest goes next time.", systemImage: "pause.circle.fill")
                .foregroundStyle(.orange)
        case .failed(let m):
            Label(m, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red)
        }
    }
}
