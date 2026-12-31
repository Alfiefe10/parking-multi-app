import Core
import SwiftUI

@main
struct ParkingApp: App {
    @State private var garage = Garage.shared

    var body: some Scene {
        WindowGroup {
            CarsView()
                .environment(garage)
                .task { await garage.finishPending() }
        }
    }
}
