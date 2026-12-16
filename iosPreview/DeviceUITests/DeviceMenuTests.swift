import XCTest

final class DeviceMenuTests: XCTestCase {
    // Only the test runner may act as a manager. The app has no fixture writer.
    private func seed(_ values: [String: Any]) async throws {
        let url = URL(string: "http://127.0.0.1:9000/.json?ns=demo-menu-kiosk-default-rtdb")!
        var request = URLRequest(url: url, timeoutInterval: 10)
        request.httpMethod = "PATCH"
        request.setValue("Bearer owner", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONSerialization.data(withJSONObject: values)
        let (_, response) = try await URLSession.shared.data(for: request)
        XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 200)
    }

    @MainActor
    func testUnpaidCounterOrderRequiresAnActivePlan() async throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments.append("-testCounterCheckout")
        app.launch()
        func label(_ text: String) -> XCUIElement {
            app.descendants(matching: .any)
                .matching(NSPredicate(format: "label CONTAINS[c] %@", text)).firstMatch
        }
        XCTAssertTrue(label("Device registration required").waitForExistence(timeout: 30))
        let uid = app.staticTexts["deviceID"].label
        XCTAssertNotNil(uid.range(of: "^[a-zA-Z0-9_-]{10,128}$", options: .regularExpression))
        let branch = "company-demo/branches/branch-test"
        let plan = "billingEntitlements/company-demo/branch-test"
        try await seed([
            "kioskEnrollments/\(uid)": ["companyId": "company-demo", "branchId": "branch-test", "isActive": true],
            "\(branch)/kiosks/\(uid)": ["kioskUid": uid, "isActive": true, "devicePlatform": "ios"],
            "checkoutFixture/dropNextReceipt": true,
            "\(branch)/categories/Drinks/tea": ["name": "Jasmine tea", "price": 90, "sizes": ["Medium": 0]],
            "\(branch)/inventory/Drinks/tea/sizes/Medium/stock": 1,
            plan: ["plan": "basic", "subscriptionStatus": "active", "periodEndAt": 1]
        ])
        XCTAssertTrue(label("Jasmine tea").waitForExistence(timeout: 20))
        label("Jasmine tea").tap()
        label("Add to cart").tap()
        label("View cart").tap()
        let field = app.descendants(matching: .any)["checkoutName"]
        XCTAssertTrue(field.waitForExistence(timeout: 10), app.debugDescription)
        field.tap()
        app.typeText("Alex\n")
        label("Review order").tap()
        XCTAssertTrue(label("Order for Alex").waitForExistence(timeout: 10), app.debugDescription)
        label("Place test order").tap()
        XCTAssertTrue(label("Ordering is paused").waitForExistence(timeout: 15), app.debugDescription)
        XCTAssertFalse(label("Unpaid").exists)
        try await seed(["\(plan)/periodEndAt": Int(Date().addingTimeInterval(3600).timeIntervalSince1970 * 1000)])
        label("Place test order").tap()
        // The fixture hides the first success after the branch transaction commits.
        XCTAssertTrue(label("Retry same order").waitForExistence(timeout: 20), app.debugDescription)
        app.terminate()
        try await seed(["kioskEnrollments/\(uid)/isActive": false])
        app.launch()
        XCTAssertTrue(label("Device registration inactive").waitForExistence(timeout: 30), app.debugDescription)
        XCTAssertEqual(app.staticTexts["deviceID"].label, uid)
        XCTAssertFalse(label("Retry same order").exists)
        XCTAssertFalse(label("₱90.00").exists)
        try await seed(["kioskEnrollments/\(uid)/isActive": true])
        XCTAssertTrue(label("Retry same order").waitForExistence(timeout: 20), app.debugDescription)
        XCTAssertFalse(label("Alex").exists)
        label("Retry same order").tap()
        XCTAssertTrue(label("Unpaid · Pay at Counter").waitForExistence(timeout: 20), app.debugDescription)
        let url = URL(string: "http://127.0.0.1:9000/\(branch)/logs.json?ns=demo-menu-kiosk-default-rtdb")!
        var request = URLRequest(url: url, timeoutInterval: 10)
        request.setValue("Bearer owner", forHTTPHeaderField: "Authorization")
        let (data, _) = try await URLSession.shared.data(for: request)
        let logs = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: [String: Any]])
        XCTAssertEqual(logs.count, 1)
        let order = try XCTUnwrap(logs.values.first)
        XCTAssertEqual(order["submittedByUid"] as? String, uid)
        XCTAssertEqual(order["devicePlatform"] as? String, "ios")
        let number = try XCTUnwrap(order["orderNumber"] as? String)
        XCTAssertTrue(label("Test order \(number)").exists)
        XCTAssertTrue(label("Total: ₱90.00").exists)
        label("Done").tap()
        XCTAssertTrue(label("Sold out").waitForExistence(timeout: 15))
        label("View cart").tap()
        XCTAssertTrue(label("Your cart is empty").waitForExistence(timeout: 10))
        app.terminate()
        app.launch()
        XCTAssertTrue(label("Device registration required").waitForExistence(timeout: 30))
        XCTAssertNotEqual(app.staticTexts["deviceID"].label, uid)
        XCTAssertFalse(label("Retry same order").exists)
    }

    @MainActor
    func testEnrollmentStockAndRevocation() async throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launch()
        func label(_ text: String) -> XCUIElement {
            app.descendants(matching: .any)
                .matching(NSPredicate(format: "label CONTAINS[c] %@", text)).firstMatch
        }
        let device = app.staticTexts["deviceID"]
        XCTAssertTrue(label("Device registration required").waitForExistence(timeout: 30), app.debugDescription)
        XCTAssertTrue(device.waitForExistence(timeout: 5), "Expected anonymous registration, not sample data")
        let uid = device.label
        XCTAssertNotNil(uid.range(of: "^[a-zA-Z0-9_-]{10,128}$", options: .regularExpression))
        XCTAssertFalse(label("Iced latte").exists)
        let branch = "company-demo/branches/branch-test"
        let pointer = "kioskEnrollments/\(uid)"
        let registration = "\(branch)/kiosks/\(uid)"
        let stock = "\(branch)/inventory/Drinks/tea/sizes/Medium/stock"
        try await seed([
            pointer: ["companyId": "company-demo", "branchId": "branch-test", "isActive": false],
            registration: ["kioskUid": uid, "isActive": true],
            "\(branch)/categories/Drinks/tea": ["name": "Jasmine tea", "price": 90,
                                                 "available": true, "sizes": ["Medium": 0]],
            stock: 0
        ])
        XCTAssertTrue(label("Device registration inactive").waitForExistence(timeout: 15))
        XCTAssertFalse(label("Jasmine tea").exists)
        try await seed(["\(pointer)/isActive": true])
        XCTAssertTrue(label("Jasmine tea").waitForExistence(timeout: 20))
        XCTAssertTrue(label("Sold out").waitForExistence(timeout: 10))
        try await seed([stock: 3])
        XCTAssertTrue(label("Choose a size").waitForExistence(timeout: 15))
        label("Jasmine tea").tap()
        XCTAssertTrue(label("Add to cart").waitForExistence(timeout: 10))
        label("Add to cart").tap()
        label("View cart").tap()
        XCTAssertTrue(label("Total: ₱90.00").waitForExistence(timeout: 10))
        XCTAssertFalse(label("Review order").exists)

        // Even if the root pointer lags, a branch-side denial must immediately hide the cart.
        try await seed(["\(registration)/isActive": false])
        XCTAssertTrue(label("Device access denied").waitForExistence(timeout: 15))
        XCTAssertFalse(label("Jasmine tea").exists)
        XCTAssertFalse(label("Total: ₱90.00").exists)
        try await seed(["\(pointer)/isActive": false])
        XCTAssertTrue(label("Device registration inactive").waitForExistence(timeout: 15))
        try await seed(["\(registration)/isActive": true, "\(pointer)/isActive": true])
        XCTAssertTrue(label("Jasmine tea").waitForExistence(timeout: 20))
        label("View cart").tap()
        XCTAssertTrue(label("Your cart is empty").waitForExistence(timeout: 10))
        // Moving the pointer alone cannot grant access. Old branch updates must not reopen the menu.
        try await seed(["\(pointer)/branchId": "branch-other"])
        XCTAssertTrue(label("Device access denied").waitForExistence(timeout: 15))
        XCTAssertFalse(label("Your cart is empty").exists)
        try await seed([stock: 1, "\(pointer)/branchId": "branch-test"])
        XCTAssertTrue(label("Jasmine tea").waitForExistence(timeout: 20))
        try await seed(["\(pointer)/isActive": false])
        XCTAssertTrue(label("Device registration inactive").waitForExistence(timeout: 15))
        XCTAssertFalse(label("Jasmine tea").exists)
    }
}
