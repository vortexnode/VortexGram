group = "dev.vortexnode.vortexgram"

patches {
    about {
        name = "VortexGram"
        description = "Morphe patches for official Telegram Android (org.telegram.messenger.web): One UI 8 settings, privacy, diagnostics and UX improvements."
        source = "https://github.com/vortexnode/VortexGram"
        author = "vortexnode"
        contact = "https://github.com/vortexnode/VortexGram/issues"
        website = "https://github.com/vortexnode/VortexGram"
        license = "GPLv3"
    }
}

val generatedMetaDir = layout.buildDirectory.dir("generated/vortexgramMeta")
val generatedMetaKtDir = layout.buildDirectory.dir("generated/vortexgramMetaKt")

val generateVortexGramBuildMeta = tasks.register("generateVortexGramBuildMeta") {
    val ver = project.version.toString()
    val outDir = generatedMetaDir
    inputs.property("version", ver)
    outputs.dir(outDir)
    doLast {
        val dir = outDir.get().asFile
        dir.mkdirs()
        dir.resolve("vortexgram_build_meta.properties").writeText("version=$ver\n", Charsets.UTF_8)
    }
}

val generateVortexGramBuildMetaKt = tasks.register("generateVortexGramBuildMetaKt") {
    val ver = project.version.toString()
    val outDir = generatedMetaKtDir
    inputs.property("version", ver)
    outputs.dir(outDir)
    doLast {
        val pkgDir = outDir.get().asFile.resolve("dev/vortexnode/vortexgram/patches")
        pkgDir.mkdirs()
        pkgDir.resolve("VortexGramBuildMeta.kt").writeText(
            "package dev.vortexnode.vortexgram.patches\n\n" +
                "internal const val VORTEXGRAM_BUILD_VERSION: String = \"$ver\"\n",
            Charsets.UTF_8,
        )
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xcontext-parameters")
    }
    sourceSets.named("main") {
        kotlin.srcDir(generateVortexGramBuildMetaKt)
    }
}

dependencies {
    implementation(libs.gson)
}

sourceSets.named("main") {
    resources.srcDir(generateVortexGramBuildMeta)
}
