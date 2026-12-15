import FirebaseAuth
import FirebaseDatabase
import Foundation
import MenuPreview

/// One simulator session. The device can read its own registration and two branch snapshots only.
@MainActor
final class DeviceSession: ObservableObject {
    @Published private(set) var status = "Signing in…"
    @Published private(set) var uid: String?
    @Published private(set) var menu: DeviceCatalog?

    private var started = false
    private var enrollment: DatabaseReference?
    private var branchReads: [DatabaseReference] = []
    private var generation = 0
    private var categories: String?
    private var inventory: String?

    func start() async {
        guard !started else { return }
        started = true
        let auth = Auth.auth()
        do {
            // The Auth emulator has no persistent accounts between test runs.
            try auth.signOut()
            let result = try await auth.signInAnonymously()
            let id = result.user.uid
            uid = id
            status = "Checking device registration…"
            _ = auth.addStateDidChangeListener { [weak self] _, user in
                guard let self, user?.uid != id else { return }
                self.uid = nil
                self.stopEnrollment("Device signed out")
            }
            let connected = Database.database().reference(withPath: ".info/connected")
            connected.observe(.value) { [weak self] snapshot in
                guard let self, self.uid == id else { return }
                self.stopEnrollment("Waiting for the database emulator…")
                if snapshot.value as? Bool == true { self.watchEnrollment(id) }
            }
        } catch {
            // Report only the numeric failure code, never an SDK response or token.
            status = "Could not sign in to the local emulator (\((error as NSError).code))"
        }
    }

    private func stopEnrollment(_ message: String) {
        enrollment?.removeAllObservers()
        enrollment = nil
        stopBranch(message)
    }

    private func stopBranch(_ message: String) {
        // Ignore callbacks already queued on the main thread for a previous authorization.
        generation += 1
        branchReads.forEach { $0.removeAllObservers() }
        branchReads.removeAll()
        categories = nil
        inventory = nil
        menu?.clear()
        menu = nil
        status = message
    }

    private func watchEnrollment(_ id: String) {
        let pointer = Database.database().reference(withPath: "kioskEnrollments/\(id)")
        enrollment = pointer
        pointer.observe(.value, with: { [weak self] snapshot in
            guard let self, self.enrollment === pointer else { return }
            self.stopBranch("Device registration required")
            guard snapshot.exists() else { return }
            guard let record = snapshot.value as? [String: Any],
                  let active = record["isActive"] as? NSNumber,
                  CFGetTypeID(active) == CFBooleanGetTypeID(), active.boolValue,
                  let company = Self.segment(record["companyId"]),
                  let branch = Self.segment(record["branchId"]) else {
                self.status = "Device registration inactive"
                return
            }
            self.status = "Loading menu…"
            let path = "\(company)/branches/\(branch)"
            self.watch(path, child: "categories")
            self.watch(path, child: "inventory")
        }, withCancel: { [weak self] _ in
            guard let self, self.enrollment === pointer else { return }
            self.stopEnrollment("Device access denied")
        })
    }

    private static func segment(_ value: Any?) -> String? {
        guard let key = value as? String, !key.isEmpty, key.utf8.count <= 768,
              key == key.trimmingCharacters(in: .whitespacesAndNewlines),
              key.rangeOfCharacter(from: CharacterSet(charactersIn: ".#$[]/").union(.controlCharacters)) == nil
        else { return nil }
        return key
    }

    private func watch(_ branch: String, child: String) {
        let current = generation
        let ref = Database.database().reference(withPath: "\(branch)/\(child)")
        branchReads.append(ref)
        ref.observe(.value, with: { [weak self] snapshot in
            guard let self, self.generation == current else { return }
            let value = snapshot.exists() ? snapshot.value : [String: Any]()
            guard let object = value as? [String: Any],
                  let data = try? JSONSerialization.data(withJSONObject: object) else {
                self.stopBranch("Invalid menu data")
                return
            }
            let json = String(decoding: data, as: UTF8.self)
            if child == "categories" { self.categories = json } else { self.inventory = json }
            guard let categories = self.categories, let inventory = self.inventory else { return }
            let catalog = self.menu ?? DeviceCatalog()
            catalog.update(categories: categories, inventory: inventory)
            if self.menu == nil {
                if branch == "company-demo/branches/branch-test", let uid = self.uid,
                   ProcessInfo.processInfo.arguments.contains("-testCounterCheckout") {
                    catalog.enableCounter(transport: LocalCounter(session: self, catalog: catalog, uid: uid))
                }
                self.menu = catalog
            }
        }, withCancel: { [weak self] _ in
            guard let self, self.generation == current else { return }
            self.stopBranch("Device access denied")
        })
    }
}
