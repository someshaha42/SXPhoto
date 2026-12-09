import com.android.apksig.ApkVerifier
import java.io.File
import java.io.FileInputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Properties
import java.util.zip.ZipFile

// import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  // alias(libs.plugins.google.services)
}

val versionPropsFile = rootProject.file("version.properties")
val versionProps = Properties().apply {
  if (!versionPropsFile.exists()) {
    throw GradleException("Missing centralized version file: ${versionPropsFile.absolutePath}")
  }
  FileInputStream(versionPropsFile).use { load(it) }
}
val resolvedVersionCode = versionProps.getProperty("VERSION_CODE")?.trim()?.toIntOrNull()
  ?.takeIf { it >= 1 }
  ?: throw GradleException("Invalid or missing VERSION_CODE in version.properties")
val resolvedVersionName = versionProps.getProperty("VERSION_NAME")?.trim()
  ?.takeIf { it.isNotEmpty() }
  ?: throw GradleException("Invalid or missing VERSION_NAME in version.properties")

val releaseSigningPropsFile = rootProject.file("signing/release-signing.properties")
val releaseSigningProps = Properties().apply {
  if (releaseSigningPropsFile.exists()) {
    FileInputStream(releaseSigningPropsFile).use { load(it) }
  }
}

val resolvedReleaseKeystorePath = System.getenv("KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
  ?: releaseSigningProps.getProperty("KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
  ?: "${rootDir}/my-upload-key.jks"
val resolvedReleaseKeystoreFile = File(resolvedReleaseKeystorePath).let {
  if (it.isAbsolute) it else rootProject.file(resolvedReleaseKeystorePath)
}
val resolvedReleaseKeyAlias = System.getenv("RELEASE_KEY_ALIAS")?.takeIf { it.isNotBlank() }
  ?: releaseSigningProps.getProperty("KEY_ALIAS")?.takeIf { it.isNotBlank() }
  ?: "upload"
val resolvedReleaseStorePassword = System.getenv("STORE_PASSWORD")?.takeIf { it.isNotBlank() }
  ?: releaseSigningProps.getProperty("STORE_PASSWORD")?.takeIf { it.isNotBlank() }
val resolvedReleaseKeyPassword = System.getenv("KEY_PASSWORD")?.takeIf { it.isNotBlank() }
  ?: releaseSigningProps.getProperty("KEY_PASSWORD")?.takeIf { it.isNotBlank() }

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  val sdkRootPath = System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME")
  val installedNdkDir = sdkRootPath?.let { root ->
    file("$root/ndk").listFiles()
      ?.filter {
        it.isDirectory &&
          file("${it.absolutePath}/source.properties").exists() &&
          file("${it.absolutePath}/build/cmake/android.toolchain.cmake").exists()
      }
      ?.maxByOrNull { it.name }
  }
  val hasNativeNdkToolchain = sdkRootPath != null &&
    installedNdkDir != null &&
    file("$sdkRootPath/cmake/3.22.1").exists()
  installedNdkDir?.takeIf { hasNativeNdkToolchain }?.let {
    ndkVersion = it.name
  }

  defaultConfig {
    applicationId = "com.aistudio.pixelforge.mrxkqp"
    minSdk = 36
    targetSdk = 36
    versionCode = resolvedVersionCode
    versionName = resolvedVersionName

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    ndk {
      abiFilters.clear()
      abiFilters.add("arm64-v8a")
    }

    if (hasNativeNdkToolchain) {
      externalNativeBuild {
        cmake {
          cppFlags += listOf("-std=c++17", "-O3")
        }
      }
    }
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      storeFile = resolvedReleaseKeystoreFile
      storePassword = resolvedReleaseStorePassword
      keyAlias = resolvedReleaseKeyAlias
      keyPassword = resolvedReleaseKeyPassword
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all { testTask ->
        val cachedRobolectricDir = file("/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7")
        val homeM2 = file("${System.getProperty("user.home")}/.m2/repository")
        if (cachedRobolectricDir.exists() && !homeM2.exists()) {
          testTask.systemProperty("robolectric.offline", "true")
          testTask.systemProperty("robolectric.dependency.dir", cachedRobolectricDir.absolutePath)
        }
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  if (hasNativeNdkToolchain) {
    externalNativeBuild {
      cmake {
        path = file("src/main/cpp/CMakeLists.txt")
        version = "3.22.1"
      }
    }
  }
  packaging {
    jniLibs {
      excludes += listOf(
        "lib/armeabi/**",
        "lib/armeabi-v7a/**",
        "lib/x86/**",
        "lib/x86_64/**"
      )
    }
  }
  sourceSets {
    getByName("main") {
      kotlin.directories.add("${rootDir}/effects/engine")
      assets.directories.add("${rootDir}/effects")
    }
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

// googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.serialization.json)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  // implementation(libs.onnxruntime.android)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)

  // Media3 dependencies for FrameScope player and cropper
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.ui.compose)
  // implementation(libs.androidx.media3.ui)
  // implementation(libs.androidx.media3.transformer)
  // implementation(libs.androidx.media3.effect)
  // implementation(libs.androidx.media3.common)

  // Archive Extraction (ZIP, 7Z, TAR, GZIP, BZIP2, XZ, RAR) & WOFF2 Brotli
  implementation(libs.commons.compress)
  implementation(libs.tukaani.xz)
  implementation(libs.junrar)
  implementation(libs.brotli.dec)

  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}

val validateProtectedUi by tasks.registering(Exec::class) {
  group = "verification"
  description = "Validates protected Kotlin + Jetpack Compose UI baseline, SHA-256 checksums, and zero-Java/XML-UI rules."
  workingDir = rootDir
  commandLine("bash", "${rootDir}/scripts/validate-ui.sh")
}

abstract class VerifyReleaseSigningConfigTask : DefaultTask() {
  @get:InputFile
  abstract val expectedFingerprintFile: RegularFileProperty

  @get:Input
  abstract val keystorePathProp: Property<String>

  @get:Input
  abstract val keyAliasProp: Property<String>

  @get:Internal
  abstract val storePasswordProp: Property<String>

  @get:Internal
  abstract val keyPasswordProp: Property<String>

  @get:Input
  @get:Optional
  abstract val allowEphemeralCiKeystoreProp: Property<String>

  @TaskAction
  fun verify() {
    val allowEphemeral = allowEphemeralCiKeystoreProp.orNull.equals("true", ignoreCase = true)
    val fpFile = expectedFingerprintFile.get().asFile
    val fpProps = Properties().apply { FileInputStream(fpFile).use { load(it) } }
    val expectedAlias = fpProps.getProperty("KEY_ALIAS")?.trim().orEmpty()
    val expectedSha256 = fpProps.getProperty("SHA256")?.trim().orEmpty()
    if (expectedAlias.isEmpty() || expectedSha256.isEmpty()) {
      throw GradleException("Missing KEY_ALIAS or SHA256 in ${fpFile.absolutePath}")
    }

    val keystorePath = keystorePathProp.get()
    val keystoreFile = File(keystorePath)
    if (!keystoreFile.exists() || !keystoreFile.isFile) {
      throw GradleException("Permanent release keystore not found at ${keystoreFile.absolutePath}")
    }
    if (keystoreFile.name == "debug.keystore") {
      throw GradleException("Refusing to sign a Release build with debug.keystore")
    }

    val alias = keyAliasProp.get()
    if (alias != expectedAlias) {
      throw GradleException("Release key alias mismatch: configured='$alias', expected='$expectedAlias'")
    }

    val storePass = storePasswordProp.orNull.orEmpty()
    val keyPass = keyPasswordProp.orNull.orEmpty()
    if (storePass.isEmpty() || keyPass.isEmpty()) {
      throw GradleException(
        "Release signing credentials are missing. Provide STORE_PASSWORD/KEY_PASSWORD env vars or signing/release-signing.properties."
      )
    }

    val ks = KeyStore.getInstance(KeyStore.getDefaultType())
    FileInputStream(keystoreFile).use { ks.load(it, storePass.toCharArray()) }

    if (!ks.containsAlias(alias) || !ks.isKeyEntry(alias)) {
      throw GradleException("Alias '$alias' key entry not found in ${keystoreFile.name}")
    }
    val key = ks.getKey(alias, keyPass.toCharArray())
      ?: throw GradleException("Unable to unlock key alias '$alias' with configured key password")
    if (key.encoded == null && key.algorithm.isBlank()) {
      throw GradleException("Invalid private key entry for alias '$alias'")
    }

    val cert = ks.getCertificate(alias) as? X509Certificate
      ?: throw GradleException("X509Certificate not found for alias '$alias'")
    val digestBytes = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
    val actualSha256 = digestBytes.joinToString(":") { "%02X".format(it) }

    if (allowEphemeral) {
      logger.lifecycle("[Release-Signing] Ephemeral CI keystore verified '${keystoreFile.name}', alias '$alias', SHA-256: $actualSha256")
    } else {
      if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
        throw GradleException(
          "Permanent release signing certificate SHA-256 mismatch!\n" +
            "Expected: $expectedSha256\n" +
            "Actual:   $actualSha256"
        )
      }
      logger.lifecycle("[Release-Signing] Verified keystore '${keystoreFile.name}', alias '$alias', SHA-256: $actualSha256")
    }
  }
}

abstract class VerifyReleaseApkSignatureTask : DefaultTask() {
  @get:InputFile
  abstract val expectedFingerprintFile: RegularFileProperty

  @get:InputFile
  abstract val apkFile: RegularFileProperty

  @get:Input
  @get:Optional
  abstract val apksignerExecutable: Property<String>

  @get:Input
  @get:Optional
  abstract val allowEphemeralCiKeystoreProp: Property<String>

  @get:Input
  @get:Optional
  abstract val keystorePathProp: Property<String>

  @get:Input
  @get:Optional
  abstract val keyAliasProp: Property<String>

  @get:Internal
  abstract val storePasswordProp: Property<String>

  @TaskAction
  fun verify() {
    val apk = apkFile.get().asFile
    if (!apk.exists() || !apk.isFile) {
      throw GradleException("Signed Release APK not found at ${apk.absolutePath}")
    }

    val allowEphemeral = allowEphemeralCiKeystoreProp.orNull.equals("true", ignoreCase = true)
    val expectedSha256 = if (allowEphemeral) {
      val ksFile = File(keystorePathProp.orNull.orEmpty())
      val alias = keyAliasProp.orNull.orEmpty()
      val storePass = storePasswordProp.orNull.orEmpty()
      val ks = KeyStore.getInstance(KeyStore.getDefaultType())
      FileInputStream(ksFile).use { ks.load(it, storePass.toCharArray()) }
      val cert = ks.getCertificate(alias) as? X509Certificate
        ?: throw GradleException("X509Certificate not found for ephemeral alias '$alias'")
      MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }
    } else {
      val fpFile = expectedFingerprintFile.get().asFile
      val fpProps = Properties().apply { FileInputStream(fpFile).use { load(it) } }
      fpProps.getProperty("SHA256")?.trim().orEmpty()
    }
    val expectedNormalized = expectedSha256.replace(":", "").lowercase()
    if (expectedNormalized.length != 64) {
      throw GradleException("Invalid expected SHA-256 fingerprint")
    }

    val apksignerPath = apksignerExecutable.orNull?.takeIf { File(it).exists() }
      ?: throw GradleException("Android SDK apksigner tool not found; cannot verify APK signature.")

    val proc = ProcessBuilder(apksignerPath, "verify", "--verbose", "--print-certs", apk.absolutePath)
      .redirectErrorStream(true)
      .start()
    val output = proc.inputStream.bufferedReader().readText()
    val exit = proc.waitFor()
    if (exit != 0) {
      throw GradleException("apksigner verification failed for ${apk.name}:\n$output")
    }

    val verifierResult = ApkVerifier.Builder(apk).build().verify()
    if (!verifierResult.isVerified) {
      throw GradleException("ApkVerifier rejected ${apk.name}: ${verifierResult.errors}")
    }

    val certDigests = verifierResult.signerCertificates.map { cert ->
      MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        .joinToString("") { "%02x".format(it) }
    }

    val parsedFromCli = Regex("certificate\\s+SHA-256\\s+digest:\\s*([0-9a-fA-F:]{64,95})", RegexOption.IGNORE_CASE)
      .find(output)
      ?.groupValues
      ?.getOrNull(1)
      ?.replace(":", "")
      ?.lowercase()

    val actualNormalized = certDigests.firstOrNull()
      ?: parsedFromCli
      ?: throw GradleException("Could not determine signer SHA-256 digest for ${apk.name}. apksigner output:\n$output")

    if (actualNormalized != expectedNormalized) {
      throw GradleException(
        "Signed Release APK SHA-256 mismatch!\n" +
          "Expected: $expectedNormalized\n" +
          "Actual:   $actualNormalized"
      )
    }

    ZipFile(apk).use { zip ->
      val leakedEntries = zip.entries().asSequence()
        .map { it.name }
        .filter { name ->
          val lower = name.lowercase()
          lower.endsWith(".jks") ||
            lower.endsWith(".keystore") ||
            lower.endsWith(".p12") ||
            lower.endsWith(".bks") ||
            lower.endsWith(".b64") ||
            lower.endsWith(".local.txt") ||
            lower.contains("release-signing.properties") ||
            lower.contains("my-upload-key")
        }
        .toList()
      if (leakedEntries.isNotEmpty()) {
        throw GradleException("Private signing material detected inside Release APK: $leakedEntries")
      }
    }

    logger.lifecycle("[Release-Signing] Verified signed Release APK '${apk.name}' (SHA-256: $expectedSha256)")
  }
}

val resolvedSdkRoot = System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME")
val resolvedApksigner = resolvedSdkRoot?.let { root ->
  file("$root/build-tools").listFiles()
    ?.filter { it.isDirectory && file("${it.absolutePath}/apksigner").exists() }
    ?.maxByOrNull { it.name }
    ?.let { "${it.absolutePath}/apksigner" }
}

val allowEphemeralCiKeystore = System.getenv("ALLOW_EPHEMERAL_CI_KEYSTORE") ?: "false"

val verifyReleaseSigningConfig by tasks.registering(VerifyReleaseSigningConfigTask::class) {
  group = "verification"
  description = "Verifies permanent release keystore, alias, and SHA-256 fingerprint before Release builds."
  expectedFingerprintFile.set(rootProject.layout.projectDirectory.file("signing/release-signing.sha256"))
  keystorePathProp.set(resolvedReleaseKeystoreFile.absolutePath)
  keyAliasProp.set(resolvedReleaseKeyAlias)
  storePasswordProp.set(resolvedReleaseStorePassword ?: "")
  keyPasswordProp.set(resolvedReleaseKeyPassword ?: "")
  allowEphemeralCiKeystoreProp.set(allowEphemeralCiKeystore)
}

val verifyReleaseApkSignature by tasks.registering(VerifyReleaseApkSignatureTask::class) {
  group = "verification"
  description = "Verifies signed Release APK certificate SHA-256 fingerprint and checks for leaked signing material."
  expectedFingerprintFile.set(rootProject.layout.projectDirectory.file("signing/release-signing.sha256"))
  apkFile.set(layout.buildDirectory.file("outputs/apk/release/app-release.apk"))
  apksignerExecutable.set(resolvedApksigner ?: "")
  allowEphemeralCiKeystoreProp.set(allowEphemeralCiKeystore)
  keystorePathProp.set(resolvedReleaseKeystoreFile.absolutePath)
  keyAliasProp.set(resolvedReleaseKeyAlias)
  storePasswordProp.set(resolvedReleaseStorePassword ?: "")
  mustRunAfter(tasks.matching { it.name == "packageRelease" })
}

tasks.matching {
  it.name == "packageRelease" || it.name == "bundleRelease" || it.name == "signReleaseBundle"
}.configureEach {
  dependsOn(verifyReleaseSigningConfig)
}

tasks.matching { it.name == "packageRelease" }.configureEach {
  finalizedBy(verifyReleaseApkSignature)
}

tasks.matching { it.name == "assembleRelease" }.configureEach {
  dependsOn(verifyReleaseSigningConfig, verifyReleaseApkSignature)
}




