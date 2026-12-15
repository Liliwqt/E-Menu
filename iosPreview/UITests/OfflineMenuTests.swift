import XCTest

final class OfflineMenuTests: XCTestCase {
    func testLargeLatteReachesCartAtSelectedPrice() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launch()

        // Compose may combine a row's name and price into one accessibility label.
        func visible(_ text: String) -> XCUIElement {
            let match = app.descendants(matching: .any)
                .matching(NSPredicate(format: "label CONTAINS[c] %@", text)).firstMatch
            XCTAssertTrue(match.waitForExistence(timeout: 20), "Missing \(text): \(app.debugDescription)")
            return match
        }

        visible("Drinks").tap()
        // The latte is also featured, so check an item exclusive to Drinks first.
        XCTAssertTrue(visible("Lemon iced tea").isHittable)
        visible("Iced latte").tap()
        visible("Large").tap()
        visible("Add to cart").tap()
        visible("View cart").tap()
        XCTAssertTrue(visible("Iced latte · Large").isHittable)
        XCTAssertTrue(visible("Total: ₱145.00").isHittable)
    }
}
