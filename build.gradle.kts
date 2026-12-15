import java.util.Properties

// This is the *versioned* buildscript: Stonecutter runs it once per registered Minecraft
// version (the active one is in versions/active.txt). Loader dimension (NeoForge/Quilt) will
// be added later as sibling modules; for now this is the Fabric mod.
plugins {
    id("net.fabricmc.fabric-loom") apply false
    id("net.fabricmc.fabric-loom-remap") apply false
}

// --- Per-version properties (from versions/<active>/gradle.properties) -------------------
val active = rootProject.file("versions/active.txt").readText().trim()
val vprops = Properties().apply {
    rootProject.file("versions/$active/gradle.properties").inputStream().use { load(it) }
}
fun vprop(name: String): String = vprops.getProperty(name)
    ?: error("Missing version property '$name' for $active.")
fun vpropOrNull(name: String): String? = vprops.getProperty(name)?.takeIf { it.isNotBlank() }

// The dependencies above come from the *active* version, so a node can only be compiled while it
// is active. Fail clearly instead of silently compiling e.g. 26.2 sources against 26.3.
if (project.name != active) {
    tasks.withType<JavaCompile>().configureEach {
        doFirst {
            throw GradleException(
                "Minecraft ${project.name} is not the active Stonecutter version ($active). " +
                    "Run `gradlew stonecutterSwitchTo${project.name}` first, or `gradlew buildAllJars` to build every version."
            )
        }
    }
}

val mcVersion = vprop("minecraft.version")
// Explicit per-version switch: version naming conventions are not a reliable obfuscation signal.
val isLegacyObfuscated = vprop("minecraft.obfuscated").toBooleanStrict()

if (isLegacyObfuscated) apply(plugin = "net.fabricmc.fabric-loom-remap")
else apply(plugin = "net.fabricmc.fabric-loom")

version = "${rootProject.property("mod_version")}+mc$mcVersion"
group = rootProject.property("maven_group").toString()

base {
    archivesName.set(rootProject.property("archives_base_name").toString())
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(vprop("java.version").toInt()))
    }
    withSourcesJar()
}

// Loom injects project-level repositories, and dependencyResolutionManagement uses
// PREFER_PROJECT, so the mod-dependency mavens must be declared here too.
repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/")
    maven("https://maven.parchmentmc.org")
    maven("https://maven.terraformersmc.com/")            // Mod Menu
    maven("https://maven.maxhenkel.de/repository/public") // Simple Voice Chat
    maven("https://repo.plasmoverse.com/releases")        // Plasmo Voice API
    maven("https://api.modrinth.com/maven") {
        content { includeGroup("maven.modrinth") }
    }
}

val loom = the<net.fabricmc.loom.api.LoomGradleExtensionAPI>()

dependencies {
    "minecraft"("com.mojang:minecraft:$mcVersion")

    if (isLegacyObfuscated) {
        "mappings"(loom.layered {
            officialMojangMappings()
            vpropOrNull("parchment.dependency")?.let { parchment(it) }
        })
        "modImplementation"("net.fabricmc:fabric-loader:${vprop("fabric.loader.version")}")
        "modImplementation"("net.fabricmc.fabric-api:fabric-api:${vprop("fabric.api.version")}")
        // Simple Voice Chat mod (runtime; remapped by loom on obfuscated targets). Skipped if unset.
        vpropOrNull("voicechat.version")?.let { "modRuntimeOnly"("maven.modrinth:simple-voice-chat:fabric-$it") }
        "modImplementation"("com.terraformersmc:modmenu:${vprop("modmenu.version")}")
    } else {
        "implementation"("net.fabricmc:fabric-loader:${vprop("fabric.loader.version")}")
        "implementation"("net.fabricmc.fabric-api:fabric-api:${vprop("fabric.api.version")}")
        vpropOrNull("voicechat.version")?.let { "runtimeOnly"("maven.modrinth:simple-voice-chat:fabric-$it") }
        "implementation"("com.terraformersmc:modmenu:${vprop("modmenu.version")}")
    }

    // Pure, mapping-neutral shared code (config models, platform interfaces).
    "implementation"(project(":common"))

    // Voice chat APIs are plain libraries (no Minecraft classes), so they need no remap on either
    // mapping path. Both are optional at runtime and provided by the respective voice chat mod.
    "compileOnly"("de.maxhenkel.voicechat:voicechat-api:${vprop("voicechat.api.version")}")
    "compileOnly"("su.plo.voice.api:client:${vprop("plasmovoice.api.version")}")

    // Pure-Java MP3 decoder (MIT), bundled so playback does not depend on a voice chat mod's decoder.
    "implementation"("fr.delthas:javamp3:1.0.1")
    "include"("fr.delthas:javamp3:1.0.1")
}

// Automated in-game tests: src/gametest drives the real client (clicks, typing, key presses) and
// saves screenshots. Run with `gradlew :<version>:runClientGameTest`, or `gradlew testAllVersions`.
// The Fabric client gametest API only exists from Minecraft 1.21.4, so 1.21.1 has no tests.
if (vpropOrNull("client.gametest")?.toBoolean() == true) {
    extensions.configure<net.fabricmc.loom.api.fabricapi.FabricApiExtension>("fabricApi") {
        configureTests {
            createSourceSet.set(true)
            modId.set("opensoundboard-gametest")
            enableGameTests.set(false)
            enableClientGameTests.set(true)
            eula.set(true)
            clearRunDirectory.set(true)
        }
    }
    // Graphics backend for the tests, if not Minecraft's default: -Pgametest.graphics=opengl|vulkan, or
    // client.gametest.graphics in the version's gradle.properties. Needs Minecraft 26.3+.
    (providers.gradleProperty("gametest.graphics").orNull ?: vpropOrNull("client.gametest.graphics"))?.let { backend ->
        loom.runs.named("clientGameTest") { programArgs("--graphicsBackend", backend) }
    }
}

tasks.processResources {
    val replacements = mapOf(
        "version" to version.toString(),
        "minecraftDependency" to vprop("minecraft.dependency"),
        "javaVersion" to vprop("java.version"),
        "fabricLoaderVersion" to vprop("fabric.loader.version"),
        "fabricApiVersion" to vprop("fabric.api.version"),
        "voicechatVersion" to vprop("voicechat.version"),
        "plasmovoiceVersion" to vprop("plasmovoice.api.version"),
        "modmenuVersion" to vprop("modmenu.version"),
    )
    inputs.properties(replacements)
    filesMatching("fabric.mod.json") { expand(replacements) }
}

// Bundle only the :common classes into the mod jar. Resources live in the versioned root source set.
// They are on the classpath in dev via project(":common"), but Loom does not package a plain
// `implementation` subproject, so an installed jar hit NoClassDefFoundError for
// de.xcrafttm.opensoundboard.config.SoundboardConfig. remapJar (legacy) remaps the jar output;
// these classes have no Minecraft references so they pass through unchanged.
evaluationDependsOn(":common")
val commonMainSourceSet = project(":common")
    .extensions.getByType(SourceSetContainer::class.java)
    .getByName("main")
tasks.named<Jar>("jar") {
    dependsOn(project(":common").tasks.named("classes"))
    from(commonMainSourceSet.output.classesDirs)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
tasks.named<Jar>("sourcesJar") {
    from(commonMainSourceSet.allJava)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// Publishing to Modrinth is done by modrinth.bat in the project root, not by Gradle.
