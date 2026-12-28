import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.register
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val androidNamespace = "http://schemas.android.com/apk/res/android"
val PSEUDO_LOCALE_ACCENTED = "en-rXA"

// Repo-root notices file and the asset name it is packaged under (read by the licenses page).
val THIRD_PARTY_NOTICES_FILE = "THIRD_PARTY_NOTICES.md"
val THIRD_PARTY_NOTICES_ASSET = "third_party_notices.md"

val simpleLocaleTag = Regex("^[a-z]{2,3}(-[A-Z]{2})?$")

// Converts a BCP-47 tag to a resource qualifier: "pt-BR" -> "pt-rBR",
// "zh-Hans" -> "b+zh+Hans".
fun toResourceQualifier(tag: String): String =
    if (simpleLocaleTag.matches(tag)) tag.replace("-", "-r") else "b+" + tag.replace("-", "+")

// res/xml/locale_config.xml is the single source of truth for shipped languages.
fun supportedResourceLocales(): List<String> {
    // Read through providers.fileContents so the configuration cache tracks the file.
    // A plain file read is invisible to it: a cached configuration would keep the old
    // language list and silently strip a newly added language from the APK.
    val xml = providers
        .fileContents(layout.projectDirectory.file("src/main/res/xml/locale_config.xml"))
        .asText
        .get()
    val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder()
        .parse(InputSource(StringReader(xml)))
    val nodes = doc.getElementsByTagName("locale")
    val tags = (0 until nodes.length).map {
        (nodes.item(it) as Element).getAttributeNS(androidNamespace, "name")
    }
    if (tags.isEmpty() || tags.any(String::isBlank)) {
        throw GradleException("locale_config.xml must list at least one non-blank locale: $tags")
    }
    return tags.map(::toResourceQualifier)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.generateKotlin", "true")
}

android {
    namespace = "com.lcdcode.moodcairns"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lcdcode.moodcairns"
        minSdk = 29
        targetSdk = 35
        versionCode = 14
        versionName = "1.3.1"
        buildConfigField("String", "THIRD_PARTY_NOTICES_ASSET", "\"$THIRD_PARTY_NOTICES_ASSET\"")
        base.archivesName = "mood-cairns-$versionName"
    }

    androidResources {
        // Package only the languages the app ships. Library resources for other locales
        // are stripped. AGP passes these to aapt2 -c verbatim, so they must be resource
        // qualifiers ("en-rXA", "b+zh+Hans"), not BCP-47 tags.
        localeFilters += supportedResourceLocales()
        // en-XA pseudolocale (debug only, see isPseudoLocalesEnabled). Not ar-XB: listing
        // it also keeps every library's plain "ar" resources in release builds. Use the
        // "Force RTL layout direction" developer option for RTL checks instead.
        localeFilters += PSEUDO_LOCALE_ACCENTED
    }

    val releaseStoreFile = findProperty("MOOD_CAIRNS_STORE_FILE") as String?
    val releaseStorePassword = findProperty("MOOD_CAIRNS_STORE_PASSWORD") as String?
    val releaseKeyAlias = findProperty("MOOD_CAIRNS_KEY_ALIAS") as String?
    val releaseKeyPassword = findProperty("MOOD_CAIRNS_KEY_PASSWORD") as String?
    val hasReleaseSigning = listOf(
        releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword,
    ).all { !it.isNullOrBlank() }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // AGP 8.3+ embeds META-INF/version-control-info.textproto with the live
            // git HEAD at build time, which breaks F-Droid reproducible builds (the
            // hash differs between the developer build and F-Droid's buildserver).
            vcsInfo { include = false }

            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            // No applicationIdSuffix — personal-use builds install under the real id.

            // en-XA renders every resource string accented and lengthened, so hardcoded
            // (unextracted) text stands out. Select "English (XA)" in device languages.
            isPseudoLocalesEnabled = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlinOptions { jvmTarget = "21" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        // Partial translations are expected: untranslated strings fall back to
        // English one at a time (see TRANSLATING.md). ExtraTranslation stays an error.
        warning += "MissingTranslation"
    }

    // In-app language switching needs every language installed. Without this, an App
    // Bundle install would only get the device's languages. No effect on APK builds.
    bundle {
        language { enableSplit = false }
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/DEPENDENCIES",
        )
        // Never strip native libs: Termux has no NDK (so it can't strip), and a build
        // machine that can would produce different .so bytes, breaking F-Droid
        // reproducible builds. SQLCipher and the AndroidX libs ship pre-stripped.
        jniLibs.keepDebugSymbols += "**/*.so"
    }
}

// Several unit tests read these files from disk (string resources, locale configs,
// exported Room schemas). Declare them as inputs, or Gradle reuses a cached result
// after, say, a new translation is added.
tasks.withType<Test>().configureEach {
    listOf("src/main/res", "src/debug/res", "schemas").forEach { dir ->
        inputs.dir(dir).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName(dir)
    }
    inputs.file(rootProject.file(THIRD_PARTY_NOTICES_FILE))
        .withPathSensitivity(PathSensitivity.NONE)
        .withPropertyName("thirdPartyNotices")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.security.crypto)
    implementation(libs.sqlcipher.android)

    implementation(libs.vico.compose)
    implementation(libs.vico.compose.m3)

    implementation(libs.kotlinx.serialization.json)

    implementation(libs.reorderable)

    // Pure-Java Markdown parser (BSD-2). No Android resources.
    implementation(libs.commonmark)
    implementation(libs.commonmark.ext.gfm.tables)
    implementation(libs.commonmark.ext.gfm.strikethrough)
    implementation(libs.commonmark.ext.task.list.items)

    testImplementation(libs.junit)
    testImplementation(libs.sqlite.jdbc)
}

// Privacy guard: fail the build if the merged manifest ever declares a network
// permission. The app is designed to be fully offline; User responsible for backup.
val forbiddenPermissions = listOf(
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.CHANGE_NETWORK_STATE",
    "android.permission.CHANGE_WIFI_STATE",
)

// Typed task class so Gradle's configuration cache can serialize the task graph.
// Inline `doLast {}` lambdas capture script-scope references that CC can't handle.
abstract class VerifyNoNetworkTask : DefaultTask() {
    @get:InputFile
    abstract val mergedManifest: RegularFileProperty

    @get:Input
    abstract val forbiddenPermissions: ListProperty<String>

    @TaskAction
    fun verify() {
        val doc = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder().parse(mergedManifest.get().asFile)
        val forbidden = forbiddenPermissions.get().toSet()
        val nodes = doc.getElementsByTagName("uses-permission")
        val offenders = mutableListOf<String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            val name = el.getAttributeNS(
                "http://schemas.android.com/apk/res/android", "name",
            )
            if (name in forbidden) offenders += name
        }
        if (offenders.isNotEmpty()) {
            throw GradleException(
                "Privacy constraint violated: merged manifest declares forbidden " +
                    "permission(s): $offenders. This app must remain fully offline.",
            )
        }
    }
}

// Copies the repo-root THIRD_PARTY_NOTICES.md into the APK assets, so the in-app licenses
// page always shows exactly the file that is reviewed in the repository.
abstract class ThirdPartyNoticesAssetTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val notices: RegularFileProperty

    @get:Input
    abstract val assetName: Property<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copy() {
        notices.get().asFile.copyTo(
            outputDirectory.get().file(assetName.get()).asFile,
            overwrite = true,
        )
    }
}

// Walks a resolved dependency graph once and returns every external (Maven) module in it.
object ResolvedGraph {
    fun moduleComponents(root: ResolvedComponentResult): List<ResolvedComponentResult> {
        val modules = mutableListOf<ResolvedComponentResult>()
        val seen = mutableSetOf<ComponentIdentifier>()
        val pending = ArrayDeque(listOf(root))
        while (pending.isNotEmpty()) {
            val component = pending.removeFirst()
            if (!seen.add(component.id)) continue
            if (component.id is ModuleComponentIdentifier) modules += component
            component.dependencies.filterIsInstance<ResolvedDependencyResult>()
                .forEach { pending.addLast(it.selected) }
        }
        return modules
    }
}

// Annotation processors (Hilt, Room) generate code against internals of their runtime
// library, so the runtime must resolve to exactly the processor's version. Gradle silently
// picks the highest requested version, so a transitive dependency can pull the runtime
// ahead of the processor (e.g. hilt-navigation 1.3.0 requests hilt-android 2.54).
abstract class VerifyProcessorAlignmentTask : DefaultTask() {
    // Maven group -> version that every module of that group must resolve to.
    @get:Input
    abstract val expectedGroupVersions: MapProperty<String, String>

    @get:Input
    abstract val rootComponent: Property<ResolvedComponentResult>

    @TaskAction
    fun verify() {
        val expected = expectedGroupVersions.get()
        val misaligned = ResolvedGraph.moduleComponents(rootComponent.get()).mapNotNull { module ->
            val id = module.id as ModuleComponentIdentifier
            val wanted = expected[id.group]
            if (wanted == null || id.version == wanted) null else describe(module, id, wanted)
        }
        if (misaligned.isNotEmpty()) {
            throw GradleException(
                "Annotation processor/runtime version mismatch:\n" +
                    misaligned.sorted().joinToString("\n") { "  - $it" } +
                    "\nAlign the runtime with its processor (same catalog version), or keep " +
                    "the requesting dependency at a release that does not raise it.",
            )
        }
    }

    private fun describe(
        module: ResolvedComponentResult,
        id: ModuleComponentIdentifier,
        wanted: String,
    ): String {
        val requesters = module.dependents
            .filter { (it.requested as? ModuleComponentSelector)?.version == id.version }
            .map { it.from.moduleVersion?.let { from -> "$from" } ?: it.from.id.displayName }
            .sorted()
        val by = if (requesters.isEmpty()) "see dependencyInsight" else requesters.joinToString()
        return "${id.group}:${id.module} resolved to ${id.version}, expected $wanted " +
            "(requested by $by)"
    }
}

// Compliance ratchet: every Maven group on the runtime classpath must be listed on a
// "Maven groups:" line in THIRD_PARTY_NOTICES.md. A pattern ending in ".*" also covers
// subgroups (`androidx.*` covers androidx.core).
abstract class VerifyThirdPartyNoticesTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val notices: RegularFileProperty

    @get:Input
    abstract val rootComponent: Property<ResolvedComponentResult>

    @TaskAction
    fun verify() {
        val patterns = notices.get().asFile.readLines()
            .filter { it.contains(GROUPS_MARKER) }
            .flatMap { line ->
                BACKTICKED.findAll(line.substringAfter(GROUPS_MARKER)).map { it.groupValues[1] }
            }
        val runtimeGroups = ResolvedGraph.moduleComponents(rootComponent.get())
            .map { (it.id as ModuleComponentIdentifier).group }
            .toSet()
        val uncovered = runtimeGroups.filterNot { group -> patterns.any { covers(it, group) } }
        if (uncovered.isNotEmpty()) {
            throw GradleException(
                "THIRD_PARTY_NOTICES.md does not cover runtime dependency group(s): " +
                    "${uncovered.sorted()}. Add each library's license and notices, plus a " +
                    "\"$GROUPS_MARKER\" entry, before shipping.",
            )
        }
    }

    private fun covers(pattern: String, group: String): Boolean =
        if (pattern.endsWith(WILDCARD_SUFFIX)) {
            val prefix = pattern.removeSuffix(WILDCARD_SUFFIX)
            group == prefix || group.startsWith("$prefix.")
        } else {
            group == pattern
        }

    private companion object {
        const val GROUPS_MARKER = "Maven groups:"
        const val WILDCARD_SUFFIX = ".*"
        val BACKTICKED = Regex("`([^`]+)`")
    }
}

androidComponents {
    onVariants { variant ->
        val capitalized = variant.name.replaceFirstChar { it.uppercase() }
        val noticesFile = rootProject.layout.projectDirectory.file(THIRD_PARTY_NOTICES_FILE)
        val verifyTask = tasks.register<VerifyNoNetworkTask>("verifyNoNetwork$capitalized") {
            mergedManifest.set(
                variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST),
            )
            forbiddenPermissions.set(this@Build_gradle.forbiddenPermissions)
        }
        val verifyNoticesTask =
            tasks.register<VerifyThirdPartyNoticesTask>("verifyThirdPartyNotices$capitalized") {
                notices.set(noticesFile)
                rootComponent.set(variant.runtimeConfiguration.incoming.resolutionResult.rootComponent)
            }
        val verifyAlignmentTask =
            tasks.register<VerifyProcessorAlignmentTask>("verifyProcessorAlignment$capitalized") {
                // Each runtime shares its catalog version with its KSP processor.
                expectedGroupVersions.set(
                    mapOf(
                        "com.google.dagger" to libs.versions.hilt.get(),
                        "androidx.room" to libs.versions.room.get(),
                    ),
                )
                rootComponent.set(variant.runtimeConfiguration.incoming.resolutionResult.rootComponent)
            }
        val noticesAssetTask =
            tasks.register<ThirdPartyNoticesAssetTask>("thirdPartyNoticesAsset$capitalized") {
                notices.set(noticesFile)
                assetName.set(THIRD_PARTY_NOTICES_ASSET)
            }
        variant.sources.assets?.addGeneratedSourceDirectory(
            noticesAssetTask,
            ThirdPartyNoticesAssetTask::outputDirectory,
        )
        afterEvaluate {
            tasks.named("assemble$capitalized").configure {
                dependsOn(verifyTask, verifyNoticesTask, verifyAlignmentTask)
            }
        }
    }
}

// AGP's baseline profile output (assets/dexopt/baseline.prof[m]) is non-deterministic
// (https://issuetracker.google.com/issues/231837768), which intermittently breaks F-Droid
// reproducible builds. Disable profile generation so the APK omits those files.
tasks.whenTaskAdded {
    if (name.contains("ArtProfile")) {
        enabled = false
    }
}
