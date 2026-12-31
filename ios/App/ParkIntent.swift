import AppIntents
import Core

/// Un coche, para elegirlo en Atajos y en Siri.
struct CarEntity: AppEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Coche"
    static let defaultQuery = CarQuery()

    let id: String
    let name: String

    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(name)") }
}

struct CarQuery: EntityQuery {
    @MainActor
    func entities(for identifiers: [String]) async throws -> [CarEntity] {
        try await suggestedEntities().filter { identifiers.contains($0.id) }
    }

    @MainActor
    func suggestedEntities() async throws -> [CarEntity] {
        try await Garage.shared.phone.parkings.allCars().map { CarEntity(id: $0.id, name: $0.name) }
    }
}

/// La acción que ejecuta la automatización de Atajos cuando se suelta el Bluetooth
/// del coche. Funciona con la app cerrada.
struct ParkIntent: AppIntent {
    static let title: LocalizedStringResource = "Guardar aparcamiento"
    static let description = IntentDescription("Apunta dónde has dejado el coche.")
    static let supportedModes: IntentModes = .background

    @Parameter(title: "Coche")
    var car: CarEntity

    static var parameterSummary: some ParameterSummary { Summary("Guardar dónde está \(\.$car)") }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        let garage = Garage.shared
        if let found = try await garage.phone.parkings.allCars().first(where: { $0.id == car.id }) {
            await garage.enableShortcut(found)
        }
        guard let saved = await garage.leftCar(id: car.id) else { return .result(dialog: "No hay nada nuevo que guardar.") }
        return saved.parking.doubt == nil
            ? .result(dialog: "\(car.name): sitio guardado.")
            : .result(dialog: "\(car.name): guardado, pero puede no ser el sitio.")
    }
}

struct ParkingShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: ParkIntent(),
            phrases: ["Guardar aparcamiento en \(.applicationName)", "He aparcado con \(.applicationName)"],
            shortTitle: "Guardar aparcamiento",
            systemImageName: "parkingsign.circle"
        )
    }
}
