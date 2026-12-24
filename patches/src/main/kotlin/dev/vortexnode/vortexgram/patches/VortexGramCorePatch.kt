package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.w3c.dom.Element

internal const val TARGET_PACKAGE = "org.telegram.messenger.web"
internal const val TARGET_VERSION = "13.4.6"
private const val HOOKS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramHooks;"
private const val SETTINGS_ACTIVITY = "dev.vortexnode.vortexgram.extension.VortexGramSettingsActivity"
private const val ABOUT_ACTIVITY = "dev.vortexnode.vortexgram.extension.VortexGramAboutActivity"

internal val TELEGRAM_COMPAT = Compatibility(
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
            ?: "version=0.1.0-test10b\n"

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
    description = "Dedicated One UI 8 VortexGram Settings (animated subsections, Canvas sliders, 20 locales, search), SBrowserX-style About updater, diagnostic logs, cert spoof, analytics, ads, stories & login controls.",
) {
    compatibleWith(TELEGRAM_COMPAT)
    extendWith("extensions/vortexgram.rve")
    dependsOn(vortexGramResourcePatch)

    execute {
        // 1. ApplicationLoader.onCreate()V
        val appLoaderDef = classDefByOrNull("Lorg/telegram/messenger/a;")
            ?: classDefByOrNull("Lorg/telegram/messenger/ApplicationLoader;")
            ?: error("ApplicationLoader class not found")
        mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        }?.addInstructions(
            0,
            "invoke-static {p0}, $HOOKS_CLASS->onApplicationCreate(Landroid/content/Context;)V",
        )

        // 2. ConnectionsManager.<init>(I)V cert SHA-256 spoof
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

        // 3. R8-resilient fingerprint for Telegram Settings tab (BaseFragment + fillItems(ArrayList)V referencing PREMIUM_GRACE)
        var settingsType: String? = null
        var settingsMethodName: String? = null
        classDefForEach { cls ->
            if (settingsType != null) return@classDefForEach
            if (cls.superclass != "Lorg/telegram/ui/ActionBar/e;") return@classDefForEach
            val match = cls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "Ljava/util/ArrayList;" &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is StringReference && ref.string == "PREMIUM_GRACE"
                    } == true
            }
            if (match != null) {
                settingsType = cls.type
                settingsMethodName = match.name
            }
        }
        val settingsDef = settingsType?.let { classDefByOrNull(it) } ?: classDefByOrNull("Lg8a;")
        if (settingsDef != null) {
            val mSettings = mutableClassDefBy(settingsDef)
            val fillMethod = mSettings.methods.firstOrNull {
                (settingsMethodName == null || it.name == settingsMethodName) &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "Ljava/util/ArrayList;" &&
                    it.returnType == "V"
            }
            val insns = fillMethod?.implementation?.instructions
            if (fillMethod != null && insns != null) {
                val retIdx = insns.indexOfLast { it.opcode == Opcode.RETURN_VOID }
                if (retIdx >= 0) {
                    fillMethod.addInstructions(
                        retIdx,
                        "invoke-static {p0, p1}, $HOOKS_CLASS->injectSettingsCard(Ljava/lang/Object;Ljava/util/ArrayList;)V",
                    )
                }
            }
        }

        // 4. Disable stock telegram.org auto-update checks (LaunchActivity method referencing TL_help_getAppUpdate)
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
            updateMethod?.addInstructions(
                0,
                """
                invoke-static {}, $HOOKS_CLASS->isDisableUpdateChecksEnabled()Z
                move-result v0
                if-eqz v0, :vg_allow_upd
                return-void
                :vg_allow_upd
                nop
                """.trimIndent(),
            )
        }

        // 5. Pass 2: Block VideoAds loading when Hide Ads is enabled
        val videoAdsDef = classDefByOrNull("Lorg/telegram/messenger/video/VideoAds;")
        if (videoAdsDef != null) {
            mutableClassDefBy(videoAdsDef).methods.firstOrNull {
                it.name == "load" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                """
                invoke-static {}, $HOOKS_CLASS->isHideAdsEnabled()Z
                move-result v0
                if-eqz v0, :vg_allow_vads
                return-void
                :vg_allow_vads
                nop
                """.trimIndent(),
            )
        }

        // 6. Pass 2: Block TL_help_saveAppLog analytics upload in PushListenerController
        val pushDef = classDefByOrNull("Lorg/telegram/messenger/PushListenerController;")
        if (pushDef != null) {
            mutableClassDefBy(pushDef).methods.firstOrNull { method ->
                method.returnType == "V" &&
                    method.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is TypeReference && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}TL_help_saveAppLog;"
                    } == true
            }?.addInstructions(
                0,
                """
                invoke-static {}, $HOOKS_CLASS->isDisableAnalyticsEnabled()Z
                move-result v0
                if-eqz v0, :vg_allow_applog
                return-void
                :vg_allow_applog
                nop
                """.trimIndent(),
            )
        }

        // 7. Pass 2: Block channel sponsored messages (Ld97;->N1(J)La97; / TL_messages_getSponsoredMessages)
        val msgCtrlDef = classDefByOrNull("Ld97;")
        if (msgCtrlDef != null) {
            mutableClassDefBy(msgCtrlDef).methods.firstOrNull {
                it.name == "N1" &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "J" &&
                    it.returnType == "La97;"
            }?.addInstructions(
                0,
                """
                invoke-static {}, $HOOKS_CLASS->isHideChannelAdsEnabled()Z
                move-result v0
                if-eqz v0, :vg_allow_ch_ads
                const/4 v0, 0x0
                return-object v0
                :vg_allow_ch_ads
                nop
                """.trimIndent(),
            )
        }

        // 8. Pass 2: Hide Stories bar in DialogsActivity (R8-resilient: match BOTH getLastStoryViewer AND the visibility flag sequence)
        var dialogsType: String? = null
        var storiesVisMethodName: String? = null
        var storiesHookIdx = -1
        var regOnlySelfFound = -1
        var regScratchFound = -1
        var regHasStoriesFound = -1
        classDefForEach { cls ->
            if (dialogsType != null) return@classDefForEach
            if (cls.superclass != "Lorg/telegram/ui/ActionBar/e;") return@classDefForEach
            for (m in cls.methods) {
                if (m.parameters.size != 1 || m.parameters[0].type != "Z" || m.returnType != "V") continue
                val insns = m.implementation?.instructions?.toList() ?: continue
                val hasStoryViewer = insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is MethodReference && ref.name == "getLastStoryViewer"
                }
                if (!hasStoryViewer) continue
                for (i in 0 until insns.size - 4) {
                    val i0 = insns[i]
                    val i1 = insns[i + 1]
                    val i2 = insns[i + 2]
                    val i3 = insns[i + 3]
                    if (i0.opcode == Opcode.IPUT_BOOLEAN &&
                        i1.opcode == Opcode.IGET_BOOLEAN &&
                        i2.opcode == Opcode.IF_NEZ &&
                        i3.opcode == Opcode.IF_NEZ
                    ) {
                        val f0 = (i0 as ReferenceInstruction).reference as? FieldReference ?: continue
                        val f1 = (i1 as ReferenceInstruction).reference as? FieldReference ?: continue
                        if (f0.definingClass == cls.type && f1.definingClass == cls.type && f0.name != f1.name) {
                            val rOnly = (i0 as TwoRegisterInstruction).registerA
                            val rScr = (i1 as TwoRegisterInstruction).registerA
                            val rChk1 = (i2 as OneRegisterInstruction).registerA
                            val rHas = (i3 as OneRegisterInstruction).registerA
                            if (rChk1 == rOnly && rScr != rOnly && rScr != rHas) {
                                dialogsType = cls.type
                                storiesVisMethodName = m.name
                                storiesHookIdx = i
                                regOnlySelfFound = rOnly
                                regScratchFound = rScr
                                regHasStoriesFound = rHas
                                break
                            }
                        }
                    }
                }
                if (dialogsType != null) break
            }
        }
        if (dialogsType != null && storiesVisMethodName != null && storiesHookIdx >= 0) {
            val mDialogs = mutableClassDefBy(dialogsType!!)
            val visMethod = mDialogs.methods.firstOrNull {
                it.name == storiesVisMethodName &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "Z" &&
                    it.returnType == "V"
            }
            visMethod?.addInstructions(
                storiesHookIdx,
                """
                invoke-static {}, $HOOKS_CLASS->isHideStoriesEnabled()Z
                move-result v$regScratchFound
                if-eqz v$regScratchFound, :vg_keep_stories
                const/4 v$regOnlySelfFound, 0x0
                const/4 v$regHasStoriesFound, 0x0
                :vg_keep_stories
                nop
                """.trimIndent(),
            )
        }

        // 8b. Secondary guard on DialogStoriesCell (R8-resilient via getCollapsedProgress()F + getOverScrollCoef()F)
        var storiesCellType: String? = null
        classDefForEach { cls ->
            if (storiesCellType != null) return@classDefForEach
            val hasCollapsed = cls.methods.any { it.name == "getCollapsedProgress" && it.parameters.isEmpty() && it.returnType == "F" }
            val hasOverScroll = cls.methods.any { it.name == "getOverScrollCoef" && it.parameters.isEmpty() && it.returnType == "F" }
            if (hasCollapsed && hasOverScroll) {
                storiesCellType = cls.type
            }
        }
        if (storiesCellType != null) {
            val mCell = mutableClassDefBy(storiesCellType!!)
            val updateItemsMethod = mCell.methods.firstOrNull {
                it.parameters.size == 2 &&
                    it.parameters[0].type == "Z" &&
                    it.parameters[1].type == "Z" &&
                    it.returnType == "V"
            }
            updateItemsMethod?.addInstructions(
                0,
                """
                invoke-static {p0}, $HOOKS_CLASS->shouldHideDialogStoriesCell(Landroid/view/View;)Z
                move-result v0
                if-eqz v0, :vg_allow_stories_cell
                return-void
                :vg_allow_stories_cell
                nop
                """.trimIndent(),
            )
        }

        // 9. Pass 2: Prefer in-app login codes (R8-resilient via TL_codeSettings.allow_app_hash)
        val loginClasses = mutableListOf<String>()
        classDefForEach { cls ->
            val hasCodeSettings = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    insn.opcode == Opcode.IPUT_BOOLEAN &&
                        ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let { ref ->
                            ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}TL_codeSettings;" &&
                                ref.name == "allow_app_hash"
                        } == true
                } == true
            }
            if (hasCodeSettings) loginClasses.add(cls.type)
        }
        for (clsType in loginClasses) {
            val mCls = mutableClassDefBy(clsType)
            for (method in mCls.methods) {
                val insns = method.implementation?.instructions ?: continue
                val appHashIdx = insns.indexOfFirst { insn ->
                    insn.opcode == Opcode.IPUT_BOOLEAN &&
                        ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let { ref ->
                            ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}TL_codeSettings;" &&
                                ref.name == "allow_app_hash"
                        } == true
                }
                if (appHashIdx < 0) continue
                // If allow_firebase is set right before allow_app_hash using the same register, hook before allow_firebase so both become false.
                val appHashReg = (insns[appHashIdx] as TwoRegisterInstruction).registerA
                val insertIdx = if (appHashIdx > 0 &&
                    insns[appHashIdx - 1].opcode == Opcode.IPUT_BOOLEAN &&
                    ((insns[appHashIdx - 1] as? ReferenceInstruction)?.reference as? FieldReference)?.let { ref ->
                        ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}TL_codeSettings;" &&
                            ref.name == "allow_firebase"
                    } == true &&
                    (insns[appHashIdx - 1] as TwoRegisterInstruction).registerA == appHashReg
                ) {
                    appHashIdx - 1
                } else {
                    appHashIdx
                }
                method.addInstructions(
                    insertIdx,
                    """
                    invoke-static {v$appHashReg}, $HOOKS_CLASS->filterAllowAppHash(Z)Z
                    move-result v$appHashReg
                    """.trimIndent(),
                )
            }
        }
    }
}
