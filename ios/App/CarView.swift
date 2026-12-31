import Core
import MapKit
import SwiftUI

struct CarView: View {
    @Environment(Garage.self) private var garage
    @Environment(\.dismiss) private var dismiss
    let now: CarNow

    @State private var history: [Parking] = []
    @State private var showDetails = false
    @State private var showGuide = false
    @State private var confirmDelete = false
    @State private var correcting = false

    var body: some View {
        List {
            if let parking = now.parking { current(parking) }
            Section {
                Button {
                    Task { await park() }
                } label: {
                    if garage.busyCarId == now.car.id {
                        HStack { ProgressView(); Text("Buscando el sitio…") }
                    } else {
                        Label("He aparcado aquí", systemImage: "parkingsign.circle")
                    }
                }
                .disabled(garage.busyCarId != nil)
                Button("Que se guarde solo", systemImage: "wand.and.stars") { showGuide = true }
            }
            if history.count > 1 {
                Section("Antes") {
                    ForEach(history.dropFirst(), id: \.id) { old in
                        VStack(alignment: .leading) {
                            Text(old.address ?? "Sitio guardado")
                            Text(old.at.date, format: .dateTime.day().month().hour().minute())
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .navigationTitle(now.car.name)
        .toolbar {
            Menu("Más opciones", systemImage: "ellipsis") {
                if now.parking?.place != nil {
                    Button("Corregir el sitio", systemImage: "mappin.and.ellipse") { correcting = true }
                }
                Button("Eliminar coche", systemImage: "trash", role: .destructive) { confirmDelete = true }
            }
        }
        .confirmationDialog(
            "Se borra también su historial. No se puede deshacer.",
            isPresented: $confirmDelete, titleVisibility: .visible
        ) {
            Button("Eliminar", role: .destructive) {
                dismiss()
                Task { await garage.delete(now.car) }
            }
        }
        .sheet(isPresented: $showDetails) { if let parking = now.parking { DetailsView(parking: parking) } }
        .sheet(isPresented: $showGuide) { ShortcutGuide(car: now.car) }
        .sheet(isPresented: $correcting) {
            if let parking = now.parking, let place = parking.place { CorrectView(parking: parking, start: place.coordinate) }
        }
        .task { await watchHistory() }
    }

    @ViewBuilder
    private func current(_ parking: Parking) -> some View {
        Section {
            if let place = parking.place {
                Map(initialPosition: .region(.around(place.coordinate))) {
                    Marker(now.car.name, systemImage: "car.fill", coordinate: place.coordinate)
                    UserAnnotation()
                }
                .frame(height: 220)
                .listRowInsets(EdgeInsets())
                .id(place.at)
            }
            VStack(alignment: .leading, spacing: 4) { Whereabouts(now: now) }
            if parking.doubt != nil {
                Button("Sí, está aquí") { Task { await garage.confirm(parking) } }
                Button("No he aparcado", role: .destructive) { Task { await garage.reject(parking) } }
            }
            if let place = parking.place {
                Button("Ir al coche", systemImage: "figure.walk") { openMaps(place) }
            }
            Button("Detalles", systemImage: "square.and.pencil") { showDetails = true }
        }
    }

    private func park() async {
        if garage.locator.status == .notDetermined { garage.locator.askWhenInUse() }
        await garage.parkHere(now.car)
    }

    private func openMaps(_ place: Place) {
        let item = MKMapItem(location: CLLocation(latitude: place.lat, longitude: place.lon), address: nil)
        item.name = now.car.name
        item.openInMaps(launchOptions: [MKLaunchOptionsDirectionsModeKey: MKLaunchOptionsDirectionsModeWalking])
    }

    private func watchHistory() async {
        let (stream, continuation) = AsyncStream.makeStream(of: [Parking].self)
        let watcher = garage.phone.watchHistory(carId: now.car.id) { continuation.yield($0) }
        defer { watcher.stop() }
        for await parkings in stream { history = parkings }
    }
}

/// «¿Cómo encontrarlo?»: planta y nota.
struct DetailsView: View {
    @Environment(Garage.self) private var garage
    @Environment(\.dismiss) private var dismiss
    let parking: Parking
    @State private var level: String
    @State private var note: String

    init(parking: Parking) {
        self.parking = parking
        _level = State(initialValue: parking.level ?? "")
        _note = State(initialValue: parking.note ?? "")
    }

    var body: some View {
        NavigationStack {
            Form {
                TextField("Planta", text: $level)
                TextField("Nota (plaza, color, columna…)", text: $note, axis: .vertical)
            }
            .navigationTitle("¿Cómo encontrarlo?")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Guardar") {
                        Task { await garage.saveDetails(parking, level: level, note: note) }
                        dismiss()
                    }
                }
            }
        }
        .presentationDetents([.medium])
    }
}

/// Se mueve el mapa y el punto queda en el centro.
struct CorrectView: View {
    @Environment(Garage.self) private var garage
    @Environment(\.dismiss) private var dismiss
    let parking: Parking
    let start: CLLocationCoordinate2D
    @State private var center: CLLocationCoordinate2D?

    var body: some View {
        NavigationStack {
            Map(initialPosition: .region(.around(start))) { UserAnnotation() }
                .onMapCameraChange { center = $0.region.center }
                .overlay { Image(systemName: "car.circle.fill").font(.largeTitle).foregroundStyle(.tint) }
                .navigationTitle("Corregir el sitio")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { dismiss() } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Aquí está") {
                            let point = center ?? start
                            Task { await garage.move(parking, lat: point.latitude, lon: point.longitude) }
                            dismiss()
                        }
                    }
                }
        }
    }
}

/// La app no puede crear la automatización: se explica y se abre Atajos.
struct ShortcutGuide: View {
    @Environment(Garage.self) private var garage
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    let car: Car

    var body: some View {
        NavigationStack {
            List {
                Section("1. Permite la ubicación siempre") {
                    Text("Cuando te bajes, la app estará cerrada. Solo mira dónde estás en ese momento.")
                    Button("Dar permiso") { garage.locator.askAlways() }
                }
                Section("2. Crea la automatización") {
                    Text("En Atajos, abre Automatización y añade una de Bluetooth.")
                    Text("Elige el Bluetooth de \(car.name) y marca solo «Se desconecta».")
                    Text("Elige «Ejecutar inmediatamente».")
                    Text("Añade la acción «Guardar aparcamiento» de Parking Multi y elige \(car.name).")
                    Button("Abrir Atajos") { if let url = URL(string: "shortcuts://") { openURL(url) } }
                }
            }
            .navigationTitle("Que se guarde solo")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Hecho") { dismiss() } }
        }
        .task { await garage.enableShortcut(car) }
    }
}

extension MKCoordinateRegion {
    static func around(_ center: CLLocationCoordinate2D) -> MKCoordinateRegion {
        MKCoordinateRegion(center: center, latitudinalMeters: 300, longitudinalMeters: 300)
    }
}
