import Core
import CoreLocation
import SwiftUI

struct CarsView: View {
    @Environment(Garage.self) private var garage
    @State private var adding = false
    @State private var newName = ""

    private var cars: [CarNow] {
        garage.cars.sorted { ($0.parking?.at ?? 0) > ($1.parking?.at ?? 0) }
    }

    var body: some View {
        NavigationStack {
            List(cars, id: \.car.id) { now in
                NavigationLink(value: now.car.id) { CarRow(now: now) }
            }
            .overlay {
                if garage.cars.isEmpty {
                    ContentUnavailableView {
                        Label("Aparca y olvídate", systemImage: "parkingsign.circle")
                    } description: {
                        Text("Apunta dónde dejas cada coche. Sin cuenta: los datos se quedan en tu iPhone.")
                    } actions: {
                        Button("Añadir mi coche") { adding = true }.buttonStyle(.borderedProminent)
                    }
                }
            }
            .navigationTitle("Mis coches")
            .navigationDestination(for: String.self) { id in
                if let now = garage.cars.first(where: { $0.car.id == id }) { CarView(now: now) }
            }
            .toolbar {
                Button("Añadir coche", systemImage: "plus") { adding = true }
            }
            .alert("¿Cómo se llama tu coche?", isPresented: $adding) {
                TextField("Nombre", text: $newName)
                Button("Añadir") {
                    let name = newName
                    newName = ""
                    Task { _ = await garage.addCar(name) }
                }
                .disabled(newName.trimmingCharacters(in: .whitespaces).isEmpty)
                Button("Cancelar", role: .cancel) {}
            }
        }
    }
}

struct CarRow: View {
    let now: CarNow

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(now.car.name).font(.headline)
            Whereabouts(now: now)
        }
    }
}

/// Dónde está, desde cuándo y si hay dudas.
struct Whereabouts: View {
    let now: CarNow

    var body: some View {
        if let parking = now.parking {
            Text(place(parking))
            Text(parking.at.date, format: .relative(presentation: .named))
                .font(.subheadline)
                .foregroundStyle(.secondary)
            if let note = parking.note { Text(note).font(.subheadline) }
            if let doubt = parking.doubt { Text(doubt.text).font(.subheadline).foregroundStyle(.orange) }
        } else {
            Text("Aún no hay ningún sitio guardado").foregroundStyle(.secondary)
        }
    }

    private func place(_ parking: Parking) -> String {
        let name = now.site.map { "En \($0.name)" }
            ?? parking.address
            ?? (parking.place == nil ? "Sin posición" : "Sitio guardado")
        return parking.level.map { "\(name) · planta \($0)" } ?? name
    }
}

extension Doubt {
    var text: String {
        switch self {
        case .noSignal: "No había señal al aparcar: puede no ser el sitio"
        case .weakSignal: "La señal era mala: puede no ser el sitio exacto"
        case .bluetoothOff: "Se apagó el Bluetooth. ¿Has aparcado aquí?"
        case .moving: "Parece que seguías en marcha. ¿Has aparcado aquí?"
        case .shortTrip: "Ha sido un viaje muy corto. ¿Has aparcado aquí?"
        default: "Puede no ser el sitio"
        }
    }
}
