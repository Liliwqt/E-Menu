import FirebaseAuth
import Foundation
import MenuPreview

/// Bound to one catalog instance. A disconnect or enrollment change replaces that instance.
final class LocalCounter: NSObject, CounterTransport, URLSessionTaskDelegate {
    private weak var session: DeviceSession?
    private weak var catalog: DeviceCatalog?
    private let uid: String

    init(session: DeviceSession, catalog: DeviceCatalog, uid: String) {
        self.session = session
        self.catalog = catalog
        self.uid = uid
    }

    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }

    @MainActor private var authorized: Bool {
        catalog != nil && session?.menu === catalog && session?.uid == uid && Auth.auth().currentUser?.uid == uid
    }

    func send(request: CounterRequest) {
        Task { @MainActor in
            guard self.authorized, let user = Auth.auth().currentUser else { return }
            do {
                let token = try await user.getIDToken()
                guard self.authorized else { return }
                let url = URL(string: "http://127.0.0.1:8765/api/orders")!
                var post = URLRequest(url: url, timeoutInterval: 15)
                post.httpMethod = "POST"
                post.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
                post.setValue("application/json", forHTTPHeaderField: "Content-Type")
                post.httpBody = Data(request.body.utf8)
                let config = URLSessionConfiguration.ephemeral
                config.connectionProxyDictionary = [:]
                config.timeoutIntervalForResource = 20
                let client = URLSession(configuration: config)
                defer { client.invalidateAndCancel() }
                let (data, response) = try await client.data(for: post, delegate: self)
                guard self.authorized else { return }
                let code = (response as? HTTPURLResponse)?.statusCode ?? 0
                request.complete(status: Int32(code), response: String(decoding: data, as: UTF8.self))
            } catch {
                if self.authorized { request.complete(status: 0, response: "") }
            }
        }
    }
}
