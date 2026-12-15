#if !targetEnvironment(simulator)
#error("The device menu is for local emulators on the simulator only.")
#endif

import FirebaseAuth
import FirebaseCore
import FirebaseDatabase
import MenuPreview
import SwiftUI

@main
struct DeviceMenuApp: App {
    @StateObject private var session = DeviceSession()

    init() {
        let options = FirebaseOptions(googleAppID: "1:123456789:ios:1234567890abcdef", gcmSenderID: "123456789")
        options.projectID = "demo-menu-kiosk"
        options.apiKey = "demo-only"
        options.databaseURL = "https://demo-menu-kiosk-default-rtdb.firebaseio.com"
        FirebaseApp.configure(options: options)
        Auth.auth().useEmulator(withHost: "127.0.0.1", port: 9099)
        Database.database().useEmulator(withHost: "127.0.0.1", port: 9000)
    }

    var body: some Scene {
        WindowGroup {
            Group {
                if let menu = session.menu {
                    CatalogView(menu: menu).id(ObjectIdentifier(menu)).ignoresSafeArea()
                } else {
                    VStack(alignment: .leading, spacing: 16) {
                        Text(session.status).font(.title2.bold())
                        if let uid = session.uid {
                            Text("Device ID for local registration")
                            Text(uid).font(.body.monospaced()).accessibilityIdentifier("deviceID")
                        }
                        Text("Local emulator only. No real orders or payments.").foregroundStyle(.secondary)
                    }.padding(24)
                }
            }.task { await session.start() }
        }
    }
}

private struct CatalogView: UIViewControllerRepresentable {
    let menu: DeviceCatalog

    func makeUIViewController(context: Context) -> UIViewController {
        MenuViewControllerKt.deviceViewController(menu: menu)
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
