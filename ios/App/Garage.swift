import Core
import Foundation
import Observation

/// Los coches y lo que se puede hacer con ellos. Lo comparten las pantallas y los atajos.
@Observable
@MainActor
final class Garage {
    static let shared = Garage()

    private(set) var cars: [CarNow] = []
    private(set) var sites: [Site] = []
    private(set) var busyCarId: String?

    @ObservationIgnored let phone = Phone()
    @ObservationIgnored let locator = Locator()
    @ObservationIgnored private var watchers: [Any] = []

    private var parkings: Parkings { phone.parkings }

    private init() {
        watchers = [
            phone.watchCars { [weak self] cars in
                MainActor.assumeIsolated { self?.cars = cars }
            },
            phone.watchSites { [weak self] sites in
                MainActor.assumeIsolated { self?.sites = sites }
            },
        ]
    }

    func finishPending() async {
        _ = try? await parkings.finishPending(now: .now)
    }

    func addCar(_ name: String) async -> Car? {
        try? await parkings.addCar(name: name, links: [], now: .now)
    }

    func rename(_ car: Car, to name: String) async {
        let renamed = Car(
            id: car.id, name: name, links: car.links, archived: car.archived,
            createdAt: car.createdAt, updatedAt: car.updatedAt
        )
        _ = try? await parkings.saveCar(car: renamed, now: .now)
    }

    func delete(_ car: Car) async {
        try? await parkings.deleteCar(carId: car.id)
    }

    /// «He aparcado aquí»: mide y guarda.
    func parkHere(_ car: Car) async {
        guard busyCarId == nil else { return }
        busyCarId = car.id
        defer { busyCarId = nil }
        let start = Int64.now
        let place = await locator.measure(since: start)
        guard let saved = try? await parkings.parkHere(carId: car.id, place: place, now: start) else { return }
        await findStreet(saved.parking)
    }

    /// Lo llama el atajo al soltarse el Bluetooth del coche. Primero se apunta que
    /// has aparcado y después dónde: la posición puede tardar o no llegar.
    func leftCar(id: String) async -> Saved? {
        let start = Int64.now
        phone.log.add(text: "Atajo: aparcado \(id)")
        guard let pending = try? await parkings.disconnected(
            kind: .shortcut, key: id, now: start, known: locator.lastKnown
        ) else { return nil }
        let capture = await locator.capture(since: start)
        guard let saved = try? await parkings.captured(id: pending.id, capture: capture, now: .now) else { return nil }
        phone.log.add(text: "\(saved.car.name): \(saved.parking.status.name) \(saved.parking.doubt?.name ?? "")")
        await findStreet(saved.parking)
        return saved
    }

    func confirm(_ parking: Parking) async {
        _ = try? await parkings.confirm(id: parking.id, now: .now)
    }

    func reject(_ parking: Parking) async {
        _ = try? await parkings.reject(id: parking.id, now: .now)
    }

    func move(_ parking: Parking, lat: Double, lon: Double) async {
        guard let moved = try? await parkings.moveTo(id: parking.id, lat: lat, lon: lon, now: .now) else { return }
        await findStreet(moved)
    }

    func saveDetails(_ parking: Parking, level: String, note: String) async {
        _ = try? await parkings.setLevel(id: parking.id, level: level, now: .now)
        _ = try? await parkings.setNote(id: parking.id, note: note, now: .now)
    }

    /// Para que un atajo pueda avisar de este coche.
    func enableShortcut(_ car: Car) async {
        guard !car.hasLink(kind: .shortcut, key: car.id) else { return }
        let linked = Car(
            id: car.id, name: car.name,
            links: car.links + [CarLink(kind: .shortcut, key: car.id, name: nil)],
            archived: car.archived, createdAt: car.createdAt, updatedAt: car.updatedAt
        )
        _ = try? await parkings.saveCar(car: linked, now: .now)
    }

    private func findStreet(_ parking: Parking) async {
        guard let place = parking.place, let street = await locator.street(place) else { return }
        try? await parkings.setAddress(id: parking.id, address: street)
    }
}

extension Int64 {
    /// Milisegundos desde 1970, como los cuenta el núcleo.
    static var now: Int64 { Int64(Date.now.timeIntervalSince1970 * 1000) }

    var date: Date { Date(timeIntervalSince1970: Double(self) / 1000) }
}

// Los datos del núcleo no cambian una vez creados: pueden pasar entre hilos.
extension Place: @unchecked @retroactive Sendable {}
extension Parking: @unchecked @retroactive Sendable {}
extension Car: @unchecked @retroactive Sendable {}
