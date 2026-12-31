import Core
import CoreLocation
import MapKit

@MainActor
final class Locator: NSObject {
    private let manager = CLLocationManager()

    var status: CLAuthorizationStatus { manager.authorizationStatus }

    func askWhenInUse() { manager.requestWhenInUseAuthorization() }

    /// iOS solo deja preguntar esto una vez: antes hay que explicar para qué es.
    func askAlways() { manager.requestAlwaysAuthorization() }

    var lastKnown: [Place] {
        guard let location = manager.location, location.timestamp.timeIntervalSinceNow > -600 else { return [] }
        return [location.place]
    }

    func measure(since start: Int64) async -> Place? {
        await capture(since: start).best
    }

    /// Escucha hasta tener una posición buena. Un atajo solo dispone de 30 s en total.
    func capture(since start: Int64) async -> Capture {
        let known = lastKnown
        let measured = await withTaskGroup(of: [Place].self) { group in
            group.addTask { await Self.listen(since: start, known: known) }
            group.addTask {
                try? await Task.sleep(for: .seconds(20))
                return []
            }
            let first = await group.next() ?? []
            group.cancelAll()
            // Si gana el reloj, se recoge lo que se haya oído hasta entonces.
            return first.isEmpty ? (await group.next() ?? []) : first
        }
        return Capture(leftCarAt: start, fixes: known + measured, bluetoothOn: true)
    }

    private nonisolated static func listen(since start: Int64, known: [Place]) async -> [Place] {
        var fixes: [Place] = []
        do {
            for try await update in CLLocationUpdate.liveUpdates(.otherNavigation) {
                if Task.isCancelled || update.authorizationDenied { break }
                guard let location = update.location else { continue }
                fixes.append(location.place)
                let listened = Int64.now - start
                if listened > 5000, Capture(leftCarAt: start, fixes: known + fixes, bluetoothOn: true).isGoodEnough { break }
            }
        } catch {}
        return fixes
    }

    func street(_ place: Place) async -> String? {
        let location = CLLocation(latitude: place.lat, longitude: place.lon)
        guard let request = MKReverseGeocodingRequest(location: location) else { return nil }
        return try? await request.mapItems.first?.address?.shortAddress
    }
}

extension CLLocation {
    var place: Place {
        Place(
            lat: coordinate.latitude,
            lon: coordinate.longitude,
            accuracyM: horizontalAccuracy >= 0 ? KotlinDouble(double: horizontalAccuracy) : nil,
            at: Int64(timestamp.timeIntervalSince1970 * 1000),
            speedMps: speed >= 0 ? KotlinDouble(double: speed) : nil
        )
    }
}

extension Place {
    var coordinate: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: lat, longitude: lon) }
}
