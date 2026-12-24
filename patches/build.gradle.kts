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

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xcontext-parameters")
    }
}

dependencies {
    implementation(libs.gson)
}

val generatedMetaDir = layout.buildDirectory.dir("generated/vortexgramMeta")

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

sourceSets.named("main") {
    resources.srcDir(generateVortexGramBuildMeta)
}
