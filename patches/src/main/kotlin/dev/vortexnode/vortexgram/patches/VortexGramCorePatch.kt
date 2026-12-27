package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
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
private const val LONG_POSTS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramLongPosts;"
private const val INPUT_TOOLS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramInputTools;"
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
        val metaText = "version=$VORTEXGRAM_BUILD_VERSION\n"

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
    description = "Dedicated VortexGram Settings (20 locales, live search, AMOLED Black, chat ergonomics), About updater, diagnostic logs, cert spoof, ad/analytics/upsell/stories/update controls.",
) {
    compatibleWith(TELEGRAM_COMPAT)
    extendWith("extensions/vortexgram.rve")
    dependsOn(vortexGramResourcePatch)

    execute {
        // 1. ApplicationLoader.onCreate()V
        val appLoaderDef = findApplicationLoaderDef()
        val baseFragmentType = findBaseFragmentType()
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
                val insnList = insns.toList()
                val isUtilitiesBytesToHex: (Int) -> Boolean = { idx ->
                    val ref = (insnList[idx] as? ReferenceInstruction)?.reference
                    ref is MethodReference &&
                        ref.definingClass == "Lorg/telegram/messenger/Utilities;" &&
                        ref.parameterTypes == listOf("[B") &&
                        ref.returnType == "Ljava/lang/String;"
                }
                val targetIdx = insnList.indices.firstOrNull { idx ->
                    if (!isUtilitiesBytesToHex(idx)) return@firstOrNull false
                    val from = maxOf(0, idx - 10)
                    (from until idx).any { j ->
                        val r = (insnList[j] as? ReferenceInstruction)?.reference
                        r is MethodReference && r.name == "digest"
                    }
                } ?: insnList.indices.firstOrNull(isUtilitiesBytesToHex) ?: -1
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

        // 2b. Fix Firebase Push (FCM) after re-signing & package rename:
        // Map X-Android-Package and X-Android-Cert in FirebaseInstallationServiceClient.openHttpURLConnection
        var fisClassType: String? = null
        var fisMethodName: String? = null
        classDefForEach { cls ->
            if (fisClassType != null) return@classDefForEach
            val match = cls.methods.firstOrNull { m ->
                if (m.parameters.size != 2 ||
                    m.parameters[0].type != "Ljava/net/URL;" ||
                    m.parameters[1].type != "Ljava/lang/String;" ||
                    m.returnType != "Ljava/net/HttpURLConnection;"
                ) return@firstOrNull false
                val insns = m.implementation?.instructions ?: return@firstOrNull false
                var hasPkg = false
                var hasCert = false
                var hasKey = false
                for (insn in insns) {
                    val s = ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string ?: continue
                    if (s == "X-Android-Package") hasPkg = true
                    else if (s == "X-Android-Cert") hasCert = true
                    else if (s == "x-goog-api-key") hasKey = true
                }
                hasPkg && hasCert && hasKey
            }
            if (match != null) {
                fisClassType = cls.type
                fisMethodName = match.name
            }
        }
        var fisPkgHooked = false
        var fisCertHooked = false
        if (fisClassType != null && fisMethodName != null) {
            val fisMethod = mutableClassDefBy(fisClassType!!).methods.firstOrNull {
                it.name == fisMethodName &&
                    it.parameters.size == 2 &&
                    it.parameters[0].type == "Ljava/net/URL;" &&
                    it.returnType == "Ljava/net/HttpURLConnection;"
            }
            val insns = fisMethod?.implementation?.instructions?.toList()
            if (fisMethod != null && insns != null) {
                val insertions = mutableListOf<Pair<Int, String>>()
                for (i in insns.indices) {
                    val s = ((insns[i] as? ReferenceInstruction)?.reference as? StringReference)?.string ?: continue
                    if (s != "X-Android-Package" && s != "X-Android-Cert") continue
                    val headerReg = (insns[i] as? OneRegisterInstruction)?.registerA ?: continue
                    val end = minOf(insns.size - 1, i + 10)
                    for (j in (i + 1)..end) {
                        val ref = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                        if (ref.definingClass == "Ljava/net/URLConnection;" &&
                            ref.name == "addRequestProperty" &&
                            ref.parameterTypes == listOf("Ljava/lang/String;", "Ljava/lang/String;")
                        ) {
                            val fi = insns[j] as? FiveRegisterInstruction ?: continue
                            if (fi.registerD == headerReg && fi.registerE in 0..15) {
                                val valReg = fi.registerE
                                if (s == "X-Android-Package") {
                                    insertions.add(
                                        j to """
                                        invoke-static {v$valReg}, $HOOKS_CLASS->resolveFirebasePackage(Ljava/lang/String;)Ljava/lang/String;
                                        move-result-object v$valReg
                                        """.trimIndent(),
                                    )
                                    fisPkgHooked = true
                                } else {
                                    insertions.add(
                                        j to """
                                        invoke-static {v$valReg}, $HOOKS_CLASS->resolveFirebaseCertSha1(Ljava/lang/String;)Ljava/lang/String;
                                        move-result-object v$valReg
                                        """.trimIndent(),
                                    )
                                    fisCertHooked = true
                                }
                                break
                            }
                        }
                    }
                }
                for ((idx, code) in insertions.sortedByDescending { it.first }) {
                    fisMethod.addInstructions(idx, code)
                }
            }
        }
        check(fisPkgHooked && fisCertHooked) {
            "Failed to hook Firebase Installations headers (pkg=$fisPkgHooked, cert=$fisCertHooked)"
        }

        // 3. R8-resilient fingerprint for Telegram Settings tab (BaseFragment + fillItems(ArrayList)V referencing PREMIUM_GRACE)
        var settingsType: String? = null
        var settingsMethodName: String? = null
        classDefForEach { cls ->
            if (settingsType != null) return@classDefForEach
            if (cls.superclass != baseFragmentType) return@classDefForEach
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
        val settingsDef = settingsType?.let { classDefByOrNull(it) }
            ?: error("SettingsActivity (PREMIUM_GRACE) not found")
        val mSettings = mutableClassDefBy(settingsDef)
        val fillMethod = mSettings.methods.firstOrNull {
            (settingsMethodName == null || it.name == settingsMethodName) &&
                it.parameters.size == 1 &&
                it.parameters[0].type == "Ljava/util/ArrayList;" &&
                it.returnType == "V"
        } ?: error("SettingsActivity fillItems(ArrayList)V not found")
        val fillInsns = fillMethod.implementation?.instructions?.toList()
        if (fillInsns != null) {
            // Structurally resolve UItem class, asCustom(View), text/subtext fields, and superclass viewType field
            val candidateUItemTypes = linkedSetOf<String>()
            for (insn in fillInsns) {
                val ref = (insn as? ReferenceInstruction)?.reference
                if (ref is MethodReference && ref.returnType == ref.definingClass && ref.definingClass.startsWith("L")) {
                    candidateUItemTypes.add(ref.definingClass)
                }
            }
            var uItemType: String? = null
            var uItemAsCustom: String? = null
            var uItemTitleField: String? = null
            var uItemSubField: String? = null
            var uItemViewTypeField: String? = null
            for (candType in candidateUItemTypes) {
                val uDef = classDefByOrNull(candType) ?: continue
                val customM = uDef.methods.firstOrNull { m ->
                    m.parameters.size == 1 &&
                        m.parameters[0].type == "Landroid/view/View;" &&
                        m.returnType == candType &&
                        m.implementation?.instructions?.any { insn ->
                            insn.opcode == Opcode.CONST_4 && (insn as? WideLiteralInstruction)?.wideLiteral == -1L
                        } == true
                } ?: continue
                uItemType = candType
                uItemAsCustom = customM.name
                // Find title (p0) and subtext (p1) CharSequence fields via static (String, String, OnClickListener) factory
                val twoStrFactory = uDef.methods.firstOrNull { m ->
                    m.parameters.size == 3 &&
                        m.parameters[0].type == "Ljava/lang/String;" &&
                        m.parameters[1].type == "Ljava/lang/String;" &&
                        m.parameters[2].type == "Landroid/view/View${'$'}OnClickListener;" &&
                        m.returnType == candType
                }
                val csWrites = twoStrFactory?.implementation?.instructions?.mapNotNull { insn ->
                    if (insn.opcode != Opcode.IPUT_OBJECT) return@mapNotNull null
                    val fRef = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: return@mapNotNull null
                    if (fRef.definingClass == candType && fRef.type == "Ljava/lang/CharSequence;") fRef.name else null
                } ?: emptyList()
                if (csWrites.size >= 2) {
                    uItemTitleField = csWrites[0]
                    uItemSubField = csWrites[1]
                } else {
                    val csFields = uDef.instanceFields.filter { it.type == "Ljava/lang/CharSequence;" }.map { it.name }
                    if (csFields.size >= 2) {
                        uItemTitleField = csFields[0]
                        uItemSubField = csFields[1]
                    }
                }
                val superDef = uDef.superclass?.let { classDefByOrNull(it) }
                uItemViewTypeField = superDef?.instanceFields?.firstOrNull { it.type == "I" }?.name
                break
            }
            check(uItemType != null && uItemAsCustom != null) {
                "Failed to structurally resolve UItem / asCustom(View) from SettingsActivity"
            }
            val uItemJavaName = uItemType!!.removePrefix("L").removeSuffix(";").replace('/', '.')
            val packedUItem = listOf(
                uItemJavaName,
                uItemAsCustom ?: "",
                uItemTitleField ?: "",
                uItemSubField ?: "",
                uItemViewTypeField ?: "",
            ).joinToString("|")
            mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                """
                const-string v0, "$packedUItem"
                invoke-static {v0}, $HOOKS_CLASS->registerUItemBridge(Ljava/lang/String;)V
                """.trimIndent(),
            )

            val retIdx = fillInsns.indexOfLast { it.opcode == Opcode.RETURN_VOID }
            if (retIdx >= 0) {
                fillMethod.addInstructions(
                    retIdx,
                    "invoke-static {p0, p1}, $HOOKS_CLASS->injectSettingsCard(Ljava/lang/Object;Ljava/util/ArrayList;)V",
                )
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

        // 6. Pass 2: Block ONLY TL_help_saveAppLog analytics upload in PushListenerController
        // (must NOT return early from lambda$sendRegistrationToServer$1, or setRegId + registerForPush never run!)
        var appLogBlocked = false
        val pushDef = classDefByOrNull("Lorg/telegram/messenger/PushListenerController;")
        if (pushDef != null) {
            val regMethod = mutableClassDefBy(pushDef).methods.firstOrNull { method ->
                method.returnType == "V" &&
                    method.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is TypeReference && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}TL_help_saveAppLog;"
                    } == true
            }
            val insns = regMethod?.implementation?.instructions?.toList()
            if (regMethod != null && insns != null) {
                for (k in insns.indices) {
                    val insn = insns[k]
                    if (insn.opcode != Opcode.INVOKE_VIRTUAL) continue
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (ref.definingClass == "Lorg/telegram/tgnet/ConnectionsManager;" &&
                        ref.name == "sendRequest" &&
                        ref.parameterTypes == listOf("Lorg/telegram/tgnet/TLObject;", "Lorg/telegram/tgnet/RequestDelegate;")
                    ) {
                        val fi = insn as? FiveRegisterInstruction ?: continue
                        val cmReg = fi.registerC
                        val reqReg = fi.registerD
                        val cbReg = fi.registerE
                        if (cmReg in 0..15 && reqReg in 0..15 && cbReg in 0..15) {
                            regMethod.replaceInstruction(
                                k,
                                """
                                invoke-static {}, $HOOKS_CLASS->isDisableAnalyticsEnabled()Z
                                move-result v$cbReg
                                if-nez v$cbReg, :vg_skip_applog_send
                                const/4 v$cbReg, 0x0
                                invoke-virtual {v$cmReg, v$reqReg, v$cbReg}, Lorg/telegram/tgnet/ConnectionsManager;->sendRequest(Lorg/telegram/tgnet/TLObject;Lorg/telegram/tgnet/RequestDelegate;)I
                                :vg_skip_applog_send
                                nop
                                """.trimIndent(),
                            )
                            appLogBlocked = true
                            break
                        }
                    }
                }
            }
        }
        check(appLogBlocked) { "Failed to surgically guard TL_help_saveAppLog sendRequest in PushListenerController" }

        // 7. Pass 2: Block channel sponsored messages (R8-resilient: MessagesController method taking (J) referencing TL_messages_getSponsoredMessages)
        val msgCtrlType = findControllerType("getMessagesController")
        val msgCtrlDef = classDefByOrNull(msgCtrlType)
            ?: error("MessagesController class not found ($msgCtrlType)")
        val sponsoredMethod = mutableClassDefBy(msgCtrlDef).methods.firstOrNull { m ->
            m.parameters.size == 1 &&
                m.parameters[0].type == "J" &&
                m.returnType.startsWith("L") &&
                m.implementation?.instructions?.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is TypeReference && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}TL_messages_getSponsoredMessages;"
                } == true
        } ?: error("MessagesController.getSponsoredMessages(J) not found in $msgCtrlType")
        sponsoredMethod.addInstructions(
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

        // 8. Pass 2: Hide Stories bar in DialogsActivity (R8-resilient: match BOTH getLastStoryViewer AND the visibility flag sequence)
        var dialogsType: String? = null
        var storiesVisMethodName: String? = null
        var storiesHookIdx = -1
        var regOnlySelfFound = -1
        var regScratchFound = -1
        var regHasStoriesFound = -1
        classDefForEach { cls ->
            if (dialogsType != null) return@classDefForEach
            if (cls.superclass != baseFragmentType) return@classDefForEach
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

        // 15b. Chat Ergonomics: Disable pull-to-archive gesture at top of chat list
        // Layer 1: DialogsActivity LinearLayoutManager.scrollVerticallyBy - clamp drag to stop at chat #1 (native fling-stop path),
        //          never scrolling into position 0 (hidden Archive) or stretching viewOffset.
        // Layer 2: DialogsRecyclerView.onTouchEvent - force snap-back branch (archiveStage=2 + viewOffset->0) on release
        //          instead of skipping snap-back, preventing any stuck/stretched archive header.
        var dialogsRvType: String? = null
        classDefForEach { cls ->
            if (dialogsRvType != null) return@classDefForEach
            val hasTouch = cls.methods.any { m ->
                m.name == "onTouchEvent" &&
                    m.parameters.size == 1 &&
                    m.parameters[0].type == "Landroid/view/MotionEvent;" &&
                    m.returnType == "Z"
            }
            if (!hasTouch) return@classDefForEach
            val hasArchiveHidden = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "archiveHidden"
                } == true
            }
            if (hasArchiveHidden) {
                dialogsRvType = cls.type
            }
        }
        var dialogsActivityType: String? = null
        var hasHiddenArchiveName: String? = null
        if (dialogsRvType != null) {
            val touchM = mutableClassDefBy(dialogsRvType!!).methods.firstOrNull {
                it.name == "onTouchEvent" &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "Landroid/view/MotionEvent;" &&
                    it.returnType == "Z"
            }
            val tInsns = touchM?.implementation?.instructions?.toList()
            if (touchM != null && tInsns != null) {
                // Structurally resolve <DialogsActivity>-><hasHiddenArchive>()Z from:
                // const/4 vX, 0x2 ; if-ne ... ; invoke-virtual {vZ}, <DialogsActivity>-><hasHiddenArchive>()Z ; move-result vR
                var hasHiddenArchiveIdx = -1
                for (idx in 2 until tInsns.size - 1) {
                    val insn = tInsns[idx]
                    if (insn.opcode == Opcode.INVOKE_VIRTUAL && tInsns[idx + 1].opcode == Opcode.MOVE_RESULT) {
                        val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        if (mref != null &&
                            mref.parameterTypes.isEmpty() &&
                            mref.returnType == "Z" &&
                            !mref.definingClass.startsWith("Landroid/") &&
                            !mref.definingClass.startsWith("Landroidx/")
                        ) {
                            val hasStage2Check = (maxOf(0, idx - 4) until idx).any { j ->
                                tInsns[j].opcode == Opcode.CONST_4 &&
                                    (tInsns[j] as? NarrowLiteralInstruction)?.narrowLiteral == 2
                            }
                            if (hasStage2Check) {
                                dialogsActivityType = mref.definingClass
                                hasHiddenArchiveName = mref.name
                                hasHiddenArchiveIdx = idx
                                break
                            }
                        }
                    }
                }
                // Layer 2 (safety net): in onTouchEvent ACTION_UP/CANCEL, after the 200ms (0xc8) pull duration check
                // (const-wide/16 vC, 0xc8 ; cmp-long vC, vElapsed, vC ; if-ltz vC, :snap_back),
                // force vC = -1 when disable_pull_to_archive is enabled so it always runs the smooth snap-back animation.
                if (hasHiddenArchiveIdx > 0) {
                    var snapIfIdx = -1
                    var cmpReg = -1
                    for (idx in hasHiddenArchiveIdx until tInsns.size - 2) {
                        val insn = tInsns[idx]
                        if ((insn.opcode == Opcode.CONST_WIDE_16 || insn.opcode == Opcode.CONST_WIDE_32 || insn.opcode == Opcode.CONST_WIDE) &&
                            (insn as? WideLiteralInstruction)?.wideLiteral == 0xc8L
                        ) {
                            for (j in idx + 1 until minOf(tInsns.size - 1, idx + 4)) {
                                if (tInsns[j].opcode == Opcode.CMP_LONG && tInsns[j + 1].opcode == Opcode.IF_LTZ) {
                                    val r = (tInsns[j + 1] as OneRegisterInstruction).registerA
                                    if (r in 0..15) {
                                        cmpReg = r
                                        snapIfIdx = j + 1
                                    }
                                    break
                                }
                            }
                            if (snapIfIdx > 0) break
                        }
                    }
                    if (snapIfIdx > 0 && cmpReg in 0..15) {
                        touchM.addInstructions(
                            snapIfIdx,
                            """
                            if-ltz v$cmpReg, :vg_arch_snap_done
                            invoke-static {}, $HOOKS_CLASS->shouldDisablePullToArchive()Z
                            move-result v$cmpReg
                            if-nez v$cmpReg, :vg_arch_force_snap
                            const/4 v$cmpReg, 0x0
                            goto :vg_arch_snap_done
                            :vg_arch_force_snap
                            const/4 v$cmpReg, -0x1
                            :vg_arch_snap_done
                            nop
                            """.trimIndent(),
                        )
                    }
                }
            }
        }

        // Layer 1: DialogsActivity LinearLayoutManager.scrollVerticallyBy
        if (dialogsActivityType != null && hasHiddenArchiveName != null) {
            var dialogsLmType: String? = null
            var scrollVertName: String? = null
            classDefForEach { cls ->
                if (dialogsLmType != null) return@classDefForEach
                val m = cls.methods.firstOrNull { method ->
                    if (method.parameters.size != 3 || method.parameters[0].type != "I" || method.returnType != "I") {
                        return@firstOrNull false
                    }
                    val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                    var hasArchiveFolderId = false
                    var hasHiddenCheck = false
                    for (insn in insns) {
                        if (!hasArchiveFolderId && insn is WideLiteralInstruction && insn.wideLiteral == 0x2000000000000001L) {
                            hasArchiveFolderId = true
                        }
                        if (!hasHiddenCheck && insn.opcode == Opcode.INVOKE_VIRTUAL) {
                            val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            if (mref != null &&
                                mref.definingClass == dialogsActivityType &&
                                mref.name == hasHiddenArchiveName &&
                                mref.parameterTypes.isEmpty() &&
                                mref.returnType == "Z"
                            ) {
                                hasHiddenCheck = true
                            }
                        }
                        if (hasArchiveFolderId && hasHiddenCheck) return@firstOrNull true
                    }
                    false
                }
                if (m != null) {
                    dialogsLmType = cls.type
                    scrollVertName = m.name
                }
            }
            if (dialogsLmType != null && scrollVertName != null) {
                val lmM = mutableClassDefBy(dialogsLmType!!).methods.firstOrNull {
                    it.name == scrollVertName &&
                        it.parameters.size == 3 &&
                        it.parameters[0].type == "I" &&
                        it.returnType == "I"
                }
                val lmInsns = lmM?.implementation?.instructions?.toList()
                if (lmM != null && lmInsns != null) {
                    // Find fling-vs-drag split:
                    // if-nez vDrag, :drag_branch
                    // iget-object ... ; invoke-virtual findViewByPosition(vFirstPos) ; move-result-object ; if-eqz
                    // const/16 vScratch, 0xa ; if-ge vFirstPos, vScratch, ... ; const/4 ..., 0x0 ; if-ge vArchFlag, vFirstPos, ...
                    var dragBranchIdx = -1
                    var dragReg = -1
                    var scratchReg = -1
                    var firstPosReg = -1
                    var archFlagReg = -1
                    for (idx in 0 until lmInsns.size - 10) {
                        if (lmInsns[idx].opcode == Opcode.IF_NEZ) {
                            for (j in idx + 1 until minOf(lmInsns.size - 3, idx + 8)) {
                                if (lmInsns[j].opcode == Opcode.CONST_16 &&
                                    (lmInsns[j] as? NarrowLiteralInstruction)?.narrowLiteral == 10 &&
                                    lmInsns[j + 1].opcode == Opcode.IF_GE &&
                                    lmInsns[j + 2].opcode == Opcode.CONST_4 &&
                                    lmInsns[j + 3].opcode == Opcode.IF_GE
                                ) {
                                    val dReg = (lmInsns[idx] as OneRegisterInstruction).registerA
                                    val sReg = (lmInsns[j] as OneRegisterInstruction).registerA
                                    val fpReg = (lmInsns[j + 1] as TwoRegisterInstruction).registerA
                                    val afReg = (lmInsns[j + 3] as TwoRegisterInstruction).registerA
                                    if (dReg in 0..15 && sReg in 0..15 && fpReg in 0..15 && afReg in 0..15) {
                                        dragBranchIdx = idx
                                        dragReg = dReg
                                        scratchReg = sReg
                                        firstPosReg = fpReg
                                        archFlagReg = afReg
                                    }
                                    break
                                }
                            }
                            if (dragBranchIdx >= 0) break
                        }
                    }

                    // Find the clamp negation right after Math.abs(dy):
                    // invoke-static {vDy}, Ljava/lang/Math;->abs(I)I ; move-result vAbs ; if-ge vClamp, vAbs, ... ; neg-int vClamp, vClamp
                    var negIntIdx = -1
                    var clampReg = -1
                    if (dragBranchIdx >= 0) {
                        for (idx in dragBranchIdx until lmInsns.size - 3) {
                            if (lmInsns[idx].opcode == Opcode.INVOKE_STATIC &&
                                lmInsns[idx + 1].opcode == Opcode.MOVE_RESULT &&
                                lmInsns[idx + 2].opcode == Opcode.IF_GE &&
                                lmInsns[idx + 3].opcode == Opcode.NEG_INT
                            ) {
                                val mref = (lmInsns[idx] as? ReferenceInstruction)?.reference as? MethodReference
                                if (mref != null &&
                                    mref.definingClass == "Ljava/lang/Math;" &&
                                    mref.name == "abs" &&
                                    mref.parameterTypes.size == 1 &&
                                    mref.parameterTypes[0] == "I"
                                ) {
                                    val cReg = (lmInsns[idx + 3] as TwoRegisterInstruction).registerA
                                    if (cReg in 0..15) {
                                        clampReg = cReg
                                        negIntIdx = idx + 3
                                    }
                                    break
                                }
                            }
                        }
                    }

                    // Inject at higher index first (negIntIdx), then lower index (dragBranchIdx)
                    if (dragBranchIdx >= 0 && negIntIdx > dragBranchIdx && clampReg in 0..15) {
                        lmM.addInstructions(
                            negIntIdx,
                            """
                            if-gez v$clampReg, :vg_pull_clamp_nonneg
                            const/4 v$clampReg, 0x0
                            :vg_pull_clamp_nonneg
                            nop
                            """.trimIndent(),
                        )
                        lmM.addInstructions(
                            dragBranchIdx,
                            """
                            if-eqz v$dragReg, :vg_no_block_pull
                            if-eqz v$archFlagReg, :vg_no_block_pull
                            invoke-static {}, $HOOKS_CLASS->shouldDisablePullToArchive()Z
                            move-result v$scratchReg
                            if-eqz v$scratchReg, :vg_no_block_pull
                            if-nez v$firstPosReg, :vg_block_pull_clamp
                            const/4 v$scratchReg, 0x0
                            return v$scratchReg
                            :vg_block_pull_clamp
                            const/4 v$dragReg, 0x0
                            :vg_no_block_pull
                            nop
                            """.trimIndent(),
                        )
                    }
                }
            }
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
                        // Also locate forum-topic pull check right after megagroup (iget-boolean isTopicMode -> if-eqz -> iget-object TLRPC$User)
                        var topicInsertIdx = -1
                        var topicReg = -1
                        for (i in (megagroupIdx + 1) until minOf(insns.size - 3, megagroupIdx + 14)) {
                            if (insns[i].opcode == Opcode.IGET_BOOLEAN && insns[i + 1].opcode == Opcode.IF_EQZ) {
                                val nextRef = (insns[i + 2] as? ReferenceInstruction)?.reference
                                if (nextRef is FieldReference && nextRef.type == "Lorg/telegram/tgnet/TLRPC${'$'}User;") {
                                    val r = (insns[i] as TwoRegisterInstruction).registerA
                                    if (r in 0..15) {
                                        topicReg = r
                                        topicInsertIdx = i + 1
                                        break
                                    }
                                }
                            }
                        }

                        // Insert higher index first so earlier index stays valid
                        if (topicInsertIdx > 0 && topicReg in 0..15) {
                            scrollMethod.addInstructions(
                                topicInsertIdx,
                                """
                                if-eqz v$topicReg, :vg_skip_topic_pull
                                invoke-static {}, $HOOKS_CLASS->shouldDisableNextTopic()Z
                                move-result v$topicReg
                                xor-int/lit8 v$topicReg, v$topicReg, 0x1
                                :vg_skip_topic_pull
                                nop
                                """.trimIndent(),
                            )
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

            // 16b. Also guard ChatPullingDownDrawable.updateNextTopic()V directly for forum topics
            mutableClassDefBy(nextChannelType!!).methods.firstOrNull { m ->
                (m.accessFlags and 0x408) == 0 &&
                    m.parameters.isEmpty() &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is FieldReference && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}TL_forumTopic;"
                    } == true &&
                    m.implementation?.instructions?.none { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference && ref.name == nextChannelMethodName
                    } == true
            }?.addInstructions(
                0,
                """
                invoke-static {}, $HOOKS_CLASS->shouldDisableNextTopic()Z
                move-result v0
                if-eqz v0, :vg_allow_next_topic
                return-void
                :vg_allow_next_topic
                nop
                """.trimIndent(),
            )
        }

        // 17. Privacy: Forward without author (TLRPC$TL_messages_forwardMessages.serializeToStream -> drop_author = true)
        var fwdReqType: String? = null
        classDefForEach { cls ->
            if (cls.type == "Lorg/telegram/tgnet/TLRPC${'$'}TL_messages_forwardMessages;") {
                fwdReqType = cls.type
            }
        }
        if (fwdReqType != null) {
            mutableClassDefBy(fwdReqType!!).methods.firstOrNull {
                it.name == "serializeToStream" &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "Lorg/telegram/tgnet/OutputSerializedData;" &&
                    it.returnType == "V"
            }?.addInstructions(
                0,
                """
                invoke-static {}, $HOOKS_CLASS->isForwardNoAuthor()Z
                move-result v0
                if-eqz v0, :vg_keep_fwd_author
                const/4 v0, 0x1
                iput-boolean v0, p0, Lorg/telegram/tgnet/TLRPC${'$'}TL_messages_forwardMessages;->drop_author:Z
                :vg_keep_fwd_author
                nop
                """.trimIndent(),
            )
        }

        // 18. Media: Rear camera for video notes (Camera2 round-video recorder initial facing FRONT -> BACK)
        var facingEnumType: String? = null
        var backEnumFieldName: String? = null
        classDefForEach { cls ->
            if (facingEnumType != null || cls.superclass != "Ljava/lang/Enum;") return@classDefForEach
            val clinit = cls.methods.firstOrNull { it.name == "<clinit>" } ?: return@classDefForEach
            val insns = clinit.implementation?.instructions?.toList() ?: return@classDefForEach
            var hasFront = false
            var backStrIdx = -1
            for (i in insns.indices) {
                val ref = (insns[i] as? ReferenceInstruction)?.reference
                if (ref is StringReference) {
                    if (ref.string == "FRONT") hasFront = true
                    if (ref.string == "BACK") backStrIdx = i
                }
            }
            if (hasFront && backStrIdx >= 0) {
                for (i in (backStrIdx + 1) until minOf(insns.size, backStrIdx + 8)) {
                    val ref = (insns[i] as? ReferenceInstruction)?.reference
                    if (insns[i].opcode == Opcode.SPUT_OBJECT && ref is FieldReference && ref.definingClass == cls.type && ref.type == cls.type) {
                        facingEnumType = cls.type
                        backEnumFieldName = ref.name
                        break
                    }
                }
            }
        }
        if (facingEnumType != null && backEnumFieldName != null) {
            var recorderType: String? = null
            var recorderFacingField: String? = null
            classDefForEach { cls ->
                if (recorderType != null) return@classDefForEach
                val initMethod = cls.methods.firstOrNull { it.name == "<init>" && it.parameters.size == 1 } ?: return@classDefForEach
                val insns = initMethod.implementation?.instructions?.toList() ?: return@classDefForEach
                val isRoundRecorder = insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is StringReference && ref.string.contains("maxDurationMs=60000")
                }
                if (!isRoundRecorder) return@classDefForEach
                val facingPut = insns.firstOrNull { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    insn.opcode == Opcode.IPUT_OBJECT && ref is FieldReference && ref.definingClass == cls.type && ref.type == facingEnumType
                }
                if (facingPut != null) {
                    recorderType = cls.type
                    recorderFacingField = ((facingPut as ReferenceInstruction).reference as FieldReference).name
                }
            }
            if (recorderType != null && recorderFacingField != null) {
                val initMethod = mutableClassDefBy(recorderType!!).methods.firstOrNull { it.name == "<init>" && it.parameters.size == 1 }
                val insns = initMethod?.implementation?.instructions?.toList()
                if (initMethod != null && insns != null) {
                    val putIdx = insns.indexOfFirst { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        insn.opcode == Opcode.IPUT_OBJECT && ref is FieldReference && ref.definingClass == recorderType && ref.name == recorderFacingField
                    }
                    if (putIdx >= 0) {
                        val reg = (insns[putIdx] as TwoRegisterInstruction).registerA
                        if (reg in 0..15) {
                            initMethod.addInstructions(
                                putIdx + 1,
                                """
                                invoke-static {}, $HOOKS_CLASS->isRearCameraVideoNotes()Z
                                move-result v$reg
                                if-eqz v$reg, :vg_keep_cam_facing
                                sget-object v$reg, $facingEnumType->$backEnumFieldName:$facingEnumType
                                iput-object v$reg, p0, $recorderType->$recorderFacingField:$facingEnumType
                                :vg_keep_cam_facing
                                iget-object v$reg, p0, $recorderType->$recorderFacingField:$facingEnumType
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }
        }

        // 19. Media: Save documents with original filename (FileLoader.getAttachFileName(String, TLObject))
        var fileLoaderType: String? = null
        var attachFileNameMethod: String? = null
        var docFileNameMethod: String? = null
        classDefForEach { cls ->
            if (fileLoaderType != null) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                if (method.parameters.size != 2 ||
                    method.parameters[0].type != "Ljava/lang/String;" ||
                    method.parameters[1].type != "Lorg/telegram/tgnet/TLObject;" ||
                    method.returnType != "Ljava/lang/String;"
                ) {
                    return@firstOrNull false
                }
                val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                val hasDocCheck = insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    insn.opcode == Opcode.INSTANCE_OF && ref is TypeReference && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}Document;"
                }
                val hasDcId = insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is FieldReference && ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Document;" && ref.name == "dc_id"
                }
                hasDocCheck && hasDcId
            } ?: return@classDefForEach
            val insns = m.implementation?.instructions?.toList() ?: return@classDefForEach
            val docNameCall = insns.firstOrNull { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference
                insn.opcode == Opcode.INVOKE_STATIC &&
                    ref is MethodReference &&
                    ref.definingClass == cls.type &&
                    ref.parameterTypes == listOf("Lorg/telegram/tgnet/TLRPC${'$'}Document;") &&
                    ref.returnType == "Ljava/lang/String;"
            } ?: return@classDefForEach
            fileLoaderType = cls.type
            attachFileNameMethod = m.name
            docFileNameMethod = ((docNameCall as ReferenceInstruction).reference as MethodReference).name
        }
        if (fileLoaderType != null && attachFileNameMethod != null && docFileNameMethod != null) {
            mutableClassDefBy(fileLoaderType!!).methods.firstOrNull {
                it.name == attachFileNameMethod &&
                    it.parameters.size == 2 &&
                    it.parameters[0].type == "Ljava/lang/String;" &&
                    it.parameters[1].type == "Lorg/telegram/tgnet/TLObject;" &&
                    it.returnType == "Ljava/lang/String;"
            }?.addInstructions(
                0,
                """
                instance-of v0, p1, Lorg/telegram/tgnet/TLRPC${'$'}Document;
                if-eqz v0, :vg_orig_fn_skip
                invoke-static {}, $HOOKS_CLASS->isOriginalFilename()Z
                move-result v0
                if-eqz v0, :vg_orig_fn_skip
                move-object v0, p1
                check-cast v0, Lorg/telegram/tgnet/TLRPC${'$'}Document;
                invoke-static {v0}, $fileLoaderType->$docFileNameMethod(Lorg/telegram/tgnet/TLRPC${'$'}Document;)Ljava/lang/String;
                move-result-object v1
                invoke-static {v0, v1}, $HOOKS_CLASS->resolveOriginalDocumentFileName(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;
                move-result-object v0
                if-eqz v0, :vg_orig_fn_skip
                return-object v0
                :vg_orig_fn_skip
                nop
                """.trimIndent(),
            )
        }

        // 20. Media: Voice messages in full music player (FragmentContextView click listener + AudioPlayerAlert)
        var ctxClickType: String? = null
        var msgObjType: String? = null
        var isMusicMethodName: String? = null
        var audioAlertType: String? = null
        classDefForEach { cls ->
            if (ctxClickType != null) return@classDefForEach
            if (!cls.interfaces.contains("Landroid/view/View${'$'}OnClickListener;")) return@classDefForEach
            val hasCtxField = cls.fields.any { it.type == "Lorg/telegram/ui/Components/FragmentContextView;" }
            if (!hasCtxField) return@classDefForEach
            val onClick = cls.methods.firstOrNull {
                it.name == "onClick" && it.parameters.size == 1 && it.parameters[0].type == "Landroid/view/View;"
            } ?: return@classDefForEach
            val insns = onClick.implementation?.instructions?.toList() ?: return@classDefForEach
            for (i in 0 until insns.size - 10) {
                val ref = (insns[i] as? ReferenceInstruction)?.reference
                if (insns[i].opcode == Opcode.INVOKE_VIRTUAL &&
                    ref is MethodReference &&
                    ref.parameterTypes.isEmpty() &&
                    ref.returnType == "Z" &&
                    insns[i + 1].opcode == Opcode.MOVE_RESULT &&
                    insns[i + 2].opcode == Opcode.IF_EQZ
                ) {
                    // Check for LaunchActivity instance-of and AudioPlayerAlert new-instance right after
                    var foundLaunch = false
                    var foundAlert: String? = null
                    for (j in (i + 3) until minOf(insns.size, i + 16)) {
                        val jRef = (insns[j] as? ReferenceInstruction)?.reference
                        if (insns[j].opcode == Opcode.INSTANCE_OF && jRef is TypeReference && jRef.type == "Lorg/telegram/ui/LaunchActivity;") {
                            foundLaunch = true
                        }
                        if (foundLaunch && insns[j].opcode == Opcode.NEW_INSTANCE && jRef is TypeReference) {
                            foundAlert = jRef.type
                            break
                        }
                    }
                    if (foundLaunch && foundAlert != null) {
                        ctxClickType = cls.type
                        msgObjType = ref.definingClass
                        isMusicMethodName = ref.name
                        audioAlertType = foundAlert
                        break
                    }
                }
            }
        }
        if (ctxClickType != null && msgObjType != null && isMusicMethodName != null && audioAlertType != null) {
            // Find MessageObject.isVoice()Z cleanly via TL_documentAttributeAudio.voice
            var isVoiceMethodName: String? = null
            classDefForEach { cls ->
                if (cls.type != msgObjType) return@classDefForEach
                val isVoiceDoc = cls.methods.firstOrNull { method ->
                    if (method.parameters.size != 1 || method.parameters[0].type != "Lorg/telegram/tgnet/TLRPC${'$'}Document;" || method.returnType != "Z") {
                        return@firstOrNull false
                    }
                    val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                    val hasVoiceField = insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is FieldReference && ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}DocumentAttribute;" && ref.name == "voice"
                    }
                    val hasXor = insns.any { it.opcode == Opcode.XOR_INT_2ADDR || it.opcode == Opcode.XOR_INT_LIT8 }
                    hasVoiceField && !hasXor
                }?.name ?: return@classDefForEach
                val isVoiceMsg = cls.methods.firstOrNull { method ->
                    if (method.parameters.size != 1 || method.parameters[0].type != "Lorg/telegram/tgnet/TLRPC${'$'}Message;" || method.returnType != "Z") {
                        return@firstOrNull false
                    }
                    val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                    insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference && ref.definingClass == cls.type && ref.name == isVoiceDoc
                    }
                }?.name ?: return@classDefForEach
                isVoiceMethodName = cls.methods.firstOrNull { method ->
                    if (method.parameters.isNotEmpty() || method.returnType != "Z") return@firstOrNull false
                    val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                    insns.size <= 10 && insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference && ref.definingClass == cls.type && ref.name == isVoiceMsg
                    }
                }?.name
            }

            if (isVoiceMethodName != null) {
                // 20a. Hook FragmentContextView click listener so tapping a voice bar opens AudioPlayerAlert
                val onClick = mutableClassDefBy(ctxClickType!!).methods.firstOrNull {
                    it.name == "onClick" && it.parameters.size == 1 && it.parameters[0].type == "Landroid/view/View;"
                }
                val clickInsns = onClick?.implementation?.instructions?.toList()
                if (onClick != null && clickInsns != null) {
                    val callIdx = clickInsns.indexOfFirst { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        insn.opcode == Opcode.INVOKE_VIRTUAL &&
                            ref is MethodReference &&
                            ref.definingClass == msgObjType &&
                            ref.name == isMusicMethodName &&
                            ref.parameterTypes.isEmpty() &&
                            ref.returnType == "Z"
                    }
                    if (callIdx >= 0 && callIdx + 1 < clickInsns.size && clickInsns[callIdx + 1].opcode == Opcode.MOVE_RESULT) {
                        val objReg = (clickInsns[callIdx] as FiveRegisterInstruction).registerC
                        val resReg = (clickInsns[callIdx + 1] as OneRegisterInstruction).registerA
                        if (objReg in 0..15 && resReg in 0..15 && objReg != resReg) {
                            onClick.addInstructions(
                                callIdx + 2,
                                """
                                if-nez v$resReg, :vg_voice_click_skip
                                invoke-static {}, $HOOKS_CLASS->isVoiceInFullPlayer()Z
                                move-result v$resReg
                                if-eqz v$resReg, :vg_voice_click_skip
                                invoke-virtual {v$objReg}, $msgObjType->$isVoiceMethodName()Z
                                move-result v$resReg
                                :vg_voice_click_skip
                                nop
                                """.trimIndent(),
                            )
                        }
                    }
                }

                // 20b. Hook AudioPlayerAlert so it does not auto-dismiss or skip UI updates for voice messages
                mutableClassDefBy(audioAlertType!!).methods.forEach { method ->
                    val insns = method.implementation?.instructions?.toList() ?: return@forEach
                    val targets = mutableListOf<Triple<Int, Int, Int>>() // (insertIdx, objReg, resReg)
                    for (i in 0 until insns.size - 1) {
                        val ref = (insns[i] as? ReferenceInstruction)?.reference
                        if (insns[i].opcode == Opcode.INVOKE_VIRTUAL &&
                            ref is MethodReference &&
                            ref.definingClass == msgObjType &&
                            ref.name == isMusicMethodName &&
                            ref.parameterTypes.isEmpty() &&
                            ref.returnType == "Z" &&
                            insns[i + 1].opcode == Opcode.MOVE_RESULT
                        ) {
                            val objReg = (insns[i] as FiveRegisterInstruction).registerC
                            val resReg = (insns[i + 1] as OneRegisterInstruction).registerA
                            if (resReg in 0..15) {
                                targets.add(Triple(i + 2, objReg, resReg))
                            }
                        }
                    }
                    for ((insertIdx, objReg, resReg) in targets.asReversed()) {
                        val lbl = ":vg_voice_alert_$insertIdx"
                        if (objReg in 0..15 && objReg != resReg) {
                            method.addInstructions(
                                insertIdx,
                                """
                                if-nez v$resReg, $lbl
                                invoke-static {}, $HOOKS_CLASS->isVoiceInFullPlayer()Z
                                move-result v$resReg
                                if-eqz v$resReg, $lbl
                                invoke-virtual {v$objReg}, $msgObjType->$isVoiceMethodName()Z
                                move-result v$resReg
                                $lbl
                                nop
                                """.trimIndent(),
                            )
                        } else {
                            method.addInstructions(
                                insertIdx,
                                """
                                if-nez v$resReg, $lbl
                                invoke-static {}, $HOOKS_CLASS->isVoiceInFullPlayer()Z
                                move-result v$resReg
                                $lbl
                                nop
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }
        }

        // 21. Media: Faster downloads 512 KB x 8 (FileLoadOperation.updateParams)
        var fileLoadOpType: String? = null
        var updateParamsMethodName: String? = null
        classDefForEach { cls ->
            if (fileLoadOpType != null) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                if (method.parameters.isNotEmpty() || method.returnType != "V") return@firstOrNull false
                val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                var has128k = false
                var has512k = false
                var has2000m = false
                for (insn in insns) {
                    if (insn is WideLiteralInstruction) {
                        when (insn.wideLiteral) {
                            0x20000L -> has128k = true
                            0x80000L -> has512k = true
                            0x7d000000L -> has2000m = true
                        }
                    }
                }
                has128k && has512k && has2000m
            }
            if (m != null) {
                fileLoadOpType = cls.type
                updateParamsMethodName = m.name
            }
        }
        if (fileLoadOpType != null && updateParamsMethodName != null) {
            val updMethod = mutableClassDefBy(fileLoadOpType!!).methods.firstOrNull {
                it.name == updateParamsMethodName && it.parameters.isEmpty() && it.returnType == "V"
            }
            val insns = updMethod?.implementation?.instructions?.toList()
            if (updMethod != null && insns != null) {
                val idx512k = insns.indexOfFirst { it is WideLiteralInstruction && it.wideLiteral == 0x80000L }
                if (idx512k > 2) {
                    for (i in (idx512k - 1) downTo maxOf(1, idx512k - 10)) {
                        if (insns[i].opcode == Opcode.IF_EQZ && insns[i - 1].opcode == Opcode.IGET_BOOLEAN) {
                            val reg = (insns[i] as OneRegisterInstruction).registerA
                            if (reg in 0..15) {
                                updMethod.addInstructions(
                                    i,
                                    """
                                    if-nez v$reg, :vg_fast_dl_skip
                                    invoke-static {}, $HOOKS_CLASS->isFasterDownloads()Z
                                    move-result v$reg
                                    :vg_fast_dl_skip
                                    nop
                                    """.trimIndent(),
                                )
                            }
                            break
                        }
                    }
                }
            }
        }


        // 22. Chats: Disable double-tap reactions (ChatActivity delegate canPerformDoubleTap & didPressDoubleTap)
        var mediaDataCtrlType: String? = null
        var getDoubleTapMethodName: String? = null
        classDefForEach { cls ->
            if (mediaDataCtrlType != null) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                method.parameters.isEmpty() &&
                    method.returnType == "Ljava/lang/String;" &&
                    method.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "reaction_on_double_tap"
                    } == true
            }
            if (m != null) {
                mediaDataCtrlType = cls.type
                getDoubleTapMethodName = m.name
            }
        }
        if (mediaDataCtrlType != null && getDoubleTapMethodName != null) {
            var dtDelegateType: String? = null
            var canDtMethodName: String? = null
            var doDtMethodName: String? = null
            classDefForEach { cls ->
                if (dtDelegateType != null) return@classDefForEach
                val canM = cls.methods.firstOrNull { method ->
                    method.parameters.size == 1 &&
                        method.parameters[0].type == "Landroid/view/View;" &&
                        method.returnType == "Z" &&
                        method.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference
                            ref is MethodReference &&
                                ref.definingClass == mediaDataCtrlType &&
                                ref.name == getDoubleTapMethodName &&
                                ref.parameterTypes.isEmpty()
                        } == true
                } ?: return@classDefForEach
                val doM = cls.methods.firstOrNull { method ->
                    method.parameters.size == 3 &&
                        method.parameters[0].type == "Landroid/view/View;" &&
                        method.parameters[1].type == "F" &&
                        method.parameters[2].type == "F" &&
                        method.returnType == "V" &&
                        method.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference
                            ref is MethodReference &&
                                ref.definingClass == mediaDataCtrlType &&
                                ref.name == getDoubleTapMethodName &&
                                ref.parameterTypes.isEmpty()
                        } == true
                } ?: return@classDefForEach
                dtDelegateType = cls.type
                canDtMethodName = canM.name
                doDtMethodName = doM.name
            }
            if (dtDelegateType != null && canDtMethodName != null && doDtMethodName != null) {
                val delCls = mutableClassDefBy(dtDelegateType!!)
                delCls.methods.firstOrNull {
                    it.name == canDtMethodName &&
                        it.parameters.size == 1 &&
                        it.parameters[0].type == "Landroid/view/View;" &&
                        it.returnType == "Z"
                }?.addInstructions(
                    0,
                    """
                    invoke-static {}, $HOOKS_CLASS->shouldDisableDoubleTapReaction()Z
                    move-result v0
                    if-eqz v0, :vg_allow_dt_w
                    const/4 v0, 0x0
                    return v0
                    :vg_allow_dt_w
                    nop
                    """.trimIndent(),
                )
                delCls.methods.firstOrNull {
                    it.name == doDtMethodName &&
                        it.parameters.size == 3 &&
                        it.parameters[0].type == "Landroid/view/View;" &&
                        it.parameters[1].type == "F" &&
                        it.parameters[2].type == "F" &&
                        it.returnType == "V"
                }?.addInstructions(
                    0,
                    """
                    invoke-static {}, $HOOKS_CLASS->shouldDisableDoubleTapReaction()Z
                    move-result v0
                    if-eqz v0, :vg_allow_dt_u
                    return-void
                    :vg_allow_dt_u
                    nop
                    """.trimIndent(),
                )
            }
        }

        // 23. Media: Disable auto-next voice message (MediaController.cleanupPlayer(Z, Z, Z, Z)V -> clear byVoiceEnd p3)
        val mediaCtrlDef = classDefByOrNull("Lorg/telegram/messenger/MediaController;")
        if (mediaCtrlDef != null) {
            val cleanupMethod = mutableClassDefBy(mediaCtrlDef).methods.firstOrNull { method ->
                method.parameters.size == 4 &&
                    method.parameters[0].type == "Z" &&
                    method.parameters[1].type == "Z" &&
                    method.parameters[2].type == "Z" &&
                    method.parameters[3].type == "Z" &&
                    method.returnType == "V" &&
                    method.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference &&
                            ref.definingClass == "Ljava/util/ArrayList;" &&
                            ref.name == "indexOf"
                    } == true
            }
            cleanupMethod?.addInstructions(
                0,
                """
                if-eqz p3, :vg_keep_voice_next
                invoke-static {}, $HOOKS_CLASS->shouldDisableAutoNextVoice()Z
                move-result v0
                if-eqz v0, :vg_keep_voice_next
                const/4 v0, 0x0
                move/from16 p3, v0
                :vg_keep_voice_next
                nop
                """.trimIndent(),
            )
        }

        // 25. Privacy: Clean URL trackers & UTM parameters before opening links (Browser.openUrl)
        var browserType: String? = null
        var openUrlMethodName: String? = null
        var openUrlParamCount = 0
        classDefForEach { cls ->
            if (browserType != null) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                method.parameters.size >= 4 &&
                    method.parameters[0].type == "Landroid/content/Context;" &&
                    method.parameters[1].type == "Landroid/net/Uri;" &&
                    method.returnType == "V" &&
                    method.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "android.support.customtabs.extra.SESSION"
                    } == true
            }
            if (m != null) {
                browserType = cls.type
                openUrlMethodName = m.name
                openUrlParamCount = m.parameters.size
            }
        }
        if (browserType != null && openUrlMethodName != null) {
            mutableClassDefBy(browserType!!).methods.firstOrNull {
                it.name == openUrlMethodName &&
                    it.parameters.size == openUrlParamCount &&
                    it.parameters[0].type == "Landroid/content/Context;" &&
                    it.parameters[1].type == "Landroid/net/Uri;" &&
                    it.returnType == "V"
            }?.addInstructions(
                0,
                """
                invoke-static/range {p1 .. p1}, $HOOKS_CLASS->cleanUrlTrackers(Landroid/net/Uri;)Landroid/net/Uri;
                move-result-object v0
                move-object/from16 p1, v0
                invoke-static/range {p1 .. p1}, $HOOKS_CLASS->shouldOpenUrlExternally(Landroid/net/Uri;)Z
                move-result v0
                if-eqz v0, :vg_keep_inapp_browser
                const/4 v0, 0x0
                move/from16 p2, v0
                :vg_keep_inapp_browser
                nop
                """.trimIndent(),
            )
        }

        // 26. Chats: Hide pinned messages in groups & channels (ChatActivity.updatePinnedMessageView)
        var chatActivityPinnedType: String? = null
        var updatePinnedMethodName: String? = null
        var currentChatFieldName: String? = null
        classDefForEach { cls ->
            if (chatActivityPinnedType != null) return@classDefForEach
            val hasEncField = cls.fields.any { it.type == "Lorg/telegram/tgnet/TLRPC${'$'}EncryptedChat;" }
            val hasChatField = cls.fields.any { it.type == "Lorg/telegram/tgnet/TLRPC${'$'}Chat;" }
            if (!hasEncField || !hasChatField) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                if (method.parameters.size != 2 ||
                    method.parameters[0].type != "I" ||
                    method.parameters[1].type != "Z" ||
                    method.returnType != "V"
                ) return@firstOrNull false
                val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                if (insns.size < 500) return@firstOrNull false
                var foundEnc = false
                var foundChatFld: String? = null
                for (insn in insns) {
                    val ref = (insn as? ReferenceInstruction)?.reference
                    if (ref is FieldReference && ref.definingClass == cls.type) {
                        if (ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}EncryptedChat;") foundEnc = true
                        if (ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}Chat;" && foundChatFld == null) {
                            foundChatFld = ref.name
                        }
                    }
                }
                if (foundEnc && foundChatFld != null) {
                    currentChatFieldName = foundChatFld
                    true
                } else {
                    false
                }
            }
            if (m != null) {
                chatActivityPinnedType = cls.type
                updatePinnedMethodName = m.name
            }
        }
        if (chatActivityPinnedType != null && updatePinnedMethodName != null && currentChatFieldName != null) {
            val updatePinnedM = mutableClassDefBy(chatActivityPinnedType!!).methods.firstOrNull {
                it.name == updatePinnedMethodName &&
                    it.parameters.size == 2 &&
                    it.parameters[0].type == "I" &&
                    it.parameters[1].type == "Z" &&
                    it.returnType == "V"
            }
            if (updatePinnedM != null) {
                val upInsns = updatePinnedM.implementation?.instructions?.toList()
                var pinNullIdx = -1
                var regMsgObj = -1
                var regScratch = -1
                var regMarkupFlag = -1
                var regPinId = -1
                if (upInsns != null) {
                    // Anchor right after `const-string vXX, "telegram_call"` (all paths converge here),
                    // directly before `if-eqz v<msgObj>, :cond` -> `iget-object v<scratch>, v<msgObj>, ...:TLRPC$Message;`.
                    for (idx in 1 until upInsns.size - 2) {
                        val strRef = (upInsns[idx] as? ReferenceInstruction)?.reference as? StringReference
                        if (strRef != null && strRef.string == "telegram_call") {
                            val nextIf = upInsns[idx + 1]
                            val nextGet = upInsns[idx + 2]
                            if (nextIf.opcode == Opcode.IF_EQZ && nextGet.opcode == Opcode.IGET_OBJECT) {
                                val getRef = (nextGet as? ReferenceInstruction)?.reference as? FieldReference
                                if (getRef != null && getRef.type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;") {
                                    val ifReg = (nextIf as? OneRegisterInstruction)?.registerA ?: -1
                                    val objReg = (nextGet as? TwoRegisterInstruction)?.registerB ?: -1
                                    val scratchReg = (nextGet as? TwoRegisterInstruction)?.registerA ?: -1
                                    if (ifReg >= 0 && ifReg == objReg && scratchReg >= 0 && scratchReg < 16 && scratchReg != objReg) {
                                        pinNullIdx = idx + 1
                                        regMsgObj = objReg
                                        regScratch = scratchReg
                                        if (upInsns[idx - 1].opcode == Opcode.CONST_4) {
                                            val flagReg = (upInsns[idx - 1] as? OneRegisterInstruction)?.registerA ?: -1
                                            if (flagReg >= 0 && flagReg != regMsgObj && flagReg != regScratch) {
                                                regMarkupFlag = flagReg
                                            }
                                        }
                                        break
                                    }
                                }
                            }
                        }
                    }
                    if (pinNullIdx >= 0 && regMsgObj >= 0) {
                        for (idx in 5 until pinNullIdx) {
                            val ref = (upInsns[idx] as? ReferenceInstruction)?.reference as? FieldReference
                            if (ref != null &&
                                ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Message;" &&
                                ref.name == "reply_markup"
                            ) {
                                if (upInsns[idx - 3].opcode == Opcode.IF_EQZ &&
                                    (upInsns[idx - 3] as? OneRegisterInstruction)?.registerA == regMsgObj &&
                                    upInsns[idx - 5].opcode == Opcode.MOVE
                                ) {
                                    val candPinId = (upInsns[idx - 5] as? OneRegisterInstruction)?.registerA ?: -1
                                    if (candPinId >= 0 && candPinId != regMsgObj && candPinId != regScratch && candPinId != regMarkupFlag) {
                                        regPinId = candPinId
                                    }
                                }
                                break
                            }
                        }
                    }
                }
                if (pinNullIdx >= 0 && regMsgObj >= 0 && regScratch >= 0) {
                    val clearPinIdInsn = if (regPinId >= 0) "const v$regPinId, 0x0" else "nop"
                    val clearFlagInsn = if (regMarkupFlag >= 0) "const v$regMarkupFlag, 0x0" else "nop"
                    updatePinnedM.addInstructions(
                        pinNullIdx,
                        """
                        if-eqz v$regMsgObj, :vg_keep_pinned
                        move-object/from16 v$regScratch, p0
                        invoke-static {v$regScratch}, $INPUT_TOOLS_CLASS->shouldHidePinnedForChat(Ljava/lang/Object;)Z
                        move-result v$regScratch
                        if-eqz v$regScratch, :vg_keep_pinned
                        const v$regMsgObj, 0x0
                        $clearPinIdInsn
                        $clearFlagInsn
                        :vg_keep_pinned
                        nop
                        """.trimIndent(),
                    )
                } else {
                    updatePinnedM.addInstructions(
                        0,
                        """
                        move-object/from16 v1, p0
                        invoke-static {v1}, $INPUT_TOOLS_CLASS->shouldHidePinnedForChat(Ljava/lang/Object;)Z
                        move-result v0
                        if-eqz v0, :vg_keep_pinned
                        return-void
                        :vg_keep_pinned
                        nop
                        """.trimIndent(),
                    )
                }
            }
        }

        // 27. Chats: Hide keyboard on chat scroll (ChatActivity chatListView OnScrollListener.onScrollStateChanged)
        if (chatActivityPinnedType != null) {
            var scrollListenerType: String? = null
            var scrollStateMethodName: String? = null
            classDefForEach { cls ->
                if (scrollListenerType != null) return@classDefForEach
                val hasChatRef = cls.fields.any { it.type == chatActivityPinnedType }
                if (!hasChatRef) return@classDefForEach
                val m = cls.methods.firstOrNull { method ->
                    method.parameters.size == 2 &&
                        method.parameters[0].type == "Landroidx/recyclerview/widget/RecyclerView;" &&
                        method.parameters[1].type == "I" &&
                        method.returnType == "V" &&
                        method.implementation?.instructions?.any { insn ->
                            (insn as? WideLiteralInstruction)?.wideLiteral == 0x200L
                        } == true
                }
                if (m != null) {
                    scrollListenerType = cls.type
                    scrollStateMethodName = m.name
                }
            }
            if (scrollListenerType != null && scrollStateMethodName != null) {
                mutableClassDefBy(scrollListenerType!!).methods.firstOrNull {
                    it.name == scrollStateMethodName &&
                        it.parameters.size == 2 &&
                        it.parameters[0].type == "Landroidx/recyclerview/widget/RecyclerView;" &&
                        it.parameters[1].type == "I" &&
                        it.returnType == "V"
                }?.addInstructions(
                    0,
                    """
                    invoke-static {p1, p2}, $HOOKS_CLASS->onChatListScrollStateChanged(Landroid/view/View;I)V
                    """.trimIndent(),
                )
            }
        }

        // 28. Privacy: Confirm before call (VoIPHelper.startCall)
        var voipHelperType: String? = null
        var voipStartCallMethod: String? = null
        var voipParam5Type: String? = null
        classDefForEach { cls ->
            if (voipHelperType != null) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                method.parameters.size == 6 &&
                    method.parameters[0].type == "Lorg/telegram/tgnet/TLRPC${'$'}User;" &&
                    method.parameters[1].type == "Z" &&
                    method.parameters[2].type == "Z" &&
                    method.parameters[3].type == "Landroid/app/Activity;" &&
                    method.parameters[4].type == "Lorg/telegram/tgnet/TLRPC${'$'}UserFull;" &&
                    method.parameters[5].type.startsWith("L") &&
                    method.returnType == "V" &&
                    method.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is FieldReference &&
                            ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}UserFull;" &&
                            ref.name == "phone_calls_private"
                    } == true
            }
            if (m != null) {
                voipHelperType = cls.type
                voipStartCallMethod = m.name
                voipParam5Type = m.parameters[5].type
            }
        }
        if (voipHelperType != null && voipStartCallMethod != null && voipParam5Type != null) {
            val voipJavaClass = voipHelperType!!.removePrefix("L").removeSuffix(";").replace('/', '.')
            mutableClassDefBy(voipHelperType!!).methods.firstOrNull {
                it.name == voipStartCallMethod &&
                    it.parameters.size == 6 &&
                    it.parameters[0].type == "Lorg/telegram/tgnet/TLRPC${'$'}User;" &&
                    it.parameters[1].type == "Z" &&
                    it.parameters[2].type == "Z" &&
                    it.parameters[3].type == "Landroid/app/Activity;" &&
                    it.parameters[4].type == "Lorg/telegram/tgnet/TLRPC${'$'}UserFull;" &&
                    it.parameters[5].type == voipParam5Type &&
                    it.returnType == "V"
            }?.addInstructions(
                0,
                """
                const-string v0, "$voipJavaClass"
                const-string v1, "$voipStartCallMethod"
                invoke-static {v0, v1}, $HOOKS_CLASS->registerVoIPStartCall(Ljava/lang/String;Ljava/lang/String;)V
                invoke-static/range {p0 .. p5}, $HOOKS_CLASS->interceptCallForConfirmation(Ljava/lang/Object;ZZLandroid/app/Activity;Ljava/lang/Object;Ljava/lang/Object;)Z
                move-result v0
                if-eqz v0, :vg_allow_call
                return-void
                :vg_allow_call
                nop
                """.trimIndent(),
            )
        }

        // 29. Media: Photo HD default (SharedConfig.photoHighQualityDefault -> 2560px + higher JPEG quality)
        var sharedConfigHdType: String? = null
        var sharedConfigLoadMethod: String? = null
        var photoHdFieldName: String? = null
        classDefForEach { cls ->
            if (sharedConfigHdType != null) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                method.parameters.isEmpty() &&
                    method.returnType == "V" &&
                    method.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "photoHighQualityDefault"
                    } == true
            }
            if (m != null) {
                sharedConfigHdType = cls.type
                sharedConfigLoadMethod = m.name
            }
        }
        if (sharedConfigHdType != null && sharedConfigLoadMethod != null) {
            val loadM = mutableClassDefBy(sharedConfigHdType!!).methods.firstOrNull {
                it.name == sharedConfigLoadMethod && it.parameters.isEmpty() && it.returnType == "V"
            }
            val insns = loadM?.implementation?.instructions?.toList()
            if (loadM != null && insns != null) {
                val strIdx = insns.indexOfFirst { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "photoHighQualityDefault"
                }
                if (strIdx >= 0) {
                    for (i in (strIdx + 1) until minOf(insns.size, strIdx + 8)) {
                        if (insns[i].opcode == Opcode.SPUT_BOOLEAN) {
                            val ref = (insns[i] as ReferenceInstruction).reference as? FieldReference
                            val reg = (insns[i] as OneRegisterInstruction).registerA
                            if (ref != null && ref.definingClass == sharedConfigHdType && reg in 0..15) {
                                photoHdFieldName = ref.name
                                loadM.addInstructions(
                                    i,
                                    """
                                    if-nez v$reg, :vg_keep_hd_photo
                                    invoke-static {}, $HOOKS_CLASS->isPhotoHdDefault()Z
                                    move-result v$reg
                                    :vg_keep_hd_photo
                                    nop
                                    """.trimIndent(),
                                )
                            }
                            break
                        }
                    }
                }
            }
            if (photoHdFieldName != null) {
                val scJavaClass = sharedConfigHdType!!.removePrefix("L").removeSuffix(";").replace('/', '.')
                mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                    it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
                }?.addInstructions(
                    0,
                    """
                    const-string v0, "$scJavaClass"
                    const-string v1, "$photoHdFieldName"
                    invoke-static {v0, v1}, $HOOKS_CLASS->registerPhotoHdField(Ljava/lang/String;Ljava/lang/String;)V
                    """.trimIndent(),
                )
            }
        }

        // 30. Chats & Media: Always show "Add to folder" + Per-chat "Auto-download media" menu item in DialogsActivity
        var dialogsActType: String? = null
        var createMenuMethodName: String? = null
        var updateSelectedMethodName: String? = null
        var addSubItemMethodName: String? = null
        var hideActionModeMethodName: String? = null
        var menuClickListenerType: String? = null
        var menuClickMethodName: String? = null

        classDefForEach { cls ->
            if (dialogsActType != null) return@classDefForEach
            val createM = cls.methods.firstOrNull { method ->
                if (method.parameters.size != 1 || method.parameters[0].type != "Ljava/lang/String;" || method.returnType != "V") {
                    return@firstOrNull false
                }
                val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                var has6d = false
                var has6e = false
                var has6a = false
                for (insn in insns) {
                    if (insn is WideLiteralInstruction) {
                        when (insn.wideLiteral) {
                            0x6dL -> has6d = true
                            0x6eL -> has6e = true
                            0x6aL -> has6a = true
                        }
                    }
                }
                has6d && has6e && has6a
            } ?: return@classDefForEach
            dialogsActType = cls.type
            createMenuMethodName = createM.name
        }

        if (dialogsActType != null && createMenuMethodName != null) {
            val dCls = mutableClassDefBy(dialogsActType!!)
            val createM = dCls.methods.firstOrNull {
                it.name == createMenuMethodName && it.parameters.size == 1 && it.parameters[0].type == "Ljava/lang/String;" && it.returnType == "V"
            }
            val cInsns = createM?.implementation?.instructions?.toList()
            if (createM != null && cInsns != null) {
                val idx6a = cInsns.indexOfFirst { it is WideLiteralInstruction && it.wideLiteral == 0x6aL }
                if (idx6a >= 0) {
                    for (i in (idx6a + 1) until minOf(cInsns.size, idx6a + 8)) {
                        val ref = (cInsns[i] as? ReferenceInstruction)?.reference
                        if (ref is MethodReference && ref.parameterTypes == listOf("I", "I", "Ljava/lang/String;")) {
                            addSubItemMethodName = ref.name
                            val menuReg = (cInsns[i] as FiveRegisterInstruction).registerC
                            if (menuReg in 0..15) {
                                // Insert right after the move-result-object + iput-object (i + 3)
                                val insertAt = minOf(cInsns.size - 1, i + 3)
                                createM.addInstructions(
                                    insertAt,
                                    """
                                    invoke-static {v$menuReg}, $HOOKS_CLASS->attachAutoDownloadMenuItem(Ljava/lang/Object;)V
                                    """.trimIndent(),
                                )
                            }
                            break
                        }
                    }
                }
            }

            // Find updateSelectedDialogs(Z)V (q5)
            val updM = dCls.methods.firstOrNull { method ->
                if (method.parameters.size != 1 || method.parameters[0].type != "Z" || method.returnType != "V") {
                    return@firstOrNull false
                }
                val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                insns.size > 400 && insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is MethodReference && ref.name == "getNotificationsSettings"
                }
            }
            if (updM != null) {
                updateSelectedMethodName = updM.name
                val uInsns = updM.implementation!!.instructions.toList()
                // 30a. Always show "Add to folder": bypass `if-ne v3, v1` right before ArrayList<DialogFilter> loop
                var folderIfNeIdx = -1
                var regA = -1
                var regB = -1
                for (i in 2 until (uInsns.size - 1)) {
                    if (uInsns[i].opcode == Opcode.IF_NE &&
                        uInsns[i - 1].opcode == Opcode.IGET &&
                        uInsns[i - 2].opcode == Opcode.IGET
                    ) {
                        // Confirm next ~15 instructions contain new-instance ArrayList
                        var hasArr = false
                        for (k in (i + 1) until minOf(uInsns.size, i + 12)) {
                            val r = (uInsns[k] as? ReferenceInstruction)?.reference
                            if (r is TypeReference && r.type == "Ljava/util/ArrayList;") {
                                hasArr = true
                                break
                            }
                        }
                        if (hasArr) {
                            val twoReg = uInsns[i] as TwoRegisterInstruction
                            if (twoReg.registerA in 0..15 && twoReg.registerB in 0..15) {
                                folderIfNeIdx = i
                                regA = twoReg.registerA
                                regB = twoReg.registerB
                                break
                            }
                        }
                    }
                }
                if (folderIfNeIdx >= 0) {
                    updM.addInstructions(
                        folderIfNeIdx,
                        """
                        invoke-static {}, $HOOKS_CLASS->shouldAlwaysShowAddToFolder()Z
                        move-result v15
                        if-eqz v15, :vg_keep_folder_tab
                        move v$regA, v$regB
                        :vg_keep_folder_tab
                        nop
                        """.trimIndent(),
                    )
                }

                // 30b. Update "Auto-download media" menu item text on selection change (right after selectedDialogs iget-object)
                val uInsns2 = updM.implementation!!.instructions.toList()
                val selIdx = uInsns2.indexOfFirst { insn ->
                    insn.opcode == Opcode.IGET_OBJECT &&
                        ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let {
                            it.definingClass == dialogsActType && it.type == "Ljava/util/ArrayList;"
                        } == true
                }
                if (selIdx >= 0) {
                    val selReg = (uInsns2[selIdx] as TwoRegisterInstruction).registerA
                    if (selReg in 0..15) {
                        updM.addInstructions(
                            selIdx + 1,
                            """
                            invoke-static {v$selReg}, $HOOKS_CLASS->updateAutoDownloadMenuLabel(Ljava/util/ArrayList;)V
                            """.trimIndent(),
                        )
                    }
                }
            }

            // 30c. Handle click on 0x77 in DialogsActivity ActionBarMenuOnItemClick (wk2.b(I)V)
            classDefForEach { cls ->
                if (menuClickListenerType != null) return@classDefForEach
                val m = cls.methods.firstOrNull { method ->
                    if (method.parameters.size != 1 || method.parameters[0].type != "I" || method.returnType != "V") {
                        return@firstOrNull false
                    }
                    val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                    var has6d = false
                    var has6e = false
                    var hasDialogs = false
                    for (insn in insns) {
                        if (insn is WideLiteralInstruction) {
                            if (insn.wideLiteral == 0x6dL) has6d = true
                            if (insn.wideLiteral == 0x6eL) has6e = true
                        }
                        val ref = (insn as? ReferenceInstruction)?.reference
                        if (ref is MethodReference && ref.definingClass == dialogsActType) hasDialogs = true
                    }
                    has6d && has6e && hasDialogs
                }
                if (m != null) {
                    menuClickListenerType = cls.type
                    menuClickMethodName = m.name
                }
            }

            if (menuClickListenerType != null && menuClickMethodName != null) {
                val clickM = mutableClassDefBy(menuClickListenerType!!).methods.firstOrNull {
                    it.name == menuClickMethodName && it.parameters.size == 1 && it.parameters[0].type == "I" && it.returnType == "V"
                }
                val wInsns = clickM?.implementation?.instructions?.toList()
                if (clickM != null && wInsns != null) {
                    val idx6d = wInsns.indexOfFirst { it is WideLiteralInstruction && it.wideLiteral == 0x6dL }
                    if (idx6d >= 0 && idx6d + 4 < wInsns.size) {
                        // Extract DialogsActivity.hideActionMode(Z)V (clears selectedDialogs ArrayList and hides actionBar ActionMode)
                        val hideM = dCls.methods.firstOrNull { method ->
                            if (method.parameters.size != 1 || method.parameters[0].type != "Z" || method.returnType != "V") {
                                return@firstOrNull false
                            }
                            val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                            var hasActionBar = false
                            var hasClear = false
                            for (insn in insns.take(25)) {
                                val ref = (insn as? ReferenceInstruction)?.reference
                                if (ref is FieldReference && ref.name == "actionBar") hasActionBar = true
                                if (ref is MethodReference && ref.definingClass == "Ljava/util/ArrayList;" && ref.name == "clear") hasClear = true
                            }
                            hasActionBar && hasClear
                        }
                        if (hideM != null) {
                            hideActionModeMethodName = hideM.name
                        }
                        val ifNe = wInsns[idx6d + 1] as? TwoRegisterInstruction
                        val idReg = ifNe?.registerA ?: -1
                        // Find straight-line entry of DialogsActivity case:
                        // check-cast v14, Lgf3; followed immediately by iget-object v1, v14, Lgf3;->K2:Ljava/util/ArrayList;
                        var insertAt = -1
                        var dialogsReg = -1
                        var listReg = -1
                        var tmpReg = -1
                        for (k in 0 until (wInsns.size - 2)) {
                            if (wInsns[k].opcode == Opcode.CHECK_CAST &&
                                ((wInsns[k] as? ReferenceInstruction)?.reference as? TypeReference)?.type == dialogsActType &&
                                wInsns[k + 1].opcode == Opcode.IGET_OBJECT
                            ) {
                                val fld = (wInsns[k + 1] as? ReferenceInstruction)?.reference as? FieldReference
                                if (fld != null && fld.definingClass == dialogsActType && fld.type == "Ljava/util/ArrayList;") {
                                    val ccReg = (wInsns[k] as OneRegisterInstruction).registerA
                                    val igetInsn = wInsns[k + 1] as TwoRegisterInstruction
                                    val nextConst = wInsns[k + 2] as? OneRegisterInstruction
                                    if (ccReg == igetInsn.registerB && ccReg in 0..15 && igetInsn.registerA in 0..15 && nextConst != null && nextConst.registerA in 0..15) {
                                        insertAt = k + 2
                                        dialogsReg = ccReg
                                        listReg = igetInsn.registerA
                                        tmpReg = nextConst.registerA
                                        break
                                    }
                                }
                            }
                        }
                        if (insertAt > 0 && idReg in 0..15 && tmpReg in 0..15 && tmpReg != idReg && tmpReg != dialogsReg && tmpReg != listReg) {
                            clickM.addInstructions(
                                insertAt,
                                """
                                const/16 v$tmpReg, 0x77
                                if-ne v$idReg, v$tmpReg, :vg_not_autodl_menu
                                invoke-static {v$dialogsReg, v$listReg}, $HOOKS_CLASS->onToggleAutoDownloadWhitelist(Ljava/lang/Object;Ljava/util/ArrayList;)V
                                return-void
                                :vg_not_autodl_menu
                                nop
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }

            if (addSubItemMethodName != null) {
                val hideM = hideActionModeMethodName ?: ""
                mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                    it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
                }?.addInstructions(
                    0,
                    """
                    const-string v0, "$addSubItemMethodName"
                    const-string v1, "$hideM"
                    invoke-static {v0, v1}, $HOOKS_CLASS->registerDialogsMenuApi(Ljava/lang/String;Ljava/lang/String;)V
                    """.trimIndent(),
                )
            }
        }

        // 31. Media: Per-chat auto-download whitelist override (DownloadController.canDownloadMedia)
        var downloadCtrlType: String? = null
        var canDlMsgObjMethod: String? = null
        var canDlMsgObjParamType: String? = null
        var msgObjMessageField: String? = null
        var canDlMessageMethod: String? = null
        classDefForEach { cls ->
            if (downloadCtrlType != null) return@classDefForEach
            val hasMobilePreset = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "mobilePreset"
                } == true
            }
            if (!hasMobilePreset) return@classDefForEach
            val mMsg = cls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;" &&
                    m.returnType == "I" &&
                    (m.implementation?.instructions?.count() ?: 0) > 100
            } ?: return@classDefForEach
            val mObj = cls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type.startsWith("L") &&
                    m.parameters[0].type != "Lorg/telegram/tgnet/TLRPC${'$'}Message;" &&
                    m.returnType == "I" &&
                    (m.implementation?.instructions?.count() ?: 0) > 100 &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is FieldReference && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;"
                    } == true
            } ?: return@classDefForEach
            val fldRef = mObj.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference
                if (ref is FieldReference && ref.definingClass == mObj.parameters[0].type && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;") {
                    ref.name
                } else {
                    null
                }
            } ?: return@classDefForEach

            downloadCtrlType = cls.type
            canDlMessageMethod = mMsg.name
            canDlMsgObjMethod = mObj.name
            canDlMsgObjParamType = mObj.parameters[0].type
            msgObjMessageField = fldRef
        }
        if (downloadCtrlType != null && canDlMessageMethod != null && canDlMsgObjMethod != null && canDlMsgObjParamType != null && msgObjMessageField != null) {
            val dlCls = mutableClassDefBy(downloadCtrlType!!)
            dlCls.methods.firstOrNull {
                it.name == canDlMessageMethod &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;" &&
                    it.returnType == "I"
            }?.addInstructions(
                0,
                """
                invoke-static {p1}, $HOOKS_CLASS->shouldForceAutoDownloadMedia(Ljava/lang/Object;)Z
                move-result v0
                if-eqz v0, :vg_autodl_msg_skip
                const/4 v0, 0x1
                return v0
                :vg_autodl_msg_skip
                nop
                """.trimIndent(),
            )
            dlCls.methods.firstOrNull {
                it.name == canDlMsgObjMethod &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == canDlMsgObjParamType &&
                    it.returnType == "I"
            }?.addInstructions(
                0,
                """
                if-eqz p1, :vg_autodl_obj_skip
                iget-object v0, p1, $canDlMsgObjParamType->$msgObjMessageField:Lorg/telegram/tgnet/TLRPC${'$'}Message;
                invoke-static {v0}, $HOOKS_CLASS->shouldForceAutoDownloadMedia(Ljava/lang/Object;)Z
                move-result v0
                if-eqz v0, :vg_autodl_obj_skip
                const/4 v0, 0x1
                return v0
                :vg_autodl_obj_skip
                nop
                """.trimIndent(),
            )
        }


        // 32. Chats: Cyclic folder switching (wrap first <-> last folder tab on horizontal swipe)
        if (dialogsActType != null) {
            var contentViewType: String? = null
            var prepareMethodName: String? = null
            classDefForEach { cls ->
                if (contentViewType != null) return@classDefForEach
                val hasDialogsField = cls.fields.any { it.type == dialogsActType }
                if (!hasDialogsField) return@classDefForEach
                val prepM = cls.methods.firstOrNull { method ->
                    if (method.parameters.size != 2 ||
                        method.parameters[0].type != "Landroid/view/MotionEvent;" ||
                        method.parameters[1].type != "Z" ||
                        method.returnType != "Z"
                    ) {
                        return@firstOrNull false
                    }
                    val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                    insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference &&
                            ref.definingClass == "Landroid/util/SparseIntArray;" &&
                            ref.name == "get" &&
                            ref.parameterTypes == listOf("I", "I")
                    }
                } ?: return@classDefForEach
                contentViewType = cls.type
                prepareMethodName = prepM.name
            }

            if (contentViewType != null && prepareMethodName != null) {
                val cvCls = mutableClassDefBy(contentViewType!!)
                val prepM = cvCls.methods.firstOrNull {
                    it.name == prepareMethodName &&
                        it.parameters.size == 2 &&
                        it.parameters[0].type == "Landroid/view/MotionEvent;" &&
                        it.parameters[1].type == "Z" &&
                        it.returnType == "Z"
                }
                val pInsns = prepM?.implementation?.instructions?.toList()
                if (prepM != null && pInsns != null) {
                    val getIdx = pInsns.indexOfFirst { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference &&
                            ref.definingClass == "Landroid/util/SparseIntArray;" &&
                            ref.name == "get" &&
                            ref.parameterTypes == listOf("I", "I")
                    }
                    if (getIdx > 0) {
                        val fi = pInsns[getIdx] as FiveRegisterInstruction
                        val arrReg = fi.registerC
                        val posReg = fi.registerD
                        if (arrReg in 0..15 && posReg in 0..15) {
                            prepM.addInstructions(
                                getIdx,
                                """
                                invoke-static {v$arrReg, v$posReg}, $HOOKS_CLASS->resolveNextFolderTabPos(Landroid/util/SparseIntArray;I)I
                                move-result v$posReg
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }

            // Also prevent MainTabsActivity bottom-tab ViewPager from stealing horizontal folder swipe at first/last tab
            val dClsForSwipe = mutableClassDefBy(dialogsActType!!)
            val allowParentSwipeM = dClsForSwipe.methods.firstOrNull { method ->
                if (method.parameters.size != 2 ||
                    method.parameters[0].type != "Landroid/view/MotionEvent;" ||
                    method.parameters[1].type != "Z" ||
                    method.returnType != "Z"
                ) {
                    return@firstOrNull false
                }
                val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                var hasFirst = false
                var hasLast = false
                for (insn in insns) {
                    val ref = (insn as? ReferenceInstruction)?.reference
                    if (ref is MethodReference) {
                        if (ref.name == "getFirstTabId") hasFirst = true
                        if (ref.name == "getLastTabId") hasLast = true
                    }
                }
                hasFirst && hasLast
            }
            val apsInsns = allowParentSwipeM?.implementation?.instructions?.toList()
            if (allowParentSwipeM != null && apsInsns != null) {
                val tabsCountIdx = apsInsns.indexOfFirst { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is MethodReference && ref.name == "getTabsCount"
                }
                if (tabsCountIdx > 0) {
                    val ifLtIdx = (tabsCountIdx + 1 until minOf(tabsCountIdx + 6, apsInsns.size)).firstOrNull { k ->
                        apsInsns[k].opcode == Opcode.IF_LT
                    }
                    if (ifLtIdx != null) {
                        allowParentSwipeM.addInstructions(
                            ifLtIdx + 1,
                            """
                            invoke-static {}, $HOOKS_CLASS->isCyclicFoldersEnabled()Z
                            move-result v3
                            if-eqz v3, :vg_cf_parent_keep
                            const/4 v3, 0x0
                            return v3
                            :vg_cf_parent_keep
                            nop
                            """.trimIndent(),
                        )
                    }
                }
            }
        }


        // 36. Media: Default Video Quality selector (VideoPlayer.j0 / Quality)
        var vqPlayerType: String? = null
        var vqQualityType: String? = null
        var vqPrepareName: String? = null
        classDefForEach { cls ->
            if (vqPlayerType != null) return@classDefForEach
            val hasGetQualities = cls.methods.any { m ->
                m.parameters.size == 5 &&
                    m.parameters[0].type == "I" &&
                    m.parameters[1].type == "Lorg/telegram/tgnet/TLRPC\$Document;" &&
                    m.parameters[2].type == "Ljava/util/ArrayList;" &&
                    m.parameters[3].type == "I" &&
                    m.parameters[4].type == "Z" &&
                    m.returnType == "Ljava/util/ArrayList;"
            }
            if (!hasGetQualities) return@classDefForEach
            val prepM = cls.methods.firstOrNull { m ->
                m.parameters.size == 2 &&
                    m.parameters[0].type == "Ljava/util/ArrayList;" &&
                    m.parameters[1].type.startsWith("L") &&
                    !m.parameters[1].type.startsWith("Ljava/") &&
                    !m.parameters[1].type.startsWith("Landroid/") &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is StringReference && ref.string == "hls"
                    } == true
            }
            if (prepM != null) {
                vqPlayerType = cls.type
                vqQualityType = prepM.parameters[1].type
                vqPrepareName = prepM.name
            }
        }
        if (vqPlayerType != null && vqQualityType != null && vqPrepareName != null) {
            val qDef = classDefByOrNull(vqQualityType!!)
            val qOrig = qDef?.fields?.firstOrNull { it.type == "Z" }?.name ?: ""
            val qInts = qDef?.fields?.filter { it.type == "I" }?.map { it.name } ?: emptyList()
            val qW = qInts.getOrNull(0) ?: ""
            val qH = qInts.getOrNull(1) ?: ""
            val packedVq = "$qOrig|$qW|$qH"

            mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                """
                const-string v0, "$packedVq"
                invoke-static {v0}, $HOOKS_CLASS->registerVideoQualityBridge(Ljava/lang/String;)V
                """.trimIndent(),
            )

            mutableClassDefBy(vqPlayerType!!).methods.firstOrNull {
                it.name == vqPrepareName &&
                    it.parameters.size == 2 &&
                    it.parameters[0].type == "Ljava/util/ArrayList;" &&
                    it.parameters[1].type == vqQualityType &&
                    it.returnType == "V"
            }?.addInstructions(
                0,
                """
                invoke-static {p1, p2}, $HOOKS_CLASS->resolveDefaultVideoQuality(Ljava/util/ArrayList;Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object p2
                check-cast p2, $vqQualityType
                """.trimIndent(),
            )
        }

        // Fix dark/invisible checkmark inside PhotoViewer's dark #1C1C1C video quality popup menu
        val pvDef = classDefByOrNull("Lorg/telegram/ui/PhotoViewer;")
        if (pvDef != null) {
            val mPv = mutableClassDefBy(pvDef)
            for (m in mPv.methods) {
                val insns = m.implementation?.instructions?.toList() ?: continue
                val hasRateStr = insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is StringReference && ref.string == "/s)"
                }
                if (!hasRateStr) continue
                for (k in insns.indices) {
                    val ref = (insns[k] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (ref.name == "setChecked" && ref.parameterTypes == listOf("Z") && ref.returnType == "V") {
                        var hasWhiteColor = false
                        for (j in k + 1 until minOf(k + 5, insns.size)) {
                            val lit = (insns[j] as? com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction)?.narrowLiteral
                            if (lit == -0x50506) {
                                hasWhiteColor = true
                                break
                            }
                        }
                        if (hasWhiteColor) {
                            val itemReg = (insns[k] as? FiveRegisterInstruction)?.registerC ?: -1
                            if (itemReg in 0..15) {
                                m.addInstructions(
                                    k + 1,
                                    "invoke-static {v$itemReg}, $HOOKS_CLASS->fixQualityMenuCheckColor(Landroid/view/View;)V",
                                )
                            }
                            break
                        }
                    }
                }
                break
            }
        }

        // 35. Appearance: Show copyable Peer ID badge in ProfileActivity
        val peerProfileDef = classDefByOrNull("Lorg/telegram/ui/ProfileActivity;")
        if (peerProfileDef != null) {
            val mPeerProfile = mutableClassDefBy(peerProfileDef)
            val createViewM = mPeerProfile.methods.firstOrNull {
                it.name == "createView" &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "Landroid/content/Context;" &&
                    it.returnType == "Landroid/view/View;"
            }
            val cvInsns = createViewM?.implementation?.instructions?.toList()
            if (createViewM != null && cvInsns != null) {
                for (k in cvInsns.size - 1 downTo 1) {
                    if (cvInsns[k].opcode == Opcode.RETURN_OBJECT && cvInsns[k - 1].opcode == Opcode.IGET_OBJECT) {
                        val fRef = (cvInsns[k - 1] as? ReferenceInstruction)?.reference as? FieldReference
                        if (fRef != null && fRef.name == "fragmentView" && fRef.type == "Landroid/view/View;") {
                            val retReg = (cvInsns[k] as OneRegisterInstruction).registerA
                            val fragReg = (cvInsns[k - 1] as TwoRegisterInstruction).registerB
                            if (retReg in 0..15 && fragReg in 0..15) {
                                createViewM.addInstructions(
                                    k,
                                    "invoke-static {v$fragReg, v$retReg}, $HOOKS_CLASS->attachProfilePeerIdBadge(Ljava/lang/Object;Landroid/view/View;)V",
                                )
                            }
                        }
                    }
                }
            }
        }

        // 36. Telemetry hooks: Push transport (FCM vs native NotificationsService), KeepAliveJob wakeups, Passkey diagnostics
        val pushCtrlDef = classDefByOrNull("Lorg/telegram/messenger/PushListenerController;")
        if (pushCtrlDef != null) {
            val mPushCtrl = mutableClassDefBy(pushCtrlDef)
            mPushCtrl.methods.firstOrNull {
                it.name == "sendRegistrationToServer" &&
                    it.parameters.size == 2 &&
                    it.parameters[0].type == "I" &&
                    it.parameters[1].type == "Ljava/lang/String;" &&
                    it.returnType == "V"
            }?.addInstructions(
                0,
                "invoke-static {p0, p1}, $HOOKS_CLASS->onPushRegistration(ILjava/lang/String;)V",
            )
            mPushCtrl.methods.firstOrNull {
                it.name == "processRemoteMessage" &&
                    it.parameters.size == 3 &&
                    it.parameters[0].type == "I" &&
                    it.parameters[1].type == "Ljava/lang/String;" &&
                    it.parameters[2].type == "J" &&
                    it.returnType == "V"
            }?.addInstructions(
                0,
                "invoke-static {p0, p2, p3}, $HOOKS_CLASS->onPushReceived(IJ)V",
            )
        }

        val notifSvcDef = classDefByOrNull("Lorg/telegram/messenger/NotificationsService;")
        if (notifSvcDef != null) {
            val mNotifSvc = mutableClassDefBy(notifSvcDef)
            mNotifSvc.methods.firstOrNull {
                it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                "invoke-static {}, $HOOKS_CLASS->onNativeNotificationsServiceCreate()V",
            )
            mNotifSvc.methods.firstOrNull {
                it.name == "onDestroy" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                "invoke-static {}, $HOOKS_CLASS->onNativeNotificationsServiceDestroy()V",
            )
        }

        val keepAliveDef = classDefByOrNull("Lorg/telegram/messenger/KeepAliveJob;")
        if (keepAliveDef != null) {
            val mKeepAlive = mutableClassDefBy(keepAliveDef)
            mKeepAlive.methods.firstOrNull {
                it.name == "onHandleWork" &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "Landroid/content/Intent;" &&
                    it.returnType == "V"
            }?.addInstructions(
                0,
                "invoke-static {}, $HOOKS_CLASS->onKeepAliveWakeup()V",
            )
        }


        // =========================================================================
        // Stage 2 (0.1.0-test33): Extended Ad, Promo & Noise Cleanup (100% R8-resilient)
        // =========================================================================

        // 1 & 2. Promo banners / sponsored proxy channel + Similar channels recommendations (MessagesController)
        val mcCleanupType = findControllerType("getMessagesController")
        if (mcCleanupType != null) {
            val mMc = mutableClassDefBy(mcCleanupType)

            // 1. hide_promo_banners: checkPromoInfo(Z)V referencing TL_help_getPromoData
            mMc.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "Z" &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type ==
                            "Lorg/telegram/tgnet/TLRPC\$TL_help_getPromoData;"
                    } == true
            }?.addInstructions(
                0,
                """
                    invoke-static {}, $HOOKS_CLASS->isHidePromoBannersEnabled()Z
                    move-result v0
                    if-eqz v0, :vg_promo_ok
                    return-void
                    :vg_promo_ok
                """.trimIndent(),
            )

            // 2. hide_similar_channels: getChannelRecommendations(J)L...; referencing TL_channels_getChannelRecommendations
            mMc.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "J" &&
                    m.returnType.startsWith("L") &&
                    m.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type ==
                            "Lorg/telegram/tgnet/TLRPC\$TL_channels_getChannelRecommendations;"
                    } == true
            }?.addInstructions(
                0,
                """
                    invoke-static {}, $HOOKS_CLASS->isHideSimilarChannelsEnabled()Z
                    move-result v0
                    if-eqz v0, :vg_sim_ok
                    const/4 v0, 0x0
                    return-object v0
                    :vg_sim_ok
                """.trimIndent(),
            )
        }

        // 3. hide_popular_apps: unique class referencing TL_bots$getPopularAppBots with ()V loader
        var popularAppsType: String? = null
        var popularAppsMethod: String? = null
        classDefForEach { cls ->
            if (popularAppsType != null) return@classDefForEach
            if (cls.type.startsWith("Lorg/telegram/tgnet/")) return@classDefForEach
            val m = cls.methods.firstOrNull { m ->
                m.parameters.isEmpty() &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type ==
                            "Lorg/telegram/tgnet/tl/TL_bots\$getPopularAppBots;"
                    } == true
            }
            if (m != null) {
                popularAppsType = cls.type
                popularAppsMethod = m.name
            }
        }
        if (popularAppsType != null && popularAppsMethod != null) {
            mutableClassDefBy(popularAppsType!!).methods.firstOrNull {
                it.name == popularAppsMethod && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                """
                    invoke-static {}, $HOOKS_CLASS->isHidePopularAppsEnabled()Z
                    move-result v0
                    if-eqz v0, :vg_pop_ok
                    return-void
                    :vg_pop_ok
                """.trimIndent(),
            )
        }

        // 4. hide_search_ads: unique class outside tgnet referencing TL_contacts_getSponsoredPeers
        var searchAdsType: String? = null
        var searchAdsMethod: String? = null
        classDefForEach { cls ->
            if (searchAdsType != null) return@classDefForEach
            if (cls.type.startsWith("Lorg/telegram/tgnet/")) return@classDefForEach
            val m = cls.methods.firstOrNull { m ->
                m.implementation?.instructions?.any { insn ->
                    insn.opcode == Opcode.NEW_INSTANCE &&
                        ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type ==
                            "Lorg/telegram/tgnet/TLRPC\$TL_contacts_getSponsoredPeers;"
                } == true
            }
            if (m != null) {
                searchAdsType = cls.type
                searchAdsMethod = m.name
            }
        }
        if (searchAdsType != null && searchAdsMethod != null) {
            mutableClassDefBy(searchAdsType!!).methods.firstOrNull {
                it.name == searchAdsMethod && it.implementation != null
            }?.let { m ->
                val insns = m.implementation!!.instructions.toList()
                val newIdx = insns.indexOfFirst { insn ->
                    insn.opcode == Opcode.NEW_INSTANCE &&
                        ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type ==
                            "Lorg/telegram/tgnet/TLRPC\$TL_contacts_getSponsoredPeers;"
                }
                if (newIdx >= 0) {
                    val sendIdx = (newIdx + 1 until minOf(insns.size, newIdx + 30)).firstOrNull { i ->
                        val ref = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null &&
                            ref.definingClass == "Lorg/telegram/tgnet/ConnectionsManager;" &&
                            ref.name == "sendRequest" &&
                            ref.parameterTypes.size == 2 &&
                            ref.returnType == "I"
                    }
                    if (sendIdx != null) {
                        val inv = insns[sendIdx] as? FiveRegisterInstruction
                        if (inv != null) {
                            val rMgr = inv.registerC
                            val rReq = inv.registerD
                            val rDel = inv.registerE
                            m.replaceInstruction(
                                sendIdx,
                                "invoke-static {v$rMgr, v$rReq, v$rDel}, $HOOKS_CLASS->sendSearchAdsRequest(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)I",
                            )
                        }
                    }
                }
            }
        }

        // 5. hide_greeting_sticker: unique LinearLayout subclass with setSticker(TLRPC$Document)V
        var greetingViewType: String? = null
        classDefForEach { cls ->
            if (greetingViewType != null) return@classDefForEach
            if (cls.superclass != "Landroid/widget/LinearLayout;") return@classDefForEach
            val hasSetSticker = cls.methods.any { m ->
                m.name == "setSticker" &&
                    m.parameters.size == 1 &&
                    m.parameters[0].type == "Lorg/telegram/tgnet/TLRPC\$Document;" &&
                    m.returnType == "V"
            }
            if (hasSetSticker) {
                greetingViewType = cls.type
            }
        }
        if (greetingViewType != null) {
            mutableClassDefBy(greetingViewType!!).methods.firstOrNull {
                it.name == "onMeasure" &&
                    it.parameters.size == 2 &&
                    it.parameters[0].type == "I" &&
                    it.parameters[1].type == "I" &&
                    it.returnType == "V"
            }?.addInstructions(
                0,
                """
                    invoke-static {}, $HOOKS_CLASS->isHideGreetingStickerEnabled()Z
                    move-result v0
                    if-eqz v0, :vg_greet_ok
                    const/16 v0, 0x8
                    invoke-virtual {p0, v0}, Landroid/view/View;->setVisibility(I)V
                    const/4 v0, 0x0
                    invoke-virtual {p0, v0, v0}, $greetingViewType->setMeasuredDimension(II)V
                    return-void
                    :vg_greet_ok
                """.trimIndent(),
            )
        }

        // 6. hide_contacts_nag: DialogsActivity.onFragmentCreate()Z reading "askAboutContacts"
        val baseFragForNag = findBaseFragmentType()
        var dialogsNagType: String? = null
        classDefForEach { cls ->
            if (dialogsNagType != null) return@classDefForEach
            if (baseFragForNag != null && cls.superclass != baseFragForNag) return@classDefForEach
            val hasAsk = cls.methods.any { m ->
                m.name == "onFragmentCreate" &&
                    m.parameters.isEmpty() &&
                    m.returnType == "Z" &&
                    m.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "askAboutContacts"
                    } == true
            }
            if (hasAsk) dialogsNagType = cls.type
        }
        if (dialogsNagType != null) {
            mutableClassDefBy(dialogsNagType!!).methods.firstOrNull {
                it.name == "onFragmentCreate" && it.parameters.isEmpty() && it.returnType == "Z"
            }?.let { m ->
                val insns = m.implementation!!.instructions.toList()
                val strIdx = insns.indexOfFirst { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "askAboutContacts"
                }
                if (strIdx >= 0) {
                    val moveIdx = (strIdx + 1 until minOf(insns.size, strIdx + 8)).firstOrNull { i ->
                        insns[i].opcode == Opcode.MOVE_RESULT
                    }
                    if (moveIdx != null) {
                        val reg = (insns[moveIdx] as OneRegisterInstruction).registerA
                        m.addInstructions(
                            moveIdx + 1,
                            """
                                invoke-static {v$reg}, $HOOKS_CLASS->filterAskAboutContacts(Z)Z
                                move-result v$reg
                            """.trimIndent(),
                        )
                    }
                }
            }
        }

        // 7. hide_drawer_promo (Part B - ContactsActivity "needPhonebook" / Invite Friends)
        val contactsActDef = classDefByOrNull("Lorg/telegram/ui/ContactsActivity;")
        if (contactsActDef != null) {
            mutableClassDefBy(contactsActDef).methods.firstOrNull {
                it.name == "onFragmentCreate" && it.parameters.isEmpty() && it.returnType == "Z"
            }?.let { m ->
                val insns = m.implementation!!.instructions.toList()
                val strIdx = insns.indexOfFirst { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "needPhonebook"
                }
                if (strIdx >= 0) {
                    val moveIdx = (strIdx + 1 until minOf(insns.size, strIdx + 8)).firstOrNull { i ->
                        insns[i].opcode == Opcode.MOVE_RESULT
                    }
                    if (moveIdx != null) {
                        val reg = (insns[moveIdx] as OneRegisterInstruction).registerA
                        m.addInstructions(
                            moveIdx + 1,
                            """
                                invoke-static {v$reg}, $HOOKS_CLASS->filterNeedPhonebook(Z)Z
                                move-result v$reg
                            """.trimIndent(),
                        )
                    }
                }
            }
        }

        // Send confirmation hook (Stickers, GIFs, Voice messages, Video notes)
        // Structural R8-resilient resolution via BaseController.getSendMessagesHelper() -> sendMessage(SendMessageParams)
        run {
            val sendHelperType = findControllerType("getSendMessagesHelper")
            val sendHelperDef = classDefByOrNull(sendHelperType)
            var sendMethodName: String? = null
            var sendParamType: String? = null
            var docFieldName: String? = null
            var mediaFieldName: String? = null
            if (sendHelperDef != null) {
                for (m in sendHelperDef.methods) {
                    if (m.returnType != "V" || m.parameters.size != 1) continue
                    val pType = m.parameters[0].type.toString()
                    if (!pType.startsWith("L") || pType.startsWith("Ljava/") || pType.startsWith("Landroid/")) continue
                    val pCls = classDefByOrNull(pType) ?: continue
                    val docF = pCls.fields.firstOrNull { it.type == "Lorg/telegram/tgnet/TLRPC\$TL_document;" }
                    val photoF = pCls.fields.firstOrNull { it.type == "Lorg/telegram/tgnet/TLRPC\$TL_photo;" }
                    val gameF = pCls.fields.firstOrNull { it.type == "Lorg/telegram/tgnet/TLRPC\$TL_game;" }
                    val mediaF = pCls.fields.firstOrNull { it.type == "Lorg/telegram/tgnet/TLRPC\$MessageMedia;" }
                    if (docF != null && photoF != null && gameF != null) {
                        sendMethodName = m.name
                        sendParamType = pType
                        docFieldName = docF.name
                        mediaFieldName = mediaF?.name ?: ""
                        break
                    }
                }
            }
            if (sendMethodName != null && sendParamType != null && docFieldName != null) {
                mutableClassDefBy(sendHelperType).methods.firstOrNull {
                    it.name == sendMethodName &&
                        it.parameters.size == 1 &&
                        it.parameters[0].type == sendParamType &&
                        it.returnType == "V"
                }?.addInstructions(
                    0,
                    """
                    move-object/from16 v0, p0
                    move-object/from16 v1, p1
                    const-string v2, "$sendMethodName"
                    const-string v3, "$docFieldName"
                    const-string v4, "$mediaFieldName"
                    invoke-static {v0, v1, v2, v3, v4}, $HOOKS_CLASS->interceptSendMessage(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z
                    move-result v0
                    if-eqz v0, :vortex_send_confirm_continue
                    return-void
                    :vortex_send_confirm_continue
                    """.trimIndent(),
                )
            }
        }



        // Passkey login error diagnostic hook (R8-resilient fingerprint on CredentialManager callback)
        var passkeyCbType: String? = null
        var passkeyErrMethod: String? = null
        classDefForEach { cls ->
            if (passkeyCbType != null) return@classDefForEach
            val hasAuthJson = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string ==
                        "androidx.credentials.BUNDLE_KEY_AUTHENTICATION_RESPONSE_JSON"
                } == true
            }
            if (!hasAuthJson) return@classDefForEach
            val errM = cls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "Ljava/lang/Object;" &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "CANCELLED"
                    } == true
            }
            if (errM != null) {
                passkeyCbType = cls.type
                passkeyErrMethod = errM.name
            }
        }
        if (passkeyCbType != null && passkeyErrMethod != null) {
            passkeyCbType?.let { mutableClassDefBy(it) }?.methods?.firstOrNull {
                it.name == passkeyErrMethod &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "Ljava/lang/Object;" &&
                    it.returnType == "V"
            }?.addInstructions(
                0,
                "invoke-static {p1}, $HOOKS_CLASS->onPasskeyError(Ljava/lang/Object;)V",
            )
        }

        // 40. Chats: Collapse long posts (text + media captions) with gradient fade & Show more / Collapse
        var chatMessageCellClassName = ""
        run {
            var ccDef: com.android.tools.smali.dexlib2.iface.ClassDef? = null
            classDefForEach { cls ->
                if (ccDef != null) return@classDefForEach
                val hasGetMsg = cls.methods.any { it.name == "getMessageObject" && it.parameters.isEmpty() }
                val hasGetCap = cls.methods.any { it.name == "getCaptionLayout" && it.parameters.isEmpty() }
                if (hasGetMsg && hasGetCap) ccDef = cls
            }
            val cellDef = ccDef ?: return@run
            chatMessageCellClassName = cellDef.type.removePrefix("L").removeSuffix(";").replace('/', '.')
            val msgObjType = cellDef.methods.firstOrNull {
                it.name == "getMessageObject" && it.parameters.isEmpty()
            }?.returnType ?: return@run
            val capBlocksType = cellDef.methods.firstOrNull {
                it.name == "getCaptionLayout" && it.parameters.isEmpty()
            }?.returnType ?: return@run

            val capDef = classDefByOrNull(capBlocksType) ?: return@run
            val capBlocksField = capDef.fields.firstOrNull { it.type == "Ljava/util/ArrayList;" }?.name ?: return@run

            // Find TextLayoutBlocks.getHeight()I (0-arg) and getHeight(TransitionParams)I (1-arg)
            val capHeight0 = capDef.methods.firstOrNull { m ->
                m.parameters.isEmpty() && m.returnType == "I" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        ref != null && ref.definingClass == capBlocksType && ref.name == capBlocksField
                    } == true
            }
            val capHeight1 = capDef.methods.firstOrNull { m ->
                m.parameters.size == 1 && m.parameters[0].type.startsWith("L") && m.returnType == "I" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        ref != null && ref.definingClass == capBlocksType && ref.name == capBlocksField
                    } == true
            } ?: return@run
            val transParamsType = capHeight1.parameters[0].type

            // Extract TextLayoutBlock type and padTop / padBottom / height fields structurally
            val cap1Insns = capHeight1.implementation?.instructions?.toList().orEmpty()
            val blockType = cap1Insns.firstNotNullOfOrNull { insn ->
                if (insn.opcode == Opcode.CHECK_CAST) {
                    ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type
                } else null
            } ?: return@run

            val blockIntGetsInC = cap1Insns.mapNotNull { insn ->
                if (insn.opcode == Opcode.IGET) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref != null && ref.definingClass == blockType && ref.type == "I") ref.name else null
                } else null
            }
            val blockPadTop = blockIntGetsInC.firstOrNull() ?: ""
            val blockPadBottom = blockIntGetsInC.lastOrNull() ?: ""

            val blockHeight = capHeight0?.implementation?.instructions?.mapNotNull { insn ->
                if (insn.opcode == Opcode.IGET) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref != null && ref.definingClass == blockType && ref.type == "I" &&
                        ref.name != blockPadTop && ref.name != blockPadBottom
                    ) ref.name else null
                } else null
            }?.lastOrNull() ?: ""

            val blockDef = classDefByOrNull(blockType)
            val blockLayoutField = blockDef?.fields?.firstOrNull { it.type == "Landroid/text/StaticLayout;" }?.name ?: ""
            val blockMsgField = blockDef?.fields?.firstOrNull { it.type == msgObjType }?.name ?: ""

            // Locate MessageObject.textHeight(TransitionParams)I (X5), getTextHeight()I (W5), isOutOwner()Z (P3)
            val msgDef = classDefByOrNull(msgObjType) ?: return@run
            val msgHeightMethod = msgDef.methods.firstOrNull { m ->
                m.parameters.size == 1 && m.parameters[0].type == transParamsType && m.returnType == "I" &&
                    m.implementation?.instructions?.any { insn ->
                        insn.opcode == Opcode.CHECK_CAST &&
                            ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type == blockType
                    } == true
            } ?: return@run

            val msgBlocksField = msgHeightMethod.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                if (insn.opcode == Opcode.IGET_OBJECT) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref != null && ref.definingClass == msgObjType && ref.type == "Ljava/util/ArrayList;") ref.name else null
                } else null
            } ?: return@run

            val msgIsOutOwnerName = msgDef.methods.firstOrNull { m ->
                m.parameters.isEmpty() && m.returnType == "Z" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        ref != null && ref.definingClass == "Lorg/telegram/tgnet/TLRPC\$MessageFwdHeader;" && ref.name == "saved_out"
                    } == true
            }?.name ?: ""

            // 1. Hook MessageObject.getTextHeight()I (W5) and textHeight(TransitionParams)I (X5) returns
            // IMPORTANT: Use replaceInstruction(idx) + addInstructions(idx + 1) so branch labels (:cond_49, :cond_35)
            // pointing at the return instruction stay attached to our invoke-static hook!
            val mutMsg = mutableClassDefBy(msgObjType)
            val msgHeight0Name = msgDef.methods.firstOrNull { m ->
                m.parameters.isEmpty() && m.returnType == "I" &&
                    m.implementation?.instructions?.any { insn ->
                        insn.opcode == Opcode.CHECK_CAST &&
                            ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type == blockType
                    } == true &&
                    cellDef.methods.any { cm ->
                        cm.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            ref != null && ref.definingClass == msgObjType && ref.name == m.name &&
                                ref.parameterTypes.isEmpty() && ref.returnType == "I"
                        } == true
                    }
            }?.name
            if (msgHeight0Name != null) {
                mutMsg.methods.firstOrNull {
                    it.name == msgHeight0Name && it.parameters.isEmpty() && it.returnType == "I"
                }?.let { m ->
                    val impl = m.implementation
                    val insns = impl?.instructions?.toList().orEmpty()
                    val paramStart = (impl?.registerCount ?: 1) - 1
                    val retIndices = insns.indices.filter { insns[it].opcode == Opcode.RETURN }.reversed()
                    for (idx in retIndices) {
                        val reg = (insns[idx] as OneRegisterInstruction).registerA
                        if (reg < paramStart && reg < 16) {
                            m.replaceInstruction(
                                idx,
                                "invoke-static {p0, v$reg}, $LONG_POSTS_CLASS->adjustMessageTextHeight(Ljava/lang/Object;I)I",
                            )
                            m.addInstructions(
                                idx + 1,
                                """
                                move-result v$reg
                                return v$reg
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }
            mutMsg.methods.firstOrNull {
                it.name == msgHeightMethod.name &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == transParamsType &&
                    it.returnType == "I"
            }?.let { m ->
                val impl = m.implementation
                val insns = impl?.instructions?.toList().orEmpty()
                val paramStart = (impl?.registerCount ?: 2) - 2
                val retIndices = insns.indices.filter { insns[it].opcode == Opcode.RETURN }.reversed()
                for (idx in retIndices) {
                    val reg = (insns[idx] as OneRegisterInstruction).registerA
                    if (reg < paramStart && reg < 16) {
                        m.replaceInstruction(
                            idx,
                            "invoke-static {p0, v$reg}, $LONG_POSTS_CLASS->adjustMessageTextHeight(Ljava/lang/Object;I)I",
                        )
                        m.addInstructions(
                            idx + 1,
                            """
                            move-result v$reg
                            return v$reg
                            """.trimIndent(),
                        )
                    }
                }
            }

            // 2. Hook TextLayoutBlocks.<init>, getHeight()I (b), and getHeight(TransitionParams)I (c)
            val mutCap = mutableClassDefBy(capBlocksType)
            mutCap.methods.firstOrNull {
                it.name == "<init>" &&
                    it.parameters.size >= 2 &&
                    it.parameters[0].type == msgObjType &&
                    it.returnType == "V"
            }?.let { ctor ->
                val insns = ctor.implementation?.instructions?.toList().orEmpty()
                val retIndices = insns.indices.filter { insns[it].opcode == Opcode.RETURN_VOID }.reversed()
                for (idx in retIndices) {
                    ctor.replaceInstruction(
                        idx,
                        "invoke-static/range {p0 .. p1}, $LONG_POSTS_CLASS->registerCaptionOwner(Ljava/lang/Object;Ljava/lang/Object;)V",
                    )
                    ctor.addInstructions(idx + 1, "return-void")
                }
            }
            if (capHeight0 != null) {
                mutCap.methods.firstOrNull {
                    it.name == capHeight0.name && it.parameters.isEmpty() && it.returnType == "I"
                }?.let { m ->
                    val insns = m.implementation?.instructions?.toList().orEmpty()
                    val retIndices = insns.indices.filter { insns[it].opcode == Opcode.RETURN }.reversed()
                    for (idx in retIndices) {
                        val reg = (insns[idx] as OneRegisterInstruction).registerA
                        m.replaceInstruction(
                            idx,
                            "invoke-static {p0, v$reg}, $LONG_POSTS_CLASS->adjustCaptionHeight(Ljava/lang/Object;I)I",
                        )
                        m.addInstructions(
                            idx + 1,
                            """
                            move-result v$reg
                            return v$reg
                            """.trimIndent(),
                        )
                    }
                }
            }
            mutCap.methods.firstOrNull {
                it.name == capHeight1.name &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == transParamsType &&
                    it.returnType == "I"
            }?.let { m ->
                val insns = m.implementation?.instructions?.toList().orEmpty()
                val retIndices = insns.indices.filter { insns[it].opcode == Opcode.RETURN }.reversed()
                for (idx in retIndices) {
                    val reg = (insns[idx] as OneRegisterInstruction).registerA
                    m.replaceInstruction(
                        idx,
                        "invoke-static {p0, v$reg}, $LONG_POSTS_CLASS->adjustCaptionHeight(Ljava/lang/Object;I)I",
                    )
                    m.addInstructions(
                        idx + 1,
                        """
                        move-result v$reg
                        return v$reg
                        """.trimIndent(),
                    )
                }
            }

            // 3. Hook ChatMessageCell.drawMessageText(Canvas)V (f1) and drawCaptionLayout (Q0)
            val mutCell = mutableClassDefBy(cellDef)
            val drawTextM = mutCell.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "Landroid/graphics/Canvas;" &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null && ref.definingClass == msgObjType && ref.name == msgHeightMethod.name &&
                            ref.parameterTypes.size == 1 && ref.parameterTypes[0] == transParamsType
                    } == true
            }
            if (drawTextM != null) {
                val insns = drawTextM.implementation?.instructions?.toList().orEmpty()
                val retIndices = insns.indices.filter { insns[it].opcode == Opcode.RETURN_VOID }.reversed()
                for (idx in retIndices) {
                    drawTextM.replaceInstruction(
                        idx,
                        "invoke-static/range {p0 .. p1}, $LONG_POSTS_CLASS->afterDrawMessageText(Ljava/lang/Object;Landroid/graphics/Canvas;)V",
                    )
                    drawTextM.addInstructions(idx + 1, "return-void")
                }
                drawTextM.addInstructions(
                    0,
                    "invoke-static/range {p0 .. p1}, $LONG_POSTS_CLASS->beforeDrawMessageText(Ljava/lang/Object;Landroid/graphics/Canvas;)V",
                )
            }

            val drawCapM = mutCell.methods.firstOrNull { m ->
                m.parameters.size == 5 &&
                    m.parameters[0].type == "Landroid/graphics/Canvas;" &&
                    m.parameters[1].type == capBlocksType &&
                    m.parameters[2].type == "Z" &&
                    m.parameters[3].type == "Z" &&
                    m.parameters[4].type == "F" &&
                    m.returnType == "V"
            }
            if (drawCapM != null) {
                val insns = drawCapM.implementation?.instructions?.toList().orEmpty()
                val capBlocksReadIdx = insns.indexOfFirst { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    ref != null && ref.definingClass == capBlocksType && ref.name == capBlocksField
                }
                val beforeInsertIdx = if (capBlocksReadIdx >= 0) capBlocksReadIdx + 1 else 0
                val retIndices = insns.indices.filter { insns[it].opcode == Opcode.RETURN_VOID }
                val lastRet = retIndices.lastOrNull()
                for (idx in retIndices.reversed()) {
                    val target = if (idx == lastRet) "afterDrawCaption" else "restoreCaptionClip"
                    drawCapM.replaceInstruction(
                        idx,
                        "invoke-static/range {p0 .. p5}, $LONG_POSTS_CLASS->$target(Ljava/lang/Object;Landroid/graphics/Canvas;Ljava/lang/Object;ZZF)V",
                    )
                    drawCapM.addInstructions(idx + 1, "return-void")
                }
                drawCapM.addInstructions(
                    beforeInsertIdx,
                    "invoke-static/range {p0 .. p5}, $LONG_POSTS_CLASS->beforeDrawCaption(Ljava/lang/Object;Landroid/graphics/Canvas;Ljava/lang/Object;ZZF)V",
                )
            }

            // 4. Resolve ChatMessageCell.lastScreenHeight and currentMessagesGroup (GroupedMessages) from onMeasure
            var lastScreenHField = ""
            var messagesGroupField = ""
            cellDef.methods.firstOrNull {
                it.name == "onMeasure" && it.parameters.size == 2 &&
                    it.parameters[0].type == "I" && it.parameters[1].type == "I"
            }?.implementation?.instructions?.toList()?.let { insns ->
                for (i in insns.indices) {
                    if (lastScreenHField.isEmpty()) {
                        val ref = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                        if (ref != null && ref.definingClass == "Landroid/graphics/Point;" && ref.name == "y") {
                            for (k in i - 1 downTo maxOf(0, i - 6)) {
                                if (insns[k].opcode == Opcode.IGET) {
                                    val fref = (insns[k] as? ReferenceInstruction)?.reference as? FieldReference
                                    if (fref != null && fref.definingClass == cellDef.type && fref.type == "I") {
                                        lastScreenHField = fref.name
                                        break
                                    }
                                }
                            }
                        }
                    }
                    if (messagesGroupField.isEmpty() &&
                        (insns[i].opcode == Opcode.INVOKE_VIRTUAL_RANGE || insns[i].opcode == Opcode.INVOKE_VIRTUAL)
                    ) {
                        val mref = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
                        if (mref != null && mref.definingClass == cellDef.type &&
                            mref.parameterTypes.size == 6 &&
                            mref.parameterTypes[0] == msgObjType &&
                            mref.parameterTypes[2] == "Z" && mref.parameterTypes[3] == "Z" &&
                            mref.parameterTypes[4] == "Z" && mref.parameterTypes[5] == "Z" &&
                            mref.returnType == "V"
                        ) {
                            val groupType = mref.parameterTypes[1]
                            for (k in i - 1 downTo maxOf(0, i - 14)) {
                                if (insns[k].opcode == Opcode.IGET_OBJECT) {
                                    val fref = (insns[k] as? ReferenceInstruction)?.reference as? FieldReference
                                    if (fref != null && fref.definingClass == cellDef.type && fref.type == groupType) {
                                        messagesGroupField = fref.name
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val packedLpBridge = listOf(
                msgBlocksField,
                capBlocksField,
                blockLayoutField,
                blockPadTop,
                blockPadBottom,
                blockHeight,
                blockMsgField,
                lastScreenHField,
                msgIsOutOwnerName,
                messagesGroupField,
            ).joinToString("|")

            // 5. Stage 4: Stickers size slider (50%-150%, step 5%) + Hide time on stickers
            var stickerSizeHooks = 0
            val setMessageContentM = mutCell.methods
                .filter { m ->
                    m.parameters.size == 6 &&
                        m.parameters[0].type == msgObjType &&
                        m.parameters[2].type == "Z" &&
                        m.parameters[3].type == "Z" &&
                        m.parameters[4].type == "Z" &&
                        m.parameters[5].type == "Z" &&
                        m.returnType == "V"
                }
                .maxByOrNull { it.implementation?.instructions?.count() ?: 0 }
            if (setMessageContentM != null) {
                val insns = setMessageContentM.implementation?.instructions?.toList().orEmpty()
                val scaleIndices = mutableListOf<Int>()
                for (i in insns.indices) {
                    val mref = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (mref.definingClass != cellDef.type || mref.name != "getParentWidth" || mref.returnType != "I") continue
                    var hasPointY = false
                    var hasMathMin = false
                    var hasHalfFloat = false
                    var mulIdx = -1
                    val limit = minOf(insns.size - 1, i + 24)
                    for (k in (i + 1)..limit) {
                        val ins = insns[k]
                        val fref = (ins as? ReferenceInstruction)?.reference as? FieldReference
                        if (fref != null && fref.definingClass == "Landroid/graphics/Point;" && fref.name == "y") {
                            hasPointY = true
                        }
                        val kmref = (ins as? ReferenceInstruction)?.reference as? MethodReference
                        if (hasPointY && kmref != null && kmref.definingClass == "Ljava/lang/Math;" && kmref.name == "min" && kmref.returnType == "I") {
                            hasMathMin = true
                        }
                        if (hasMathMin && ins.opcode == Opcode.CONST_HIGH16 && (ins as? NarrowLiteralInstruction)?.narrowLiteral == 0x3f000000) {
                            hasHalfFloat = true
                        }
                        if (hasHalfFloat && (ins.opcode == Opcode.MUL_FLOAT_2ADDR || ins.opcode == Opcode.MUL_FLOAT)) {
                            mulIdx = k
                        }
                        if (mulIdx >= 0 && k <= mulIdx + 3 && ins.opcode == Opcode.FLOAT_TO_INT) {
                            scaleIndices.add(k)
                            break
                        }
                    }
                }
                for (idx in scaleIndices.distinct().sortedDescending()) {
                    val reg = (insns[idx] as OneRegisterInstruction).registerA
                    setMessageContentM.addInstructions(
                        idx + 1,
                        """
                        invoke-static/range {v$reg .. v$reg}, $HOOKS_CLASS->scaleStickerSize(I)I
                        move-result v$reg
                        """.trimIndent(),
                    )
                    stickerSizeHooks++
                }
            }

            var stickerTimeStatus = "none"
            val drawTimeM = mutCell.methods.firstOrNull { m ->
                m.parameters.size == 7 &&
                    m.parameters[0].type == "Landroid/graphics/Canvas;" &&
                    m.parameters[1].type == "F" &&
                    m.parameters[2].type == "Z" &&
                    m.parameters[3].type == "F" &&
                    m.parameters[4].type == "Landroid/text/StaticLayout;" &&
                    m.parameters[5].type == "F" &&
                    m.parameters[6].type == "Z" &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "paintChatTimeBackground"
                    } == true
            }
            if (drawTimeM != null) {
                val dtInsns = drawTimeM.implementation?.instructions?.toList().orEmpty()
                val msgObjField = dtInsns.firstNotNullOfOrNull { insn ->
                    if (insn.opcode == Opcode.IGET_OBJECT) {
                        val fref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        if (fref != null && fref.definingClass == cellDef.type && fref.type == msgObjType) fref.name else null
                    } else null
                }
                val shouldDrawBgName = dtInsns.firstNotNullOfOrNull { insn ->
                    if (insn.opcode == Opcode.INVOKE_VIRTUAL || insn.opcode == Opcode.INVOKE_VIRTUAL_RANGE) {
                        val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        if (mref != null && mref.definingClass == cellDef.type && mref.parameterTypes.isEmpty() && mref.returnType == "Z") mref.name else null
                    } else null
                }
                val isStickerName = if (shouldDrawBgName != null) {
                    cellDef.methods.firstOrNull {
                        it.name == shouldDrawBgName && it.parameters.isEmpty() && it.returnType == "Z"
                    }?.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                        if (insn.opcode == Opcode.INVOKE_VIRTUAL || insn.opcode == Opcode.INVOKE_VIRTUAL_RANGE) {
                            val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            if (mref != null && mref.definingClass == msgObjType && mref.parameterTypes.isEmpty() && mref.returnType == "Z") mref.name else null
                        } else null
                    }
                } else null

                if (msgObjField != null && isStickerName != null) {
                    drawTimeM.addInstructions(
                        0,
                        """
                        invoke-static {}, $HOOKS_CLASS->isHideTimeOnStickersEnabled()Z
                        move-result v0
                        if-eqz v0, :vg_keep_sticker_time
                        move-object/from16 v0, p0
                        iget-object v0, v0, ${cellDef.type}->$msgObjField:$msgObjType
                        if-eqz v0, :vg_keep_sticker_time
                        invoke-virtual {v0}, $msgObjType->$isStickerName()Z
                        move-result v0
                        if-eqz v0, :vg_keep_sticker_time
                        return-void
                        :vg_keep_sticker_time
                        """.trimIndent(),
                    )
                    stickerTimeStatus = "${drawTimeM.name}/$msgObjField/$isStickerName"
                }
            }

            val stickersBridgeStatus = "size=$stickerSizeHooks,time=$stickerTimeStatus"

            // 40. Chats (QoL Pack #1): Plain text paste (EditTextCaption.onTextContextMenuItem)
            var pasteHookStatus = "miss"
            var editTextCaptionType: String? = null
            classDefForEach { cls ->
                if (editTextCaptionType != null) return@classDefForEach
                if (cls.superclass != "Lorg/telegram/ui/Components/EditTextBoldCursor;") return@classDefForEach
                val m = cls.methods.firstOrNull { method ->
                    method.name == "onTextContextMenuItem" &&
                        method.parameters.size == 1 &&
                        method.parameters[0].type == "I" &&
                        method.returnType == "Z"
                } ?: return@classDefForEach
                val insns = m.implementation?.instructions ?: return@classDefForEach
                val hasHtml = insns.any {
                    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "text/html"
                }
                val hasClip = insns.any {
                    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "clipboard"
                }
                if (hasHtml && hasClip) {
                    editTextCaptionType = cls.type
                }
            }
            if (editTextCaptionType != null) {
                val mPaste = mutableClassDefBy(editTextCaptionType!!).methods.firstOrNull {
                    it.name == "onTextContextMenuItem" &&
                        it.parameters.size == 1 &&
                        it.parameters[0].type == "I" &&
                        it.returnType == "Z"
                }
                if (mPaste != null) {
                    mPaste.addInstructions(
                        0,
                        """
                        invoke-static/range {p1 .. p1}, $INPUT_TOOLS_CLASS->remapTextContextMenuItem(I)I
                        move-result p1
                        """.trimIndent(),
                    )
                    pasteHookStatus = "ok"
                }
            }

            // 41. Chats (QoL Pack #1): Open links without confirmation (AlertsCreator.showOpenUrlAlert inner)
            var urlHookStatus = "miss"
            var openUrlClsType: String? = null
            var openUrlMethodName: String? = null
            classDefForEach { cls ->
                if (openUrlClsType != null) return@classDefForEach
                for (method in cls.methods) {
                    if ((method.accessFlags and AccessFlags.STATIC.value) == 0) continue
                    if (method.returnType != "V" || method.parameters.size != 10) continue
                    if (method.parameters[0].type != "Landroid/content/Context;" ||
                        method.parameters[1].type != "Ljava/lang/String;" ||
                        method.parameters[2].type != "Z" ||
                        method.parameters[3].type != "Z" ||
                        method.parameters[4].type != "Z" ||
                        method.parameters[5].type != "Z" ||
                        method.parameters[6].type != "J" ||
                        method.parameters[8].type != "Lorg/telegram/tgnet/TLRPC${'$'}WebPage;"
                    ) continue
                    val insns = method.implementation?.instructions ?: continue
                    val hasMailto = insns.any {
                        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "mailto"
                    }
                    val hasUriParse = insns.any {
                        val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null && ref.definingClass == "Landroid/net/Uri;" && ref.name == "parse"
                    }
                    if (hasMailto && hasUriParse) {
                        openUrlClsType = cls.type
                        openUrlMethodName = method.name
                        break
                    }
                }
            }
            if (openUrlClsType != null && openUrlMethodName != null) {
                val mUrl = mutableClassDefBy(openUrlClsType!!).methods.firstOrNull {
                    it.name == openUrlMethodName &&
                        it.parameters.size == 10 &&
                        it.returnType == "V"
                }
                if (mUrl != null) {
                    mUrl.addInstructions(
                        0,
                        """
                        invoke-static/range {p1 .. p1}, $INPUT_TOOLS_CLASS->shouldBypassOpenUrlConfirm(Ljava/lang/String;)Z
                        move-result v0
                        if-eqz v0, :vg_keep_url_ask
                        const/4 v0, 0x0
                        move/from16 p4, v0
                        :vg_keep_url_ask
                        """.trimIndent(),
                    )
                    urlHookStatus = "ok"
                }
            }

            // 42. Media (QoL Pack #1): Hide camera tile in attachment gallery (ChatAttachAlertPhotoLayout.<init>)
            var camTileHookStatus = "miss"
            val photoLayoutDef = classDefByOrNull("Lorg/telegram/ui/Components/ChatAttachAlertPhotoLayout;")
            if (photoLayoutDef != null) {
                val mPhotoLayout = mutableClassDefBy(photoLayoutDef)
                val ctor = mPhotoLayout.methods.firstOrNull {
                    it.name == "<init>" &&
                        it.parameters.size == 5 &&
                        it.parameters[1].type == "Landroid/content/Context;" &&
                        it.parameters[2].type == "Z" &&
                        it.parameters[3].type == "Z"
                }
                if (ctor != null) {
                    ctor.addInstructions(
                        0,
                        """
                        invoke-static {}, $INPUT_TOOLS_CLASS->shouldHideCameraTile()Z
                        move-result v0
                        if-eqz v0, :vg_keep_cam_tile
                        const/4 v0, 0x0
                        move/from16 p4, v0
                        :vg_keep_cam_tile
                        """.trimIndent(),
                    )
                    camTileHookStatus = "ok"
                }
            }

            // 43. Chats (QoL Pack #1): Back button return chain after jumping to pinned message, reply, or quote (ChatActivity)
            var pinBackHookStatus = "miss"
            var chatScrollMethodName = ""
            if (chatActivityPinnedType != null) {
                val mChatAct = mutableClassDefBy(chatActivityPinnedType!!)
                val scrollWrapperM = mChatAct.methods.firstOrNull {
                    it.parameters.size == 6 &&
                        it.parameters[0].type == "I" &&
                        it.parameters[1].type == "I" &&
                        it.parameters[2].type == "Z" &&
                        it.parameters[3].type == "I" &&
                        it.parameters[4].type == "Z" &&
                        it.parameters[5].type == "I" &&
                        it.returnType == "V"
                }
                val scrollMainM = mChatAct.methods.firstOrNull {
                    it.parameters.size == 9 &&
                        it.parameters[0].type == "I" &&
                        it.parameters[1].type == "I" &&
                        it.parameters[2].type == "Z" &&
                        it.parameters[3].type == "I" &&
                        it.parameters[4].type == "Z" &&
                        it.parameters[5].type == "I" &&
                        it.parameters[6].type == "Ljava/lang/Integer;" &&
                        it.parameters[7].type == "[B" &&
                        it.parameters[8].type == "Ljava/lang/Runnable;" &&
                        it.returnType == "V"
                }
                val backM = mChatAct.methods.firstOrNull {
                    it.name == "onBackPressed" &&
                        it.parameters.size == 1 &&
                        it.parameters[0].type == "Z" &&
                        it.returnType == "Z"
                }
                val hookScrollTarget = scrollMainM ?: scrollWrapperM
                if (hookScrollTarget != null && scrollWrapperM != null && backM != null) {
                    val backInsns = backM.implementation?.instructions?.toList()
                    var insertIdx = -1
                    var condReg = -1
                    if (backInsns != null && backInsns.size >= 8) {
                        var q3IfIdx = -1
                        for (k in backInsns.size - 2 downTo 1) {
                            if (backInsns[k].opcode == Opcode.IF_EQZ && backInsns[k + 1].opcode == Opcode.IGET_OBJECT) {
                                val fRef = (backInsns[k + 1] as? ReferenceInstruction)?.reference as? FieldReference
                                if (fRef != null && fRef.definingClass == chatActivityPinnedType) {
                                    q3IfIdx = k
                                    break
                                }
                            }
                        }
                        if (q3IfIdx > 1) {
                            val minK = maxOf(1, q3IfIdx - 12)
                            for (k in q3IfIdx - 1 downTo minK) {
                                if (backInsns[k].opcode == Opcode.IF_EQZ &&
                                    backInsns[k - 1].opcode == Opcode.IGET_BOOLEAN
                                ) {
                                    val r = (backInsns[k] as OneRegisterInstruction).registerA
                                    if (r < 16) {
                                        insertIdx = k
                                        condReg = r
                                        break
                                    }
                                }
                            }
                        }
                    }
                    if (insertIdx >= 0 && condReg >= 0) {
                        hookScrollTarget.addInstructions(
                            0,
                            """
                            invoke-static/range {p0 .. p2}, $INPUT_TOOLS_CLASS->onChatScrollToMessage(Ljava/lang/Object;II)V
                            """.trimIndent(),
                        )
                        backM.addInstructions(
                            insertIdx,
                            """
                            if-nez v$condReg, :vg_continue_back
                            invoke-static/range {p0 .. p1}, $INPUT_TOOLS_CLASS->handleChatBackPressed(Ljava/lang/Object;Z)Z
                            move-result v$condReg
                            if-eqz v$condReg, :vg_zero_and_continue
                            const/4 v$condReg, 0x0
                            return v$condReg
                            :vg_zero_and_continue
                            const/4 v$condReg, 0x0
                            :vg_continue_back
                            nop
                            """.trimIndent(),
                        )
                        chatScrollMethodName = scrollWrapperM.name
                        pinBackHookStatus = if (scrollMainM != null) "ok" else "ok_wrap"
                    }
                }
            }

            // 44. Appearance (QoL Pack #1): Full date & time on floating date badge while scrolling (ChatActionCell.setCustomDate)
            var floatDateHookStatus = "miss"
            var chatActionCellType: String? = null
            var setCustomDateName: String? = null
            var customDateFieldName: String? = null
            var customTextFieldName: String? = null
            var customSpannableFieldName: String? = null
            var updateFloatLayoutMethodName: String? = null
            classDefForEach { cls ->
                if (chatActionCellType != null) return@classDefForEach
                val hasGetCustomDate = cls.methods.any {
                    it.name == "getCustomDate" && it.parameters.isEmpty() && it.returnType == "I"
                }
                if (!hasGetCustomDate) return@classDefForEach
                val targetM = cls.methods.firstOrNull { m ->
                    if (m.parameters.size != 3 ||
                        m.parameters[0].type != "I" ||
                        m.parameters[1].type != "Z" ||
                        m.parameters[2].type != "Z" ||
                        m.returnType != "V"
                    ) return@firstOrNull false
                    val insns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
                    insns.any {
                        val ref = (it as? ReferenceInstruction)?.reference
                        ref is StringReference && ref.string == "MessageScheduledUntilOnline"
                    }
                }
                if (targetM != null) {
                    val insns = targetM.implementation?.instructions?.toList() ?: return@classDefForEach
                    var dFld: String? = null
                    var tFld: String? = null
                    var sFld: String? = null
                    var uMeth: String? = null
                    for (insn in insns) {
                        val ref = (insn as? ReferenceInstruction)?.reference
                        if (insn.opcode == Opcode.IPUT && ref is FieldReference &&
                            ref.definingClass == cls.type && ref.type == "I"
                        ) {
                            dFld = ref.name
                        } else if (insn.opcode == Opcode.IPUT_OBJECT && ref is FieldReference &&
                            ref.definingClass == cls.type
                        ) {
                            if (ref.type == "Ljava/lang/CharSequence;") tFld = ref.name
                            if (ref.type == "Landroid/text/SpannableStringBuilder;") sFld = ref.name
                        } else if (insn.opcode == Opcode.INVOKE_VIRTUAL && ref is MethodReference &&
                            ref.definingClass == cls.type &&
                            ref.parameterTypes.size == 1 &&
                            ref.parameterTypes[0] == "Z" &&
                            ref.returnType == "V"
                        ) {
                            uMeth = ref.name
                        }
                    }
                    if (dFld != null && tFld != null && sFld != null && uMeth != null) {
                        chatActionCellType = cls.type
                        setCustomDateName = targetM.name
                        customDateFieldName = dFld
                        customTextFieldName = tFld
                        customSpannableFieldName = sFld
                        updateFloatLayoutMethodName = uMeth
                    }
                }
            }
            if (chatActionCellType != null && setCustomDateName != null) {
                val mActCell = mutableClassDefBy(chatActionCellType!!)
                val mSetDate = mActCell.methods.firstOrNull {
                    it.name == setCustomDateName &&
                        it.parameters.size == 3 &&
                        it.parameters[0].type == "I" &&
                        it.parameters[1].type == "Z" &&
                        it.parameters[2].type == "Z" &&
                        it.returnType == "V"
                }
                if (mSetDate != null) {
                    mSetDate.addInstructions(
                        0,
                        """
                        if-nez p2, :vg_stock_float_date
                        invoke-static {p1}, $INPUT_TOOLS_CLASS->formatFloatingDateIfEnabled(I)Ljava/lang/String;
                        move-result-object v0
                        if-eqz v0, :vg_stock_float_date
                        iput p1, p0, $chatActionCellType->$customDateFieldName:I
                        iget-object v1, p0, $chatActionCellType->$customTextFieldName:Ljava/lang/CharSequence;
                        if-eqz v1, :vg_apply_float_date
                        invoke-static {v0, v1}, Landroid/text/TextUtils;->equals(Ljava/lang/CharSequence;Ljava/lang/CharSequence;)Z
                        move-result v1
                        if-eqz v1, :vg_apply_float_date
                        return-void
                        :vg_apply_float_date
                        iput-object v0, p0, $chatActionCellType->$customTextFieldName:Ljava/lang/CharSequence;
                        const/4 v1, 0x0
                        iput-object v1, p0, $chatActionCellType->$customSpannableFieldName:Landroid/text/SpannableStringBuilder;
                        invoke-virtual {p0, p3}, $chatActionCellType->$updateFloatLayoutMethodName(Z)V
                        return-void
                        :vg_stock_float_date
                        nop
                        """.trimIndent(),
                    )
                    floatDateHookStatus = "ok"
                }
            }

            val qolBridgeStatus = "paste=$pasteHookStatus,url=$urlHookStatus,cam=$camTileHookStatus,pinBack=$pinBackHookStatus,floatDate=$floatDateHookStatus"
            val pinnedBridgeExtra = "${updatePinnedMethodName ?: ""}|${currentChatFieldName ?: ""}|$chatMessageCellClassName"

            mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                """
                const-string v0, "$packedLpBridge"
                invoke-static {v0}, $LONG_POSTS_CLASS->registerBridge(Ljava/lang/String;)V
                const-string v0, "$stickersBridgeStatus"
                invoke-static {v0}, $HOOKS_CLASS->registerStickersBridge(Ljava/lang/String;)V
                const-string v0, "$qolBridgeStatus|$chatScrollMethodName|$pinnedBridgeExtra"
                invoke-static {v0}, $INPUT_TOOLS_CLASS->registerQolBridge(Ljava/lang/String;)V
                """.trimIndent(),
            )
        }

    }
}
