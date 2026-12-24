package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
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
            ?: "version=0.1.0-test13\n"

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

        // 10. Readability: Exact counters instead of 12.3K (LocaleController.formatShortNumber: static ([II)Ljava/lang/String; with "K" and div-int/lit16)
        var localeCtrlType: String? = null
        var exactCounterMethodName: String? = null
        var dayFormatterMethodName: String? = null
        classDefForEach { cls ->
            if (localeCtrlType != null) return@classDefForEach
            var foundExact: String? = null
            var foundDayFmt: String? = null
            for (m in cls.methods) {
                val insns = m.implementation?.instructions?.toList() ?: continue
                if (foundExact == null &&
                    m.parameters.size == 2 &&
                    m.parameters[0].type == "[I" &&
                    m.parameters[1].type == "I" &&
                    m.returnType == "Ljava/lang/String;"
                ) {
                    val hasK = insns.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "K" }
                    val hasDiv1000 = insns.any { it.opcode == Opcode.DIV_INT_LIT16 }
                    if (hasK && hasDiv1000) foundExact = m.name
                }
                if (foundDayFmt == null &&
                    m.parameters.isEmpty() &&
                    m.returnType == "Lorg/telegram/messenger/time/FastDateFormat;"
                ) {
                    val has24H = insns.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "formatterDay24H" }
                    val hasHHmm = insns.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "HH:mm" }
                    if (has24H && hasHHmm) foundDayFmt = m.name
                }
            }
            if (foundExact != null && foundDayFmt != null) {
                localeCtrlType = cls.type
                exactCounterMethodName = foundExact
                dayFormatterMethodName = foundDayFmt
            }
        }
        if (localeCtrlType != null) {
            val mLocale = mutableClassDefBy(localeCtrlType!!)
            if (exactCounterMethodName != null) {
                mLocale.methods.firstOrNull {
                    it.name == exactCounterMethodName &&
                        it.parameters.size == 2 &&
                        it.parameters[0].type == "[I" &&
                        it.parameters[1].type == "I" &&
                        it.returnType == "Ljava/lang/String;"
                }?.addInstructions(
                    0,
                    """
                    invoke-static {p0, p1}, $HOOKS_CLASS->formatExactCounter([II)Ljava/lang/String;
                    move-result-object v0
                    if-eqz v0, :vg_normal_counter
                    return-object v0
                    :vg_normal_counter
                    nop
                    """.trimIndent(),
                )
            }
            // 11. Readability: Seconds in message timestamps (LocaleController.getFormatterDay)
            if (dayFormatterMethodName != null) {
                val dayMethod = mLocale.methods.firstOrNull {
                    it.name == dayFormatterMethodName &&
                        it.parameters.isEmpty() &&
                        it.returnType == "Lorg/telegram/messenger/time/FastDateFormat;"
                }
                val insns = dayMethod?.implementation?.instructions
                if (dayMethod != null && insns != null) {
                    val retIdx = insns.indexOfLast { it.opcode == Opcode.RETURN_OBJECT }
                    if (retIdx >= 0) {
                        val retReg = (insns[retIdx] as OneRegisterInstruction).registerA
                        if (retReg < 16) {
                            dayMethod.addInstructions(
                                retIdx,
                                """
                                invoke-static {v$retReg}, $HOOKS_CLASS->maybeWrapDayFormatter(Ljava/lang/Object;)Ljava/lang/Object;
                                move-result-object v$retReg
                                check-cast v$retReg, Lorg/telegram/messenger/time/FastDateFormat;
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }
        }

        // 12a. Privacy: Hide phone number in Settings header (already-matched settingsDef, method with " • @" and "store bundled ")
        if (settingsDef != null) {
            val mSettings = mutableClassDefBy(settingsDef)
            val headerMethod = mSettings.methods.firstOrNull { m ->
                val insns = m.implementation?.instructions ?: return@firstOrNull false
                val hasBulletAt = insns.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == " • @" }
                val hasStoreBundled = insns.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "store bundled " }
                hasBulletAt && hasStoreBundled
            }
            val insns = headerMethod?.implementation?.instructions
            if (headerMethod != null && insns != null) {
                val bulletIdx = insns.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == " • @" }
                if (bulletIdx >= 0) {
                    for (i in bulletIdx until minOf(bulletIdx + 20, insns.size)) {
                        val insn = insns[i]
                        val ref = (insn as? ReferenceInstruction)?.reference
                        if (ref is MethodReference &&
                            ref.definingClass == "Landroid/widget/TextView;" &&
                            ref.name == "setText" &&
                            ref.parameterTypes == listOf("Ljava/lang/CharSequence;") &&
                            insn is FiveRegisterInstruction
                        ) {
                            val textReg = insn.registerD
                            if (textReg < 16) {
                                headerMethod.addInstructions(
                                    i,
                                    """
                                    invoke-static {v$textReg}, $HOOKS_CLASS->filterSettingsHeaderSubtitle(Ljava/lang/CharSequence;)Ljava/lang/CharSequence;
                                    move-result-object v$textReg
                                    """.trimIndent(),
                                )
                            }
                            break
                        }
                    }
                }
            }
        }

        // 12b. Privacy: Hide own phone number row in ProfileActivity (unobfuscated class)
        val profileDef = classDefByOrNull("Lorg/telegram/ui/ProfileActivity;")
        if (profileDef != null) {
            val mProfile = mutableClassDefBy(profileDef)
            for (method in mProfile.methods) {
                if (method.parameters.isNotEmpty() || method.returnType != "V") continue
                val insns = method.implementation?.instructions ?: continue
                var matchedIdx = -1
                var phoneReg = -1
                var userReg = -1
                for (i in 0 until insns.size - 1) {
                    val i0 = insns[i]
                    val i1 = insns[i + 1]
                    if (i0.opcode == Opcode.IGET_OBJECT && i1.opcode == Opcode.INVOKE_STATIC) {
                        val fRef = (i0 as ReferenceInstruction).reference as? FieldReference ?: continue
                        val mRef = (i1 as ReferenceInstruction).reference as? MethodReference ?: continue
                        if (fRef.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}User;" &&
                            fRef.name == "phone" &&
                            fRef.type == "Ljava/lang/String;" &&
                            mRef.definingClass == "Landroid/text/TextUtils;" &&
                            mRef.name == "isEmpty"
                        ) {
                            val rPhone = (i0 as TwoRegisterInstruction).registerA
                            val rUser = (i0 as TwoRegisterInstruction).registerB
                            if (rPhone < 16 && rUser < 16) {
                                matchedIdx = i
                                phoneReg = rPhone
                                userReg = rUser
                                break
                            }
                        }
                    }
                }
                if (matchedIdx >= 0) {
                    method.addInstructions(
                        matchedIdx + 1,
                        """
                        invoke-static {v$userReg, v$phoneReg}, $HOOKS_CLASS->filterOwnProfilePhone(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;
                        move-result-object v$phoneReg
                        """.trimIndent(),
                    )
                    break
                }
            }
        }

        // 13. Chat Ergonomics: Auto-expand long quotes (unobfuscated TLRPC$TL_messageEntityBlockquote)
        val quoteDef = classDefByOrNull("Lorg/telegram/tgnet/TLRPC${'$'}TL_messageEntityBlockquote;")
        if (quoteDef != null) {
            val mQuote = mutableClassDefBy(quoteDef)
            for (method in mQuote.methods) {
                if (method.name != "readParams" && method.name != "deserializeFromJson") continue
                val insns = method.implementation?.instructions ?: continue
                val retIdx = insns.indexOfLast { it.opcode == Opcode.RETURN_VOID }
                if (retIdx >= 0) {
                    method.addInstructions(
                        retIdx,
                        """
                        invoke-static {}, $HOOKS_CLASS->shouldAutoExpandQuotes()Z
                        move-result v0
                        if-eqz v0, :vg_keep_quote
                        const/4 v0, 0x0
                        iput-boolean v0, p0, Lorg/telegram/tgnet/TLRPC${'$'}MessageEntity;->collapsed:Z
                        :vg_keep_quote
                        nop
                        """.trimIndent(),
                    )
                }
            }
        }

        // 14. Appearance: AMOLED Black (Theme.getColor + Theme.isCurrentThemeDark + ThemeKeyMap)
        var themeKeyMapType: String? = null
        var themeKeyLookupMethod: String? = null
        var themeInfoType: String? = null
        var themeInfoIsDarkMethod: String? = null
        classDefForEach { cls ->
            if (themeKeyMapType == null) {
                val hasKeySparse = cls.methods.any { m ->
                    m.parameters.isEmpty() &&
                        m.returnType == "Landroid/util/SparseArray;" &&
                        m.implementation?.instructions?.any { insn ->
                            ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "windowBackgroundWhite"
                        } == true
                }
                if (hasKeySparse) {
                    val lookup = cls.methods.firstOrNull { m ->
                        m.parameters.size == 1 &&
                            m.parameters[0].type == "Ljava/lang/String;" &&
                            m.returnType == "I"
                    }
                    if (lookup != null) {
                        themeKeyMapType = cls.type
                        themeKeyLookupMethod = lookup.name
                    }
                }
            }
            if (themeInfoType == null) {
                val darkMethod = cls.methods.firstOrNull { m ->
                    if (m.parameters.isNotEmpty() || m.returnType != "Z") return@firstOrNull false
                    val insns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
                    val hasDarkBlue = insns.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "Dark Blue" }
                    val hasNight = insns.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "Night" }
                    val hasArcticBlue = insns.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "Arctic Blue" }
                    hasDarkBlue && hasNight && hasArcticBlue
                }
                if (darkMethod != null) {
                    themeInfoType = cls.type
                    themeInfoIsDarkMethod = darkMethod.name
                }
            }
        }
        if (themeKeyMapType != null && themeKeyLookupMethod != null && themeInfoType != null && themeInfoIsDarkMethod != null) {
            var themeType: String? = null
            var themeGetColorMethod: String? = null
            var themeIsDarkMethod: String? = null
            classDefForEach { cls ->
                if (themeType != null) return@classDefForEach
                val getColor = cls.methods.firstOrNull { m ->
                    m.parameters.size == 3 &&
                        m.parameters[0].type == "[Z" &&
                        m.parameters[1].type == "I" &&
                        m.parameters[2].type == "Z" &&
                        m.returnType == "I" &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference
                            ref is MethodReference &&
                                ref.definingClass == cls.type &&
                                ref.parameterTypes == listOf("Landroid/util/SparseIntArray;", "I", "[Z") &&
                                ref.returnType == "I"
                        } == true
                } ?: return@classDefForEach
                val isDark = cls.methods.firstOrNull { m ->
                    if (m.parameters.isNotEmpty() || m.returnType != "Z") return@firstOrNull false
                    val insns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
                    val callsInfoDark = insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference &&
                            ref.definingClass == themeInfoType &&
                            ref.name == themeInfoIsDarkMethod &&
                            ref.parameterTypes.isEmpty() &&
                            ref.returnType == "Z"
                    }
                    val hasXor = insns.any { it.opcode == Opcode.XOR_INT_LIT8 }
                    callsInfoDark && !hasXor
                } ?: return@classDefForEach
                themeType = cls.type
                themeGetColorMethod = getColor.name
                themeIsDarkMethod = isDark.name
            }
            if (themeType != null && themeGetColorMethod != null && themeIsDarkMethod != null) {
                val themeMutable = mutableClassDefBy(themeType!!)
                val themeGetColorSimple = themeMutable.methods.firstOrNull { m ->
                    m.parameters.size == 1 &&
                        m.parameters[0].type == "I" &&
                        m.returnType == "I" &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference
                            ref is MethodReference &&
                                ref.definingClass == themeType &&
                                ref.name == themeGetColorMethod &&
                                ref.parameterTypes == listOf("[Z", "I", "Z")
                        } == true &&
                        m.implementation?.instructions?.none { insn ->
                            (insn as? WideLiteralInstruction)?.wideLiteral == 1L
                        } == true
                }
                val themeGetColorProvider = themeMutable.methods.firstOrNull { m ->
                    m.parameters.size == 2 &&
                        m.parameters[0].type == "I" &&
                        m.parameters[1].type.startsWith("L") &&
                        m.returnType == "I"
                }
                val themeGetCachedWallpaper = themeMutable.methods.firstOrNull { m ->
                    if (m.parameters.isNotEmpty() || m.returnType != "Landroid/graphics/drawable/Drawable;") return@firstOrNull false
                    val insns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
                    val sgetDrawableCount = insns.count { insn ->
                        insn.opcode == Opcode.SGET_OBJECT &&
                            ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.type == "Landroid/graphics/drawable/Drawable;"
                    }
                    insns.size <= 10 && sgetDrawableCount == 2
                }

                // Register R8-resolved ThemeKeyMap & Theme accessors inside ApplicationLoader.onCreate
                val keyClsJava = themeKeyMapType!!.removePrefix("L").removeSuffix(";").replace('/', '.')
                val themeClsJava = themeType!!.removePrefix("L").removeSuffix(";").replace('/', '.')
                val simpleMethodName = themeGetColorSimple?.name ?: ""
                mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                    it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
                }?.addInstructions(
                    0,
                    """
                    const-string v0, "$keyClsJava"
                    const-string v1, "$themeKeyLookupMethod"
                    const-string v2, "$themeClsJava"
                    const-string v3, "$simpleMethodName"
                    const-string v4, "$themeIsDarkMethod"
                    invoke-static {v0, v1, v2, v3, v4}, $HOOKS_CLASS->registerThemeAccess(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V
                    """.trimIndent(),
                )
                // Hook Theme.getColor(boolean[], int, boolean) -> x0
                themeMutable.methods.firstOrNull {
                    it.name == themeGetColorMethod &&
                        it.parameters.size == 3 &&
                        it.parameters[0].type == "[Z" &&
                        it.parameters[1].type == "I" &&
                        it.parameters[2].type == "Z" &&
                        it.returnType == "I"
                }?.addInstructions(
                    0,
                    """
                    invoke-static {}, $themeType->$themeIsDarkMethod()Z
                    move-result v0
                    if-eqz v0, :vg_amoled_skip
                    invoke-static {p1}, $HOOKS_CLASS->getAmoledColor(I)I
                    move-result v0
                    if-eqz v0, :vg_amoled_skip
                    return v0
                    :vg_amoled_skip
                    nop
                    """.trimIndent(),
                )
                // Hook Theme.getColor(int, ResourcesProvider) -> w0 (covers ChatActivity top/bottom bars & sheets)
                themeGetColorProvider?.addInstructions(
                    0,
                    """
                    invoke-static {}, $themeType->$themeIsDarkMethod()Z
                    move-result v0
                    if-eqz v0, :vg_amoled_w0_skip
                    invoke-static {p0}, $HOOKS_CLASS->getAmoledColor(I)I
                    move-result v0
                    if-eqz v0, :vg_amoled_w0_skip
                    return v0
                    :vg_amoled_w0_skip
                    nop
                    """.trimIndent(),
                )
                // Hook Theme.getCachedWallpaper() -> s0 (pure black #000000 wallpaper in chats & channels in dark mode)
                themeGetCachedWallpaper?.addInstructions(
                    0,
                    """
                    invoke-static {}, $themeType->$themeIsDarkMethod()Z
                    move-result v0
                    if-eqz v0, :vg_amoled_wp_skip
                    invoke-static {}, $HOOKS_CLASS->getAmoledWallpaperDrawable()Landroid/graphics/drawable/Drawable;
                    move-result-object v0
                    if-eqz v0, :vg_amoled_wp_skip
                    return-object v0
                    :vg_amoled_wp_skip
                    nop
                    """.trimIndent(),
                )
            }
        }

        // 15. Chat Ergonomics: Disable chat swipe actions (ItemTouchHelper.Callback in DialogsActivity)
        var swipeCallbackType: String? = null
        var movementFlagsMethodName: String? = null
        classDefForEach { cls ->
            if (swipeCallbackType != null) return@classDefForEach
            val moveMethod = cls.methods.firstOrNull { m ->
                m.parameters.size == 2 &&
                    m.parameters[0].type == "Landroidx/recyclerview/widget/RecyclerView;" &&
                    m.returnType == "I" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference && ref.name == "setSliding" && ref.parameterTypes == listOf("Z")
                    } == true
            } ?: return@classDefForEach
            val hasDialogId = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is MethodReference && ref.name == "getDialogId" && ref.returnType == "J"
                } == true
            }
            if (hasDialogId) {
                swipeCallbackType = cls.type
                movementFlagsMethodName = moveMethod.name
            }
        }
        if (swipeCallbackType != null && movementFlagsMethodName != null) {
            mutableClassDefBy(swipeCallbackType!!).methods.firstOrNull {
                it.name == movementFlagsMethodName &&
                    it.parameters.size == 2 &&
                    it.parameters[0].type == "Landroidx/recyclerview/widget/RecyclerView;" &&
                    it.returnType == "I"
            }?.addInstructions(
                0,
                """
                invoke-static {}, $HOOKS_CLASS->shouldDisableChatSwipe()Z
                move-result v0
                if-eqz v0, :vg_allow_swipe
                const/4 v0, 0x0
                return v0
                :vg_allow_swipe
                nop
                """.trimIndent(),
            )
        }

        // 16. Chat Ergonomics: Disable auto-jump to next channel (ChatPullingDownDrawable.getNextUnreadDialog: static (JIIZ[I)TLRPC$Dialog;)
        var nextChannelType: String? = null
        var nextChannelMethodName: String? = null
        classDefForEach { cls ->
            if (nextChannelType != null) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                method.parameters.size == 5 &&
                    method.parameters[0].type == "J" &&
                    method.parameters[1].type == "I" &&
                    method.parameters[2].type == "I" &&
                    method.parameters[3].type == "Z" &&
                    method.parameters[4].type == "[I" &&
                    method.returnType == "Lorg/telegram/tgnet/TLRPC${'$'}Dialog;"
            }
            if (m != null) {
                nextChannelType = cls.type
                nextChannelMethodName = m.name
            }
        }
        if (nextChannelType != null && nextChannelMethodName != null) {
            mutableClassDefBy(nextChannelType!!).methods.firstOrNull {
                it.name == nextChannelMethodName &&
                    it.parameters.size == 5 &&
                    it.parameters[0].type == "J" &&
                    it.parameters[4].type == "[I" &&
                    it.returnType == "Lorg/telegram/tgnet/TLRPC${'$'}Dialog;"
            }?.addInstructions(
                0,
                """
                invoke-static {}, $HOOKS_CLASS->shouldDisableNextChannel()Z
                move-result v0
                if-eqz v0, :vg_allow_next_ch
                const/4 v0, 0x0
                return-object v0
                :vg_allow_next_ch
                nop
                """.trimIndent(),
            )

            // Also suppress the pull-up gesture & "No unread channels" overlay at the bottom of broadcast channels
            var chatLayoutMgrType: String? = null
            var scrollVertMethodName: String? = null
            classDefForEach { cls ->
                if (chatLayoutMgrType != null) return@classDefForEach
                val m = cls.methods.firstOrNull { method ->
                    if (method.parameters.size != 3 || method.parameters[0].type != "I" || method.returnType != "I") {
                        return@firstOrNull false
                    }
                    val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                    val hasMegagroup = insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is FieldReference &&
                            ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Chat;" &&
                            ref.name == "megagroup" &&
                            ref.type == "Z"
                    }
                    val refsPullDrawable = insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        (ref is FieldReference && ref.type == nextChannelType) ||
                            (ref is MethodReference && ref.definingClass == nextChannelType)
                    }
                    hasMegagroup && refsPullDrawable
                }
                if (m != null) {
                    chatLayoutMgrType = cls.type
                    scrollVertMethodName = m.name
                }
            }
            if (chatLayoutMgrType != null && scrollVertMethodName != null) {
                val scrollMethod = mutableClassDefBy(chatLayoutMgrType!!).methods.firstOrNull {
                    it.name == scrollVertMethodName &&
                        it.parameters.size == 3 &&
                        it.parameters[0].type == "I" &&
                        it.returnType == "I"
                }
                val insns = scrollMethod?.implementation?.instructions?.toList()
                if (scrollMethod != null && insns != null) {
                    val megagroupIdx = insns.indexOfFirst { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is FieldReference &&
                            ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Chat;" &&
                            ref.name == "megagroup" &&
                            ref.type == "Z"
                    }
                    if (megagroupIdx > 2) {
                        // Find move-result right after ChatObject.isChannel(TLRPC$Chat)Z before megagroup check
                        var insertIdx = -1
                        var reg = -1
                        for (i in (megagroupIdx - 1) downTo maxOf(1, megagroupIdx - 8)) {
                            if (insns[i].opcode == Opcode.MOVE_RESULT) {
                                val prevRef = (insns[i - 1] as? ReferenceInstruction)?.reference
                                if (prevRef is MethodReference &&
                                    prevRef.parameterTypes == listOf("Lorg/telegram/tgnet/TLRPC${'$'}Chat;") &&
                                    prevRef.returnType == "Z"
                                ) {
                                    reg = (insns[i] as OneRegisterInstruction).registerA
                                    insertIdx = i + 1
                                    break
                                }
                            }
                        }
                        if (insertIdx > 0 && reg in 0..15) {
                            scrollMethod.addInstructions(
                                insertIdx,
                                """
                                if-eqz v$reg, :vg_skip_ch_pull
                                invoke-static {}, $HOOKS_CLASS->shouldDisableNextChannel()Z
                                move-result v$reg
                                xor-int/lit8 v$reg, v$reg, 0x1
                                :vg_skip_ch_pull
                                nop
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }
        }
    }
}
