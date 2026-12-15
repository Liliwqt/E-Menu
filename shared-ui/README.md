# E-Menu offline preview

Run from the Android repository root with a **desktop-capable JDK** (17 or newer, not a headless-only package), a graphical session and the existing Android SDK configuration. Gradle may need network access to resolve dependencies the first time. The preview itself uses only sample products and an in-memory cart.

```sh
./gradlew -PcomposeTargets=true :shared-ui:run
```

On Linux, if the default JDK is headless, set `JAVA_HOME` to a full JDK before running the command. For a software renderer set `SKIKO_RENDER_API=SOFTWARE`. To exercise browsing, selection, cart totals, per-size stock and 320 dp / 200% text on an isolated Linux display:

```sh
SKIKO_RENDER_API=SOFTWARE xvfb-run -a ./gradlew -PcomposeTargets=true :shared:jvmTest :shared-ui:desktopTest
```

The **Security and build checks** workflow runs the desktop suite with Xvfb and software rendering on pull requests, pushes to `main` and manual runs. It forces the test task to execute even when compiled classes are cached. This checks the offline UI, not native Android or iOS integration.

## Source boundaries

- `:shared` provides menu sections, product selection, cart and checkout validation. Android and desktop use the JVM artifact. The iOS targets use Kotlin/Native.
- Android compiles `shared-ui/src/commonMain/kotlin` with AndroidX Compose. `rememberProductDetails` feeds both `ProductOptions` and `ProductActions`, so the Android overlay can scroll independently of its pinned footer. The compact selector shows price differences; preview rows show full prices. Sold-out sizes are disabled. Changing size resets the quantity, while tapping the current size keeps it. The stepper offers only the remaining quantity after accounting for that size in the cart.
- The cart summary, checkout name field and itemized review are shared too. `EditableCartLine` shows the same size, unit price and subtotal as checkout. Both Remove and decrementing to zero target just that line.
- `CatalogTabs`, `CatalogRow` and `CatalogCard` share accessible category selection, row sizing and disabled product actions. Phones and the preview use one column below 360 dp or at 150% text and above, otherwise two. Android scrolls through continuous sections; the preview filters to the selected category. Android retains its tablet layouts, native theme, validated thumbnails, currency formatting and live stock.
- Firebase integration, device registration and payments remain Android-only. Android builds do not require the opt-in flag.
- The desktop and iOS preview targets add `src/previewMain/kotlin` to their common sources. Neither the sample catalog nor preview navigation is part of the Android source set. No credential, order submission, payment or service configuration belongs in this preview.

## Before connecting an iOS device

Keep the offline target separate. Start with a read-only client against the Firebase emulators, not a production project:

1. Sign in with the native Firebase client. Resolve only `kioskEnrollments/{uid}` for the signed-in UID. Require an active enrollment and take the company and branch from it, never from a deep link or the sample catalog.
2. Read only that branch's `categories` and `inventory`. Device reads also require an active branch `kiosks/{uid}` record under the current rules. Test missing, inactive, revoked and cross-branch access. Stop listeners and clear the previous catalog, cart and name on revocation or an identity/branch change. Never fall back to sample data on an authorization error.
3. Keep checkout disabled until the backend verifies the Firebase ID token, enrollment, branch lifecycle and plan for the iOS flow. Resolve the existing Android-specific order source on the server before enabling iOS orders. Do not ship service-account or payment secrets in a client.

## Apple Silicon simulator host

The macOS job in **Security and build checks** links the Kotlin/Native framework, generates the Xcode project and runs `OfflineMenuUITests` on an available iPhone simulator. The test switches to Drinks, checks that Lemon iced tea appears, uses accessibility labels to choose a Large iced latte and checks the cart line and ₱145.00 total. This tests the offline preview only, not an enrolled device or a live checkout.

The `iosPreview` SwiftUI host presents `menuViewController()` from the static `MenuPreview` framework. It targets arm64 iPhone and iPad simulators only. It has no Firebase configuration, provisioning, payments or distribution target. The framework already includes the shared logic; do not link `MenuOrdering` again.

Use an Apple Silicon Mac with Xcode and an iOS 16+ simulator runtime, XcodeGen, JDK 17 and the Android SDK configured for Gradle. From the repository root:

```sh
./gradlew -PcomposeTargets=true :shared-ui:linkDebugFrameworkIosSimulatorArm64
xcodegen generate --spec iosPreview/project.yml
xcodebuild -project iosPreview/OfflineMenu.xcodeproj -scheme OfflineMenu \
  -configuration Debug -destination 'generic/platform=iOS Simulator' build
open iosPreview/OfflineMenu.xcodeproj
```

Rebuild the Kotlin framework after changes to the shared sources; Xcode does not run Gradle. Regenerate the project when changing the spec. In Xcode, run on a simulator, add a Large iced latte and check the ₱145.00 total. Use a sample name, try the keyboard and enlarged text, edit the cart and finish the preview. The cart and name should clear without sending an order.
