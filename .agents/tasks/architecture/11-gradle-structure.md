# Jana – Gradle Multi-Project Structure

> Cross-references: [01-system-architecture.md](01-system-architecture.md) · [02-backend-architecture.md](02-backend-architecture.md) · [10-development-roadmap.md](10-development-roadmap.md)

---

## 1. Workspace Layout

The Jana workspace is rooted at `d:\AndroidApps\JANA\`. Each subdirectory is an **independent Gradle project** with its own `settings.gradle.kts`. There is no single root Gradle project spanning all projects. Projects communicate only via HTTP (backend ↔ clients) and Maven-local or composite-build references (clients ↔ shared library).

```
JANA/
├── jana-backend/                  ← Existing Spring Boot backend (stays as-is)
│   ├── build.gradle.kts
│   ├── settings.gradle.kts        (rootProject.name = "jana-backend")
│   ├── gradle/
│   │   └── wrapper/
│   │       └── gradle-wrapper.properties   (Gradle 9.3.0)
│   └── src/main/kotlin/com/jana/ ...
│
├── jana-shared/                   ← NEW: Kotlin Multiplatform shared library
│   ├── build.gradle.kts
│   ├── settings.gradle.kts
│   ├── gradle/
│   │   ├── libs.versions.toml
│   │   └── wrapper/
│   └── modules/
│       ├── core/                  (BaseViewModel, MVI primitives, navigation)
│       ├── network/               (Ktor client, auth interceptor, error handling)
│       ├── data/                  (Room base, DataStore)
│       ├── design/                (Material 3 tokens, shared composables)
│       └── resources/             (string resources, icons)
│
├── jana-student/                  ← NEW: Student app
│   ├── build.gradle.kts
│   ├── settings.gradle.kts
│   ├── gradle/
│   │   ├── libs.versions.toml
│   │   └── wrapper/
│   ├── app/                       (platform entry points, DI wiring, navigation root)
│   ├── feature-auth/
│   ├── feature-teacher-discovery/
│   ├── feature-subscriptions/
│   ├── feature-live-lessons/
│   ├── feature-courses/
│   ├── feature-exams/
│   ├── feature-ai/
│   ├── feature-messaging/
│   ├── feature-notifications/
│   └── feature-profile/
│
├── jana-teacher/                  ← NEW: Teacher app
│   ├── build.gradle.kts
│   ├── settings.gradle.kts
│   ├── gradle/
│   │   ├── libs.versions.toml
│   │   └── wrapper/
│   ├── app/
│   ├── feature-auth/
│   ├── feature-dashboard/
│   ├── feature-branding/
│   ├── feature-students/
│   ├── feature-live-lessons/
│   ├── feature-courses/
│   ├── feature-exams/
│   ├── feature-messaging/
│   ├── feature-subscriptions/
│   ├── feature-payments/
│   └── feature-settings/
│
├── jana-admin/                    ← NEW: Admin app
│   ├── build.gradle.kts
│   ├── settings.gradle.kts
│   ├── gradle/
│   │   ├���─ libs.versions.toml
│   │   └── wrapper/
│   ├── app/
│   ├── feature-auth/
│   ├── feature-dashboard/
│   ├── feature-users/
│   ├── feature-teachers/
│   ├── feature-parents/
│   ├── feature-courses/
│   ├── feature-exams/
│   ├── feature-payments/
│   ├── feature-reports/
│   ├── feature-roles/
│   └── feature-audit-logs/
│
└── jana-parent/                   ← NEW: Parent app
    ├── build.gradle.kts
    ├── settings.gradle.kts
    ├── gradle/
    │   ├── libs.versions.toml
    │   └── wrapper/
    ├── app/
    ├── feature-auth/
    ├── feature-children/
    ├── feature-progress/
    ├── feature-notifications/
    └── feature-messaging/
```

---

## 2. How the Existing Backend Fits

The backend project at `d:\AndroidApps\JANA\jana-backend` is **kept as-is** with no relocation or structural changes.

- It is a **single-module Gradle project** (`rootProject.name = "jana-backend"` with one `build.gradle.kts` and one deployable JAR).
- It has no Gradle relationship with the frontend projects. It communicates with them exclusively over HTTP.
- Gradle wrapper is pinned to **9.3.0** (from `gradle-wrapper.properties`). Frontend projects should use the same wrapper version for consistency.
- When the frontend needs a new API: add it to the backend first (following the workflow in [10-development-roadmap.md](10-development-roadmap.md)), merge it, deploy to `dev`, then implement the client-side feature.

No composite-build reference between backend and frontend is needed or recommended.

---

## 3. Jana Shared Library — Module Structure

`jana-shared` is a Kotlin Multiplatform library consumed by all four apps via composite builds (see §6). It is **not** published to a remote repository during development; it is included locally.

### Module: `core`

```
modules/core/
├── build.gradle.kts
└── src/
    └── commonMain/kotlin/com/jana/shared/core/
        ├── viewmodel/
        │   ├── BaseViewModel.kt         (ViewModel + StateFlow<S> + SharedFlow<E>)
        │   ├── UiState.kt               (sealed interface marker)
        │   ├── Intent.kt                (sealed interface marker)
        │   └── Effect.kt                (sealed interface marker)
        ├── navigation/
        │   ├── NavRoute.kt              (sealed interface for Navigation 3 destinations)
        │   └── NavManager.kt            (wrapper around Navigation 3 controller)
        ├── language/
        │   ├── Language.kt              (enum: AR, EN)
        │   └── LanguageManager.kt       (DataStore-backed, RTL/LTR detection)
        └── result/
            ├── Result.kt                (sealed class: Success, Error, Loading)
            └── ResultMapper.kt          (Ktor response → Result<T>)
```

### Module: `network`

```
modules/network/
├── build.gradle.kts
└── src/
    └── commonMain/kotlin/com/jana/shared/network/
        ├── client/
        │   ├── HttpClientFactory.kt     (Ktor HttpClient: JSON, ContentNegotiation, Logging)
        │   └── KtorClientModule.kt      (Koin module)
        ├── interceptor/
        │   ├── AuthPlugin.kt            (Ktor plugin: injects Bearer token from DataStore)
        │   └── TokenRefreshPlugin.kt    (Ktor plugin: on 401 TOKEN_EXPIRED → refresh + retry)
        ├── error/
        │   ├── ApiError.kt              (data class matching error envelope: code, message, timestamp)
        │   └── ApiException.kt          (RuntimeException wrapping ApiError)
        └── config/
            └── NetworkConfig.kt         (base URL per build flavor)
```

### Module: `data`

```
modules/data/
├── build.gradle.kts
└── src/
    ├── commonMain/kotlin/com/jana/shared/data/
    │   ├── room/
    │   │   ├── AppDatabase.kt           (abstract RoomDatabase; each app adds its own @Database)
    │   │   └── BaseDao.kt               (generic DAO with insert/update/delete/findById)
    │   └── datastore/
    │       ├── SessionStore.kt          (accessToken, refreshToken, userId, role)
    │       └── PreferencesStore.kt      (language, theme, selectedTeacherId)
    └── androidMain/kotlin/com/jana/shared/data/
        └── room/
            └── DatabaseBuilder.kt       (android Room builder with Context)
```

### Module: `design`

```
modules/design/
├── build.gradle.kts
└── src/
    └── commonMain/kotlin/com/jana/shared/design/
        ├── theme/
        │   ├── JanaTheme.kt             (MaterialTheme wrapper; supports teacher-branded colors)
        │   ├── JanaColors.kt            (default palette)
        │   └── JanaTypography.kt        (Cairo + Inter fonts)
        └── components/
            ├── JanaScaffold.kt
            ├── JanaTopBar.kt
            ├── LoadingOverlay.kt
            ├── ErrorState.kt
            ├── JanaButton.kt
            └── JanaTextField.kt
```

### Module: `resources`

```
modules/resources/
├── build.gradle.kts
└── src/
    └── commonMain/
        └── composeResources/
            ├── values/strings.en.xml
            ├── values-ar/strings.ar.xml
            └── drawable/                (shared SVG icons)
```

---

## 4. Per-App Feature Module Structure

Every feature module in every app follows the same Clean Architecture layout across source sets.

```
feature-auth/
├── build.gradle.kts
└── src/
    ├── commonMain/kotlin/com/jana/<app>/auth/
    │   ├── data/
    │   │   ├── datasource/
    │   │   │   ├── remote/
    │   │   │   │   ├── AuthApiService.kt        (Ktor calls)
    │   │   │   │   └── AuthDtos.kt              (network request/response models)
    │   │   │   └── local/
    │   │   │       └── SessionDao.kt            (Room DAO for cached session)
    │   │   └── repository/
    │   │       └── AuthRepositoryImpl.kt        (implements domain interface)
    │   ├── domain/
    │   │   ├── model/
    │   │   │   └── User.kt                      (domain entity)
    │   │   ├── repository/
    │   │   │   └── AuthRepository.kt            (interface)
    │   │   └── usecase/
    │   │       ├── LoginUseCase.kt
    │   │       ├── RegisterUseCase.kt
    │   │       ├── LogoutUseCase.kt
    │   │       └── RefreshTokenUseCase.kt
    │   └── presentation/
    │       ├── LoginUiState.kt
    │       ├── LoginIntent.kt
    │       ├── LoginEffect.kt
    │       ├── LoginViewModel.kt
    │       └── screen/
    │           ├── LoginScreen.kt
    │           └── RegisterScreen.kt
    │
    ├── androidMain/kotlin/com/jana/<app>/auth/   (android-specific: Google Sign-In)
    ├── iosMain/kotlin/com/jana/<app>/auth/        (iOS-specific: ASAuthorizationController)
    └── desktopMain/kotlin/com/jana/<app>/auth/   (desktop-specific: no OAuth UI)
```

**Rules:**
- `domain/` has zero dependencies on Android/iOS/Desktop classes, Ktor, or Room. It is pure Kotlin.
- `data/` depends on `domain/` interfaces only.
- `presentation/` depends on `domain/` and `jana-shared:core`.
- No feature module imports another feature module. Navigation between features uses `NavRoute` destinations injected by the `app/` module.

---

## 5. App Module Structure

The `app/` module in each project is the only module allowed to depend on all feature modules. It wires navigation and DI.

```
app/
├── build.gradle.kts
└── src/
    ├── commonMain/kotlin/com/jana/student/
    │   ├── App.kt                              (Compose root entry point)
    │   ├── navigation/
    │   │   └── StudentNavGraph.kt              (Navigation 3 root graph)
    │   └── di/
    │       └── AppModule.kt                    (aggregates all feature Koin modules)
    │
    ├── androidMain/kotlin/com/jana/student/
    │   ├── MainActivity.kt
    │   └── JanaStudentApplication.kt           (Koin.startKoin{...})
    │
    ├── iosMain/kotlin/com/jana/student/
    │   └── MainViewController.kt               (exported @ObjCName for Swift)
    │
    └── desktopMain/kotlin/com/jana/student/
        └── main.kt                             (application { Window(...) { App() } })
```

---

## 6. settings.gradle.kts Sketches

### jana-shared/settings.gradle.kts

```kotlin
rootProject.name = "jana-shared"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":modules:core")
include(":modules:network")
include(":modules:data")
include(":modules:design")
include(":modules:resources")
```

### jana-student/settings.gradle.kts

```kotlin
rootProject.name = "jana-student"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

// Composite build: jana-shared is a sibling directory
includeBuild("../jana-shared")

include(":app")
include(":feature-auth")
include(":feature-teacher-discovery")
include(":feature-subscriptions")
include(":feature-live-lessons")
include(":feature-courses")
include(":feature-exams")
include(":feature-ai")
include(":feature-messaging")
include(":feature-notifications")
include(":feature-profile")
```

> Other app settings files (`jana-teacher`, `jana-admin`, `jana-parent`) follow the identical pattern with their own feature module list. All include `includeBuild("../jana-shared")`.

### jana-student/app/build.gradle.kts (sketch)

```kotlin
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.googleServices)       // google-services.json per flavor
}

kotlin {
    androidTarget {
        compilations.all { kotlinOptions { jvmTarget = "17" } }
    }
    iosX64(); iosArm64(); iosSimulatorArm64()
    jvm("desktop")

    sourceSets {
        commonMain.dependencies {
            implementation(projects.featureAuth)
            implementation(projects.featureTeacherDiscovery)
            implementation(projects.featureSubscriptions)
            implementation(projects.featureLiveLessons)
            implementation(projects.featureCourses)
            implementation(projects.featureExams)
            implementation(projects.featureAi)
            implementation(projects.featureMessaging)
            implementation(projects.featureNotifications)
            implementation(projects.featureProfile)
            // shared library via composite build
            implementation("com.jana.shared:core")
            implementation("com.jana.shared:network")
            implementation("com.jana.shared:data")
            implementation("com.jana.shared:design")
            implementation("com.jana.shared:resources")
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.firebase.messaging)
        }
        val desktopMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
            }
        }
    }
}

android {
    namespace = "com.jana.student"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        applicationId = "com.jana.student"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0.0"
    }
    flavorDimensions += "environment"
    productFlavors {
        create("dev") {
            dimension = "environment"
            applicationIdSuffix = ".dev"
            buildConfigField("String", "BASE_URL", "\"https://dev.api.jana.app/api/v1\"")
        }
        create("staging") {
            dimension = "environment"
            applicationIdSuffix = ".staging"
            buildConfigField("String", "BASE_URL", "\"https://staging.api.jana.app/api/v1\"")
        }
        create("prod") {
            dimension = "environment"
            buildConfigField("String", "BASE_URL", "\"https://api.jana.app/api/v1\"")
        }
    }
    buildTypes {
        debug { isDebuggable = true; isMinifyEnabled = false }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    signingConfigs {
        create("release") {
            storeFile = file(findProperty("KEYSTORE_PATH") ?: "keystore/release.jks")
            storePassword = findProperty("KEYSTORE_PASSWORD") as String? ?: ""
            keyAlias = findProperty("KEY_ALIAS") as String? ?: ""
            keyPassword = findProperty("KEY_PASSWORD") as String? ?: ""
        }
    }
    buildFeatures { buildConfig = true; compose = true }
}

compose.desktop {
    application {
        mainClass = "com.jana.student.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Jana Student"
            packageVersion = "1.0.0"
        }
    }
}
```

---

## 7. Version Catalog — `gradle/libs.versions.toml`

A single `libs.versions.toml` is maintained inside each frontend project's `gradle/` directory. All frontend projects use the same catalog content (copy or symlink). The backend does not use a version catalog.

```toml
[versions]
# Platform
kotlin                 = "2.1.10"
agp                    = "8.5.2"
java                   = "17"
android-minSdk         = "26"
android-targetSdk      = "35"
android-compileSdk     = "35"

# Compose Multiplatform
compose-multiplatform  = "1.7.3"
compose-compiler       = "2.1.10"

# Coroutines
coroutines             = "1.8.1"

# Serialization
serialization          = "1.7.3"

# Ktor (HTTP client)
ktor                   = "3.1.0"

# Room (Multiplatform)
room                   = "2.7.0"

# DataStore
datastore              = "1.1.1"

# Koin (DI)
koin                   = "4.0.1"

# Navigation 3
navigation             = "2.9.0-alpha04"

# Firebase
firebase-bom           = "33.5.0"

# Testing
kotest                 = "5.9.1"
turbine                = "1.1.0"
mockk                  = "1.13.12"

[libraries]
# Kotlin stdlib / coroutines
kotlin-stdlib                    = { module = "org.jetbrains.kotlin:kotlin-stdlib", version.ref = "kotlin" }
kotlinx-coroutines-core          = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-core", version.ref = "coroutines" }
kotlinx-serialization-json       = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "serialization" }

# Ktor client
ktor-client-core                 = { module = "io.ktor:ktor-client-core", version.ref = "ktor" }
ktor-client-content-negotiation  = { module = "io.ktor:ktor-client-content-negotiation", version.ref = "ktor" }
ktor-serialization-json          = { module = "io.ktor:ktor-serialization-kotlinx-json", version.ref = "ktor" }
ktor-client-logging              = { module = "io.ktor:ktor-client-logging", version.ref = "ktor" }
ktor-client-websockets           = { module = "io.ktor:ktor-client-websockets", version.ref = "ktor" }
ktor-client-auth                 = { module = "io.ktor:ktor-client-auth", version.ref = "ktor" }
ktor-client-android              = { module = "io.ktor:ktor-client-android", version.ref = "ktor" }
ktor-client-darwin               = { module = "io.ktor:ktor-client-darwin", version.ref = "ktor" }
ktor-client-cio                  = { module = "io.ktor:ktor-client-cio", version.ref = "ktor" }

# Room
room-runtime                     = { module = "androidx.room:room-runtime", version.ref = "room" }
room-compiler                    = { module = "androidx.room:room-compiler", version.ref = "room" }

# DataStore
datastore-preferences-core       = { module = "androidx.datastore:datastore-preferences-core", version.ref = "datastore" }

# Koin
koin-core                        = { module = "io.insert-koin:koin-core", version.ref = "koin" }
koin-compose                     = { module = "io.insert-koin:koin-compose", version.ref = "koin" }
koin-compose-viewmodel           = { module = "io.insert-koin:koin-compose-viewmodel", version.ref = "koin" }

# Navigation 3
navigation-compose               = { module = "androidx.navigation:navigation-compose", version.ref = "navigation" }

# Android
androidx-activity-compose        = { module = "androidx.activity:activity-compose", version = "1.9.3" }

# Firebase
firebase-bom                     = { module = "com.google.firebase:firebase-bom", version.ref = "firebase-bom" }
firebase-messaging               = { module = "com.google.firebase:firebase-messaging-ktx" }

# Testing
kotest-assertions                = { module = "io.kotest:kotest-assertions-core", version.ref = "kotest" }
turbine                          = { module = "app.cash.turbine:turbine", version.ref = "turbine" }
mockk                            = { module = "io.mockk:mockk", version.ref = "mockk" }
kotlinx-coroutines-test          = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutines" }

[plugins]
kotlinMultiplatform              = { id = "org.jetbrains.kotlin.multiplatform", version.ref = "kotlin" }
composeMultiplatform             = { id = "org.jetbrains.compose", version.ref = "compose-multiplatform" }
composeCompiler                  = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "compose-compiler" }
androidApplication               = { id = "com.android.application", version.ref = "agp" }
androidLibrary                   = { id = "com.android.library", version.ref = "agp" }
kotlinSerialization              = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
ksp                              = { id = "com.google.devtools.ksp", version = "2.1.10-1.0.29" }
googleServices                   = { id = "com.google.gms.google-services", version = "4.4.2" }
```

---

## 8. Module Dependency Graph

The constraint is: **apps depend on `jana-shared` only; apps never depend on each other's feature modules.**

```
jana-student:app
  ├── jana-student:feature-auth
  ├── jana-student:feature-teacher-discovery
  ├── jana-student:feature-courses
  ├── ... (all student feature modules)
  └── jana-shared:core
      ├── (no external deps)

jana-student:feature-auth
  ├── jana-shared:core
  ├── jana-shared:network
  └── jana-shared:data
      └── (Room, DataStore — no Android specifics in commonMain)

jana-student:feature-courses
  ├── jana-shared:core
  ├── jana-shared:network
  └── jana-shared:design

jana-shared:network
  ├── ktor-client-core
  ├── ktor-client-content-negotiation
  ├── ktor-serialization-json
  └── ktor-client-auth

jana-shared:design
  ├── compose-multiplatform (UI)
  └── jana-shared:resources

FORBIDDEN dependencies (enforced by not including them in settings.gradle.kts):
  ✗ jana-student:feature-auth  →  jana-teacher:feature-auth
  ✗ jana-teacher:app           →  jana-student:feature-courses
  ✗ jana-admin:app             →  jana-shared:design  (OK to depend on design)
  ✗ any feature module         →  another feature module in the same app
```

Feature modules within the same app communicate only by emitting navigation effects (`Effect`) that the `app/` module's `NavGraph` handles. No direct inter-feature imports.

---

## 9. Source Set Strategy

Each KMP module has the following source sets. Implementations follow the expect/actual pattern.

```
src/
├── commonMain/          Shared Kotlin code. No Android/iOS/JVM APIs.
│                        Ktor, Room (commonMain API), DataStore, Coroutines.
├── commonTest/          Unit tests: use kotest-assertions + turbine + mockk.
│
├── androidMain/         Android specifics: Context, ExoPlayer, Google Sign-In.
├── androidUnitTest/     JVM-based unit tests with Robolectric where needed.
├── androidInstrumentedTest/   Espresso / Compose UI tests.
│
├── iosMain/             iOS specifics: AVPlayer, ASAuthorizationController.
├── iosTest/             iOS unit tests (run via Kotlin/Native test framework).
│
└── desktopMain/         Desktop JVM specifics: AWT window, desktop video player (Vlcj).
    desktopTest/
```

**expect/actual examples:**

```kotlin
// commonMain
expect fun openUrl(url: String)

// androidMain
actual fun openUrl(url: String) {
    // CustomTabsIntent.Builder().build().launchUrl(context, url.toUri())
}

// iosMain
actual fun openUrl(url: String) {
    // UIApplication.sharedApplication.openURL(NSURL(string = url)!!)
}

// desktopMain
actual fun openUrl(url: String) {
    // Desktop.getDesktop().browse(URI(url))
}
```

---

## 10. Application IDs

| App | Application ID (prod) | Application ID (dev) | Application ID (staging) |
|---|---|---|---|
| Jana Student | `com.jana.student` | `com.jana.student.dev` | `com.jana.student.staging` |
| Jana Teacher | `com.jana.teacher` | `com.jana.teacher.dev` | `com.jana.teacher.staging` |
| Jana Admin | `com.jana.admin` | `com.jana.admin.dev` | `com.jana.admin.staging` |
| Jana Parent | `com.jana.parent` | `com.jana.parent.dev` | `com.jana.parent.staging` |

iOS Bundle IDs follow the same pattern (e.g., `com.jana.student`, `com.jana.student.dev`).

Desktop application names: `Jana Student`, `Jana Teacher`, `Jana Admin`, `Jana Parent`.

---

## 11. Build Variants / Flavors

Each app has three flavors (`dev`, `staging`, `prod`) combined with two build types (`debug`, `release`):

| Variant | Flavor | Build type | Use case |
|---|---|---|---|
| `devDebug` | dev | debug | Local developer machine |
| `stagingDebug` | staging | debug | QA on staging backend |
| `stagingRelease` | staging | release | Release testing before prod |
| `prodRelease` | prod | release | Google Play / App Store / Desktop distribution |

`devDebug` and `stagingDebug` have `isDebuggable = true` and `isMinifyEnabled = false`. Network logging is enabled via Ktor's `Logging` plugin. `prodRelease` has ProGuard/R8 minification enabled.

Flavor-specific resources:
```
app/src/dev/google-services.json        (dev Firebase project)
app/src/staging/google-services.json    (staging Firebase project)
app/src/prod/google-services.json       (prod Firebase project)
```

---

## 12. Signing & Configuration Strategy

### Android signing

Signing credentials are **never** committed to source control. They are provided via:

**Local development:** `local.properties` (git-ignored)
```properties
KEYSTORE_PATH=../keystore/release.jks
KEYSTORE_PASSWORD=...
KEY_ALIAS=jana-student
KEY_PASSWORD=...
```

**CI/CD (GitHub Actions / GitLab CI):**
```yaml
env:
  KEYSTORE_PATH: ${{ secrets.KEYSTORE_PATH }}
  KEYSTORE_PASSWORD: ${{ secrets.KEYSTORE_PASSWORD }}
  KEY_ALIAS: ${{ secrets.KEY_ALIAS }}
  KEY_PASSWORD: ${{ secrets.KEY_PASSWORD }}
```

The `signingConfigs { release { ... } }` block in `app/build.gradle.kts` reads from `findProperty(...)` so the build degrades gracefully (unsigned debug builds) when credentials are absent.

### iOS signing

Managed via Xcode's automatic signing for development. CI uses `fastlane match` with a private certificates repository or App Store Connect API key.

### Runtime configuration per flavor

Each flavor defines `BuildConfig.BASE_URL` (see §6). The Ktor `HttpClientFactory` reads `NetworkConfig.baseUrl` which is provided by a Koin module that reads `BuildConfig.BASE_URL` at runtime.

**Additional per-flavor config in `BuildConfig`:**

| Field | dev | staging | prod |
|---|---|---|---|
| `BASE_URL` | `https://dev.api.jana.app/api/v1` | `https://staging.api.jana.app/api/v1` | `https://api.jana.app/api/v1` |
| `WEBSOCKET_URL` | `wss://dev.api.jana.app/ws` | `wss://staging.api.jana.app/ws` | `wss://api.jana.app/ws` |
| `ENABLE_LOGGING` | `true` | `true` | `false` |
| `FORCE_LANGUAGE` | `""` (off) | `""` (off) | `""` (off) |

Secrets (API keys) are **never** in `BuildConfig`. All keys that must be secret (Zoom, Gemini) are held by the backend only.

---

## 13. Jana Shared Library: Publication Strategy

During development the shared library is consumed via composite builds (`includeBuild("../jana-shared")`). Module coordinates used in dependency blocks:

```kotlin
// In any app feature module's build.gradle.kts
dependencies {
    implementation("com.jana.shared:core")
    implementation("com.jana.shared:network")
    implementation("com.jana.shared:data")
    implementation("com.jana.shared:design")
    implementation("com.jana.shared:resources")
}
```

Gradle resolves these coordinates from the composite build (not Maven). The `jana-shared` root `build.gradle.kts` sets `group = "com.jana.shared"` and each sub-module uses `archivesName`.

For production distribution (optional), publish to a private Maven repository (GitHub Packages or JitPack) using the `maven-publish` plugin. Each app's CI pipeline can then consume a pinned version instead of the composite build.
