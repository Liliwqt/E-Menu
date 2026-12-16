# E-Menu Compose previews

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
- Only Android connects to the deployed services. Android builds do not require the opt-in flag.
- Desktop and iOS compile `src/previewMain/kotlin`. Neither sample products nor preview navigation are part of the Android source set. The desktop app and `OfflineMenu` never need Firebase. The separate `DeviceMenu` simulator project links the Apple Firebase SDK and has no production configuration.

## iPhone simulator with local enrollment and optional Pay at Counter

`DeviceMenu` normally signs in anonymously to the local Auth emulator with a fresh identity. While an order is unresolved it requires the same anonymous user and the checkout launch argument instead. It listens to its own `kioskEnrollments/{uid}` pointer. Only an active pointer with valid company and branch keys starts `categories` and `inventory` listeners. The database rules independently require an active branch `kiosks/{uid}` record for this anonymous device. The pointer alone does not authorize reads.

The menu waits for both snapshots. Changing registration, losing the connection, signing out or being denied either read clears the local catalog and cart. No sample products appear on an error. The default launch is read-only. Only the `-testCounterCheckout` launch argument and the `company-demo/branch-test` enrollment together enable name entry and disposable orders. The app never writes directly to Firebase. Only the test fixtures set up registration and entitlements. **Do not point this test at a real project.**

The simulator sends a Firebase emulator ID token to `http://127.0.0.1:8765/api/orders` without following redirects. The runner mounts only the pinned backend's order router, with its real identity verifier and transaction service, restricted to counter orders. It does not start the web application, background workers or payment integrations. A matching order ID, number, total and `PAY_AT_COUNTER` status are required for an **unpaid** receipt. The test service reads optional `devicePlatform` (`ios` or `android`) from the active branch registration at commit time, never from the order payload. Unknown platforms are omitted. This is registration metadata, not hardware attestation. Retries preserve the original value. Keep `orderSource: android_kiosk` for the existing ledger safeguards.

### Interrupted orders

Before sending, the app adds one request (including its UUID, test name and device UID, not the token) to a device-only Keychain item accessible while unlocked. Use synthetic names only. A storage failure blocks submission. A matching receipt or a definitive first-attempt rejection clears the item; **Retry storage** only retries local cleanup.

A lost response, disconnect or restart leaves the item intact. Reopen with `-testCounterCheckout` while the same emulator session is running. The original identity, active enrollment and both branch reads are required before the total and **Retry same order** appear. No customer name or editable cart is restored. Nothing is resubmitted automatically. Retry may submit the original order if it never arrived, or return its existing unpaid receipt. Access denial on retry cannot rule out a previous commit. If the identity is lost, storage is corrupt or the emulator was reset, stop and reconcile the test ledger rather than placing a replacement. Use a fresh disposable simulator for a new isolated run; don't erase a shared simulator or device.

### Run the emulator checks

Use Node 22, Java 21 and Python 3.12. For the iPhone tests use an Apple Silicon Mac with Xcode 16.4 or compatible, XcodeGen and an iPhone simulator. Keep the simulator's local signature for Auth Keychain access. No developer account or distribution certificate is needed. From the repository root:

```sh
# Use a separate disposable checkout, not a working service or its environment.
work=$(mktemp -d)
git clone --filter=blob:none --no-checkout https://github.com/Liliwqt/E-Menu-Web.git "$work/backend"
git -C "$work/backend" checkout --detach 0627d8ad8973c2baf350b28d497b6a056ce2647d
python3.12 -m venv "$work/venv"
. "$work/venv/bin/activate"
python3 -m pip install -r "$work/backend/agent-core/requirements.txt" 'httpx>=0.27,<1'
export PYTHONPATH="$work/backend/agent-core/src"

# Skip these four commands on Linux.
./gradlew -PcomposeTargets=true :shared-ui:linkDebugFrameworkIosSimulatorArm64
xcodegen generate --spec iosPreview/device.yml
xcrun simctl list devices available
export IPHONE_SIMULATOR_ID='<iPhone UDID from the list>'
cd firebase-tests
npm ci --ignore-scripts
npm run test:emulator  # Also runs on Linux; includes real anonymous emulator tokens.
npm run test:checkout  # HTTP checks only, also works on Linux.
npm run test:ios       # macOS only; includes the HTTP checks and DeviceMenuUITests.
```

Leave loopback ports 9099 (Auth), 9000 (Database) and 8765 (orders) free. Each command starts fresh `demo-menu-kiosk` emulators. The HTTP checks cover invalid and disabled identities, enrollment, scope, lifecycle, plans, price, stock and duplicate retries. The iPhone tests cover read revocation, branch isolation and expired plan rejection. The fixture hides a successful response after the last item is committed. The test terminates the app, revokes the pointer, relaunches, restores access and explicitly retries. It checks one matching iOS ledger entry, sold-out stock, an empty cart and no recovery prompt on the next launch. No service account, QR flow or real payment is involved.

## Before a physical iPhone trial (not enabled)

1. Start offline. After explicit device and signing approval, use a separate development bundle ID, an approved test iPhone in Developer Mode and a Mac with compatible Xcode. Build a separate host for the `iosArm64` debug framework using sample data only. Leave `DeviceMenu` and its simulator-only guard intact. Check keyboard, safe areas, large text, VoiceOver, rotation and next-customer reset.
2. Plan a separate, approved non-production environment before testing enrollment. `127.0.0.1` on the phone is the phone, not the Mac. Do not expose emulator ports, copy fixture admin credentials, bypass TLS or reuse production settings. Require an isolated test project, authenticated HTTPS backend, restricted test identities, manager-approved registration, rules parity and disposable inventory. No QR or payment provider.
3. Agree on a staff reconciliation procedure and retention limit for unresolved orders before sharing hardware. With synthetic data, check locked storage, interrupted network, process termination, identity change, revocation, and repeated retries. Require one unpaid ledger entry, one stock decrement and no name visible to the next customer. Stop on any cross-branch data, duplicate, unexpected endpoint or missing recovery. Revoke test access and reconcile fixtures after the run.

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
