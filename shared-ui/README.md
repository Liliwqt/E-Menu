# E-Menu offline preview

Run from the Android repository root with a **desktop-capable JDK** (17 or newer, not a headless-only package), a graphical session and the existing Android SDK configuration. Gradle may need network access to resolve dependencies the first time. The preview itself uses only sample products and an in-memory cart.

```sh
./gradlew -PcomposeTargets=true :shared-ui:run
```

On Linux, if the default JDK is headless, set `JAVA_HOME` to a full JDK before running the command. For a software renderer set `SKIKO_RENDER_API=SOFTWARE`. To exercise browsing, selection, cart totals, per-size stock and 320 dp / 200% text on an isolated Linux display:

```sh
SKIKO_RENDER_API=SOFTWARE xvfb-run -a ./gradlew -PcomposeTargets=true :shared:jvmTest :shared-ui:desktopTest
```

## Source boundaries

- `:shared` provides menu sections, product selection, cart and checkout validation. Android and desktop use the JVM artifact. The iOS targets use Kotlin/Native.
- Android compiles `shared-ui/src/commonMain/kotlin` with AndroidX Compose for its cart summary. It retains its native browsing layouts, Firebase integration, currency formatting, device registration and payments. Android-only builds do not require the opt-in flag.
- The desktop and iOS preview targets add `src/previewMain/kotlin` to their common sources. Neither the sample catalog nor preview navigation is part of the Android source set. No credential, order submission, payment or service configuration belongs in this preview.

## Apple follow-up (not verified on Linux)

On macOS with compatible Xcode and the Android SDK configured, the first check is:

```sh
./gradlew -PcomposeTargets=true :shared-ui:linkDebugFrameworkIosSimulatorArm64
```

The static `MenuPreview` framework has a `menuViewController()` entry point. A native iOS app still needs to host that controller and link the framework; no Xcode app, signing or distribution is included. Test on an Apple Silicon simulator before integrating with a device. Do not link the standalone `MenuOrdering` framework a second time into the preview host; the preview already includes its shared logic.
