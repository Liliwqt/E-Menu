import MenuPreview
import SwiftUI
import UIKit

@main
struct MenuPreviewApp: App {
    var body: some Scene {
        WindowGroup {
            OfflineMenu().ignoresSafeArea() // Compose handles safeDrawing and keyboard insets.
        }
    }
}

private struct OfflineMenu: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MenuViewControllerKt.menuViewController()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
