package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.w3c.dom.Element

private const val TARGET_PACKAGE = "org.telegram.messenger.web"
private const val TARGET_VERSION = "13.4.6"
private const val HOOKS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramHooks;"
private const val SETTINGS_ACTIVITY = "dev.vortexnode.vortexgram.extension.VortexGramSettingsActivity"
private const val ABOUT_ACTIVITY = "dev.vortexnode.vortexgram.extension.VortexGramAboutActivity"

private val TELEGRAM_COMPAT = Compatibility(
    name = "Telegram Web",
    packageName = TARGET_PACKAGE,
    appIconColor = 0x26A5E4,
    targets = listOf(AppTarget(version = TARGET_VERSION)),
)

private val vortexGramResourcePatch = resourcePatch(
    description = "Registers VortexGram One UI 8 activities in AndroidManifest.xml and bundles build metadata.",
) {
    compatibleWith(TELEGRAM_COMPAT)

    execute {
        val metaText = javaClass.classLoader
            ?.getResourceAsStream("vortexgram_build_meta.properties")
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
            ?: "version=0.1.0-test5\n"

        get("assets/vortexgram_build_meta.properties").apply {
            parentFile?.mkdirs()
            writeText(metaText, Charsets.UTF_8)
        }

        document("AndroidManifest.xml").use { doc ->
            val appNode = doc.getElementsByTagName("application").item(0) as? Element
                ?: error("AndroidManifest.xml: missing <application> element")

            fun ensureActivity(className: String) {
                val existing = appNode.getElementsByTagName("activity")
                for (i in 0 until existing.length) {
                    val el = existing.item(i) as? Element ?: continue
                    if (el.getAttribute("android:name") == className) return
                }
                val act = doc.createElement("activity")
                act.setAttribute("android:name", className)
                act.setAttribute("android:exported", "false")
                act.setAttribute("android:configChanges", "orientation|screenSize|screenLayout|keyboardHidden|uiMode")
                act.setAttribute("android:theme", "@android:style/Theme.DeviceDefault.NoActionBar")
                appNode.appendChild(act)
            }

            ensureActivity(SETTINGS_ACTIVITY)
            ensureActivity(ABOUT_ACTIVITY)
        }
    }
}

@Suppress("unused")
val vortexGramCorePatch = bytecodePatch(
    name = "VortexGram Core",
    description = "Dedicated One UI 8 VortexGram Settings (20 locales, search, 2-rule teal dots), About VortexGram updater, diagnostic logging, certificate spoof and stock updater toggle.",
) {
    compatibleWith(TELEGRAM_COMPAT)
    extendWith("extensions/vortexgram.rve")
    dependsOn(vortexGramResourcePatch)

    execute {
        // 1. Hook ApplicationLoader.onCreate()V to initialize prefs & diagnostic crash/hook logger.
        val appLoaderDef = classDefByOrNull("Lorg/telegram/messenger/a;")
            ?: classDefByOrNull("Lorg/telegram/messenger/ApplicationLoader;")
            ?: error("ApplicationLoader class not found")

        val onCreateMethod = mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        } ?: error("ApplicationLoader.onCreate()V not found")

        onCreateMethod.addInstructions(
            0,
            """
            invoke-static {p0}, $HOOKS_CLASS->onApplicationCreate(Landroid/content/Context;)V
            """.trimIndent(),
        )

        // 2. Spoof original org.telegram.messenger.web signing cert SHA-256 in ConnectionsManager.<init>(I)V.
        val connDef = classDefByOrNull("Lorg/telegram/tgnet/ConnectionsManager;")
        if (connDef != null) {
            val initMethod = mutableClassDefBy(connDef).methods.firstOrNull {
                it.name == "<init>" && it.parameters.size == 1 && it.parameters[0].type == "I"
            }
            val insns = initMethod?.implementation?.instructions
            if (initMethod != null && insns != null) {
                val targetIdx = insns.indexOfFirst { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is MethodReference &&
                        ref.definingClass == "Lorg/telegram/messenger/Utilities;" &&
                        ref.name == "f" &&
                        ref.parameterTypes == listOf("[B") &&
                        ref.returnType == "Ljava/lang/String;"
                }
                if (targetIdx >= 0 && targetIdx + 1 < insns.size) {
                    val moveInsn = insns[targetIdx + 1]
                    if (moveInsn is OneRegisterInstruction) {
                        val reg = moveInsn.registerA
                        initMethod.addInstructions(
                            targetIdx + 2,
                            """
                            invoke-static {v$reg}, $HOOKS_CLASS->getSpoofedAppCertSha256(Ljava/lang/String;)Ljava/lang/String;
                            move-result-object v$reg
                            """.trimIndent(),
                        )
                    }
                }
            }
        }

        // 3a. Hook Telegram 13.4.6 dedicated Settings tab (Lg8a; / R8-fingerprinted SettingsActivity).
        val targetSettingsDef = classDefByOrNull("Lg8a;")
        if (targetSettingsDef != null) {
            val sResume = mutableClassDefBy(targetSettingsDef).methods.firstOrNull {
                it.name == "onResume" && it.parameters.isEmpty() && it.returnType == "V"
            }
            sResume?.addInstructions(
                0,
                """
                invoke-static {p0}, $HOOKS_CLASS->onSettingsResume(Ljava/lang/Object;)V
                """.trimIndent(),
            )
        }

        // 3b. Hook ProfileActivity.onResume()V (.registers 10, p0 <= 15) as fallback.
        val profileDef = classDefByOrNull("Lorg/telegram/ui/ProfileActivity;")
            ?: error("ProfileActivity class not found")

        val onResumeMethod = mutableClassDefBy(profileDef).methods.firstOrNull {
            it.name == "onResume" && it.parameters.isEmpty() && it.returnType == "V"
        } ?: error("ProfileActivity.onResume()V not found")

        onResumeMethod.addInstructions(
            0,
            """
            invoke-static {p0}, $HOOKS_CLASS->onProfileResume(Ljava/lang/Object;)V
            """.trimIndent(),
        )

        // 4. Hook LaunchActivity stock update check method (resolved dynamically by TL_help_getAppUpdate reference).
        val launchDef = classDefByOrNull("Lorg/telegram/ui/LaunchActivity;")
        if (launchDef != null) {
            val updateMethod = mutableClassDefBy(launchDef).methods.firstOrNull { method ->
                method.returnType == "V" &&
                    method.parameters.size == 1 &&
                    method.parameters[0].type == "Z" &&
                    method.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is TypeReference && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}TL_help_getAppUpdate;"
                    } == true
            }
            if (updateMethod != null) {
                updateMethod.addInstructions(
                    0,
                    """
                    invoke-static {}, $HOOKS_CLASS->isDisableUpdateChecksEnabled()Z
                    move-result v0
                    if-eqz v0, :vortexgram_allow_update
                    return-void
                    :vortexgram_allow_update
                    nop
                    """.trimIndent(),
                )
            }
        }
    }
}
