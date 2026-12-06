# AGENTS.md — PixelForge Architecture & UI Protection Policy

## 1. Core Stack & Language Mandate
- **Language**: 100% **Kotlin** only. Do **NOT** create `.java` files anywhere in `app/src/`.
- **UI Framework**: 100% **Jetpack Compose + Material 3** only. Do **NOT** create XML layouts (`res/layout*`), XML animations (`res/anim*`, `res/animator*`), XML style/theme/color/dimen files (`res/values/colors.xml`, `themes.xml`, `dimens.xml`), or View/XML hybrids.
- **Allowed XMLs**: Only required Android system config XMLs (`AndroidManifest.xml`, `res/values/strings.xml`, `res/xml/*`, and adaptive launcher icon XMLs).
- **Compatibility**: Support Android 6+ runtime floor with Android 16 (API 36 / 36.1) & Android 17 (API 37) readiness via `LegacyCompatBridge.kt` and native Android APIs.

## 2. Visual Design System (Locked Baseline)
Every screen, modal, drawer, and tool panel follows the unified **Glassmorphism + Neumorphic + Minimalist** design language in `app/src/main/java/com/example/ui/theme/StyleSystem.kt`, `Color.kt`, and `Theme.kt`:
- **Glassmorphism**: `StudioAtmosphericBackground` gradient backdrop with frosted `Modifier.glassSurface(...)` containers and luminous hairline borders.
- **Neumorphic**: Pure-Compose `Modifier.neumorphicRaised(...)` and `Modifier.neumorphicRecessed(...)` surfaces with dual highlight/shadow depth.
- **Minimalist**: High-contrast typography, clean spacing, and vibrant `MinimalistRoyalBlue` (`#1E6BFF`) pill CTAs (`RoundedCornerShape(999.dp)`).

## 3. Protected UI Baseline Rules
All UI files listed in `protection/protected-ui-files.txt` are locked against the verified Git baseline (`protection/ui-baseline.commit`) and SHA-256 checksums (`protection/ui-baseline.sha256`).
- **Do NOT** alter, delete, or add files under:
  - `app/src/main/java/com/example/MainActivity.kt`
  - `app/src/main/java/com/example/ui/**`
  - `app/src/main/res/font/**`
  - `app/src/main/res/drawable/**`, `app/src/main/res/drawable-xhdpi/**`, `app/src/main/res/mipmap-*/**`
- Preserve all `Modifier.testTag(...)` identifiers and `Creator View` (`alpha = 0f`) mount/click behavior.

## 4. Automated Validation
Every Gradle build automatically executes `:app:validateProtectedUi` before `preBuild`, and CI enforces `.github/workflows/ui-protection.yml`.
To run verification manually:
```bash
bash scripts/validate-ui.sh
gradle :app:testDebugUnitTest
```
