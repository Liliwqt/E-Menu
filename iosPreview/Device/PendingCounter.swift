import Foundation
import MenuPreview
import Security

/// A single non-migrating slot for the loopback demo branch. Never store an ID token here.
final class PendingCounter: NSObject, CounterStorage {
    struct Entry: Codable {
        let uid: String
        let body: String
    }

    private static let key: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "com.touch.ordering.emulator.counter.v1",
        kSecAttrAccount as String: "demo-menu-kiosk/company-demo/branch-test"
    ]
    private let uid: String

    init(uid: String) { self.uid = uid }

    static func readEntry() throws -> Entry? {
        var query = key
        query[kSecReturnData as String] = true
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = result as? Data else {
            throw NSError(domain: NSOSStatusErrorDomain, code: Int(status))
        }
        return try JSONDecoder().decode(Entry.self, from: data)
    }

    func save(body: String) -> Bool {
        guard let data = try? JSONEncoder().encode(Entry(uid: uid, body: body)) else { return false }
        var item = Self.key
        item[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        item[kSecValueData as String] = data
        // Add, never upsert: an unresolved order must block a different submission.
        return SecItemAdd(item as CFDictionary, nil) == errSecSuccess
    }

    func discard(body: String) -> Bool {
        guard let entry = try? Self.readEntry(), entry.uid == uid, entry.body == body else { return false }
        return SecItemDelete(Self.key as CFDictionary) == errSecSuccess
    }
}
