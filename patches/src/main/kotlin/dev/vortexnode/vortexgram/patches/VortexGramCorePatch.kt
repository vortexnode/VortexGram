package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import org.w3c.dom.Element

internal const val TARGET_PACKAGE = "org.telegram.messenger.web"
internal const val TARGET_VERSION = "13.5.0"
private const val HOOKS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramHooks;"
private const val LONG_POSTS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramLongPosts;"
private const val INPUT_TOOLS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramInputTools;"
private const val ICONS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramIcons;"
private const val SEARCH_FILTER_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramSearchFilter;"
private const val MANIFEST_ANDROID_NS = "http://schemas.android.com/apk/res/android"
private data class VgAdaptiveIconSlot(
    val aliasName: String,
    val xmlResName: String,
    val xmlApkPath: String,
    val bgBundledPng: String,
    val bgResName: String,
    val bgApkPath: String,
    val fgResName: String,
)

private data class VgNotifIconSlot(
    val bundledPng: String,
    val apkResPath: String,
)

private const val TG_NATIVE_FG_RES_NAME = "@mipmap/icon_foreground_sa"
private const val VG_DARK_FG_RES_NAME = "@drawable/ic_group_collapse_09"
private const val VG_DARK_FG_APK_PATH = "res/Ob_.png"

// 9 verified 0-ref MediaRouter XML slots + 9 0-ref PNG slots in Telegram 13.5.0 (zero resources.arsc edits)
private val VG_ADAPTIVE_ICON_SLOTS = listOf(
    VgAdaptiveIconSlot("org.telegram.messenger.VgIconRed",    "@drawable/mr_button_connected_dark",    "res/VRr.xml", "bg_red.png",    "@drawable/ic_group_collapse_00", "res/eV7.png", TG_NATIVE_FG_RES_NAME),
    VgAdaptiveIconSlot("org.telegram.messenger.VgIconGreen",  "@drawable/mr_button_connected_light",   "res/9jP.xml", "bg_green.png",  "@drawable/ic_group_collapse_01", "res/wB6.png", TG_NATIVE_FG_RES_NAME),
    VgAdaptiveIconSlot("org.telegram.messenger.VgIconYellow", "@drawable/mr_button_connecting_dark",   "res/vwk.xml", "bg_yellow.png", "@drawable/ic_group_collapse_02", "res/svM.png", TG_NATIVE_FG_RES_NAME),
    VgAdaptiveIconSlot("org.telegram.messenger.VgIconGray",   "@drawable/mr_button_connecting_light",  "res/kDf.xml", "bg_grey.png",   "@drawable/ic_group_collapse_03", "res/7OI.png", TG_NATIVE_FG_RES_NAME),
    VgAdaptiveIconSlot("org.telegram.messenger.VgIconPurple", "@drawable/mr_button_dark",              "res/u5X.xml", "bg_purple.png", "@drawable/ic_group_collapse_04", "res/3nG.png", TG_NATIVE_FG_RES_NAME),
    VgAdaptiveIconSlot("org.telegram.messenger.VgIconPink",   "@drawable/mr_button_dark_static",       "res/5NQ.xml", "bg_pink.png",   "@drawable/ic_group_collapse_05", "res/YMW.png", TG_NATIVE_FG_RES_NAME),
    VgAdaptiveIconSlot("org.telegram.messenger.VgIconOrange", "@drawable/mr_button_light",             "res/oDQ.xml", "bg_orange.png", "@drawable/ic_group_collapse_06", "res/PWC.png", TG_NATIVE_FG_RES_NAME),
    VgAdaptiveIconSlot("org.telegram.messenger.VgIconBlack",  "@drawable/mr_button_light_static",      "res/hBY.xml", "bg_black.png",  "@drawable/ic_group_collapse_07", "res/Tre.png", TG_NATIVE_FG_RES_NAME),
    VgAdaptiveIconSlot("org.telegram.messenger.VgIconWhite",  "@drawable/mr_cast_group_seekbar_track", "res/p7X.xml", "bg_white.png",  "@drawable/ic_group_collapse_08", "res/u-a.png", VG_DARK_FG_RES_NAME),
)

// 8 verified 0-ref PNG slots (ic_group_expand_00..07, 0x7f080245..0x7f08024c) for exact 72x72 Graph Messenger notification icons
private val VG_NOTIF_ICON_SLOTS = listOf(
    VgNotifIconSlot("notif_0.png", "res/Az6.png"),
    VgNotifIconSlot("notif_1.png", "res/7q3.png"),
    VgNotifIconSlot("notif_2.png", "res/eYT.png"),
    VgNotifIconSlot("notif_3.png", "res/lj3.png"),
    VgNotifIconSlot("notif_4.png", "res/SXo.png"),
    VgNotifIconSlot("notif_5.png", "res/FMd.png"),
    VgNotifIconSlot("notif_6.png", "res/TiU.png"),
    VgNotifIconSlot("notif_7.png", "res/rjd.png"),
)

private fun buildAdaptiveIconXml(bgResName: String, fgResName: String): String =
    """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="$bgResName" />
    <foreground android:drawable="$fgResName" />
</adaptive-icon>
"""
private const val SETTINGS_ACTIVITY = "dev.vortexnode.vortexgram.extension.VortexGramSettingsActivity"
private const val ABOUT_ACTIVITY = "dev.vortexnode.vortexgram.extension.VortexGramAboutActivity"
private const val LOCK_PLAYER_ACTIVITY = "dev.vortexnode.vortexgram.extension.VortexLockPlayerActivity"

internal val TELEGRAM_COMPAT = Compatibility(
    name = "Telegram Web",
    packageName = TARGET_PACKAGE,
    appIconColor = 0x26A5E4,
    targets = listOf(AppTarget(version = TARGET_VERSION)),
)

private val vortexGramResourcePatch = resourcePatch(
    description = "Core VortexGram foundation & One UI 8 settings:\n• Dedicated VortexGram Settings (20 locales, live search, JSON backup & restore)\n• Cleanup: hide ads, sponsored posts, stories, upsells, analytics & auto-updates\n• Appearance: Material You (Monet), AMOLED Black theme, exact counters, timestamps with seconds, full floating date, sticker sizing & hide sticker time\n• Chats: per-chat hide/show pinned (3-dots menu), back-button jump history, long-post folding, send confirmations, normal plain-text paste, open links without confirm & URL tracker stripping\n• Navigation & Privacy: hide phone number, show Peer ID & DC in profiles, cyclic folder swipe, call confirmation & hide keyboard on scroll\n• Built-in About updater, diagnostic logs & official signature spoof",
) {
    compatibleWith(TELEGRAM_COMPAT)

    execute {
        val metaText = "version=$VORTEXGRAM_BUILD_VERSION\n"

        get("assets/vortexgram_build_meta.properties").apply {
            parentFile?.mkdirs()
            writeText(metaText, Charsets.UTF_8)
        }

        // Install exact Graph Messenger adaptive icons + notification icons in verified 0-ref slots (zero resources.arsc edits)
        val cl = object {}.javaClass.classLoader
        fun readBundledIcon(name: String): ByteArray {
            val stream = cl.getResourceAsStream("vortexgram/icons/$name")
                ?: cl.getResourceAsStream("/vortexgram/icons/$name")
                ?: error("Missing bundled icon resource: vortexgram/icons/$name")
            return stream.use { it.readBytes() }
        }

        val darkFgDest = get(VG_DARK_FG_APK_PATH)
        if (darkFgDest.exists() && darkFgDest.isFile) {
            darkFgDest.writeBytes(readBundledIcon("fg_black.png"))
        }

        val installedSlots = mutableListOf<VgAdaptiveIconSlot>()
        for (slot in VG_ADAPTIVE_ICON_SLOTS) {
            val xmlDest = get(slot.xmlApkPath)
            val bgDest = get(slot.bgApkPath)
            if (!xmlDest.exists() || !xmlDest.isFile || !bgDest.exists() || !bgDest.isFile) continue
            bgDest.writeBytes(readBundledIcon(slot.bgBundledPng))
            xmlDest.writeText(buildAdaptiveIconXml(slot.bgResName, slot.fgResName), Charsets.UTF_8)
            installedSlots.add(slot)
        }

        for (nSlot in VG_NOTIF_ICON_SLOTS) {
            val dest = get(nSlot.apkResPath)
            if (dest.exists() && dest.isFile) {
                dest.writeBytes(readBundledIcon(nSlot.bundledPng))
            }
        }

        document("AndroidManifest.xml").use { doc ->
            val appNode = doc.getElementsByTagName("application").item(0) as? Element
                ?: error("AndroidManifest.xml: missing <application> element")

            fun getAttr(el: Element, localName: String): String {
                val ns = el.getAttributeNS(MANIFEST_ANDROID_NS, localName)
                if (!ns.isNullOrEmpty()) return ns
                return el.getAttribute("android:$localName")
            }

            fun setAttr(el: Element, localName: String, value: String) {
                try { el.removeAttributeNS(MANIFEST_ANDROID_NS, localName) } catch (_: Throwable) {}
                try { el.removeAttribute("android:$localName") } catch (_: Throwable) {}
                el.setAttributeNS(MANIFEST_ANDROID_NS, "android:$localName", value)
            }

            fun ensureActivity(className: String) {
                val existing = appNode.getElementsByTagName("activity")
                for (i in 0 until existing.length) {
                    val el = existing.item(i) as? Element ?: continue
                    if (getAttr(el, "name") == className) return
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

            fun ensureLockPlayerActivity(className: String) {
                val existing = appNode.getElementsByTagName("activity")
                for (i in 0 until existing.length) {
                    val el = existing.item(i) as? Element ?: continue
                    if (getAttr(el, "name") == className) return
                }
                val act = doc.createElement("activity")
                act.setAttribute("android:name", className)
                act.setAttribute("android:exported", "false")
                act.setAttribute("android:launchMode", "singleTask")
                act.setAttribute("android:excludeFromRecents", "true")
                act.setAttribute("android:taskAffinity", "")
                act.setAttribute("android:showWhenLocked", "true")
                act.setAttribute("android:turnScreenOn", "false")
                act.setAttribute("android:screenOrientation", "portrait")
                act.setAttribute("android:configChanges", "orientation|screenSize|screenLayout|keyboardHidden|uiMode")
                act.setAttribute("android:theme", "@android:style/Theme.DeviceDefault.NoActionBar")
                appNode.appendChild(act)
            }
            ensureLockPlayerActivity(LOCK_PLAYER_ACTIVITY)

            if (installedSlots.isNotEmpty()) {
                val aliases = appNode.getElementsByTagName("activity-alias")
                var defaultAlias: Element? = null
                val existingAliasNames = HashSet<String>()
                for (i in 0 until aliases.length) {
                    val el = aliases.item(i) as? Element ?: continue
                    val n = getAttr(el, "name")
                    if (n.isNotEmpty()) existingAliasNames.add(n)
                    if (n == "org.telegram.messenger.DefaultIcon") {
                        defaultAlias = el
                    }
                }
                if (defaultAlias != null) {
                    for (slot in installedSlots) {
                        if (existingAliasNames.contains(slot.aliasName)) continue
                        val clone = defaultAlias.cloneNode(true) as Element
                        setAttr(clone, "name", slot.aliasName)
                        setAttr(clone, "enabled", "false")
                        setAttr(clone, "icon", slot.xmlResName)
                        setAttr(clone, "roundIcon", slot.xmlResName)
                        appNode.appendChild(clone)
                    }
                }
            }
        }
    }
}

@Suppress("unused")
val vortexGramCorePatch = bytecodePatch(
    name = "VortexGram Core",
    description = "Core VortexGram foundation & One UI 8 settings:\n• Dedicated VortexGram Settings (20 locales, live search, JSON backup & restore)\n• Cleanup: hide ads, sponsored posts, stories, upsells, analytics & auto-updates\n• Appearance: Material You (Monet), AMOLED Black theme, exact counters, timestamps with seconds, full floating date, sticker sizing & hide sticker time\n• Chats: per-chat hide/show pinned (3-dots menu), back-button jump history, long-post folding, send confirmations, normal plain-text paste, open links without confirm & URL tracker stripping\n• Navigation & Privacy: hide phone number, show Peer ID & DC in profiles, cyclic folder swipe, call confirmation & hide keyboard on scroll\n• Built-in About updater, diagnostic logs & official signature spoof",
) {
    compatibleWith(TELEGRAM_COMPAT)
    extendWith("extensions/vortexgram.rve")
    dependsOn(vortexGramResourcePatch)

    execute {
        val tlUserType = findTlUserType()
        val tlUserFullType = findTlUserFullType()
        val tlChatType = findTlChatType()
        val tlDialogType = findTlDialogType()
        val tlWebPageType = findTlWebPageType()
        val tlGameType = findTlGameType()
        val tlMessageFwdHeaderType = findTlMessageFwdHeaderType()
        val tlCodeSettingsType = findTlCodeSettingsType()
        val tlGetAppUpdateType = findTlGetAppUpdateType()
        val tlSaveAppLogType = findTlSaveAppLogType()
        val tlGetSponsoredMessagesType = findTlGetSponsoredMessagesType()
        val tlForwardMessagesType = findTlForwardMessagesType()
        val tlUpdateDialogFilterType = findTlUpdateDialogFilterType()
        val tlDialogFilterType = findTlDialogFilterType()
        val tlDialogFilterChatlistType = findTlDialogFilterChatlistType()
        val tlGetChannelRecommendationsType = findTlGetChannelRecommendationsType()
        val tlGetPopularAppBotsType = findTlGetPopularAppBotsType()
        val tlContactsGetSponsoredPeersType = findTlContactsGetSponsoredPeersType()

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
            // Fix Telegram nav bar button contrast on both light/blue wallpapers AND dark wallpapers:
            // Telegram's perceived-brightness cutoff (0.721f = 0x3f389375) is too high, flipping buttons to white
            // on light blue chat wallpapers. Lowering it to 0.45f (0x3ee66666) keeps buttons dark on white/pastel/blue
            // wallpapers while automatically switching to white on dark wallpapers (even in light theme) and dark mode.
            var navBarLightClass: String? = null
            var navBarLightViewMethod: String? = null
            classDefForEach { cls ->
                if (navBarLightClass != null) return@classDefForEach
                for (m in cls.methods) {
                    if ((m.accessFlags and 0x8) == 0) continue
                    if (m.returnType != "V" || m.parameterTypes.size != 2) continue
                    if (m.parameterTypes[0].toString() != "Landroid/view/View;" ||
                        m.parameterTypes[1].toString() != "Z") continue
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    if (insns.size > 35) continue
                    var hasApi26 = false
                    var hasFlag16 = false
                    var hasGetVis = false
                    var hasSetVis = false
                    for (ins in insns) {
                        if (ins.opcode == Opcode.CONST_16) {
                            val lit = (ins as? NarrowLiteralInstruction)?.narrowLiteral
                            if (lit == 0x1a) hasApi26 = true
                            if (lit == 0x10) hasFlag16 = true
                        }
                        val mRef = (ins as? ReferenceInstruction)?.reference as? MethodReference
                        if (mRef != null && mRef.definingClass == "Landroid/view/View;") {
                            if (mRef.name == "getSystemUiVisibility") hasGetVis = true
                            if (mRef.name == "setSystemUiVisibility") hasSetVis = true
                        }
                    }
                    if (hasApi26 && hasFlag16 && hasGetVis && hasSetVis) {
                        navBarLightClass = cls.type
                        navBarLightViewMethod = m.name
                        return@classDefForEach
                    }
                }
            }
            if (navBarLightClass != null && navBarLightViewMethod != null) {
                // Collect all wrapper overloads in AndroidUtilities that delegate to setLightNavigationBar(View, Z)
                val navBarLightMethods = mutableSetOf(navBarLightViewMethod!!)
                classDefByOrNull(navBarLightClass!!)?.methods?.forEach { m ->
                    if ((m.accessFlags and 0x8) != 0 && m.returnType == "V" && m.parameterTypes.size == 2 &&
                        m.parameterTypes[1].toString() == "Z") {
                        val callsViewMethod = m.implementation?.instructions?.any { ins ->
                            val r = (ins as? ReferenceInstruction)?.reference as? MethodReference
                            r != null && r.definingClass == navBarLightClass && r.name == navBarLightViewMethod
                        } == true
                        if (callsViewMethod) navBarLightMethods.add(m.name)
                    }
                }
                val classesToPatch = mutableSetOf<String>()
                classDefForEach { cls ->
                    for (m in cls.methods) {
                        val insns = m.implementation?.instructions ?: continue
                        var has0721 = false
                        var touchesNavBar = m.name == "setNavigationBarColor"
                        for (ins in insns) {
                            if (ins.opcode == Opcode.CONST &&
                                (ins as? NarrowLiteralInstruction)?.narrowLiteral == 0x3f389375) {
                                has0721 = true
                            }
                            if (!touchesNavBar) {
                                val r = (ins as? ReferenceInstruction)?.reference as? MethodReference
                                if (r != null && r.definingClass == navBarLightClass && r.name in navBarLightMethods) {
                                    touchesNavBar = true
                                }
                            }
                            if (has0721 && touchesNavBar) {
                                classesToPatch.add(cls.type)
                                break
                            }
                        }
                    }
                }
                for (cType in classesToPatch) {
                    val mCls = mutableClassDefBy(cType)
                    for (m in mCls.methods) {
                        val insns = m.implementation?.instructions?.toList() ?: continue
                        val touchesNavBar = m.name == "setNavigationBarColor" || insns.any { ins ->
                            val r = (ins as? ReferenceInstruction)?.reference as? MethodReference
                            r != null && r.definingClass == navBarLightClass && r.name in navBarLightMethods
                        }
                        if (!touchesNavBar) continue
                        for (i in insns.indices) {
                            val ins = insns[i]
                            if (ins.opcode == Opcode.CONST &&
                                (ins as? NarrowLiteralInstruction)?.narrowLiteral == 0x3f389375) {
                                val reg = (ins as? OneRegisterInstruction)?.registerA ?: continue
                                m.replaceInstruction(i, "const v$reg, 0x3ee66666")
                            }
                        }
                    }
                }
            }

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
                        ref is TypeReference && ref.type == tlGetAppUpdateType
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
                        ref is TypeReference && ref.type == tlSaveAppLogType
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
                        ref.parameterTypes.size == 2 &&
                        (ref.parameterTypes[0] == "Lorg/telegram/tgnet/TLObject;" || ref.parameterTypes[0] == "Lorg/telegram/tgnet/TLMethod;") &&
                        ref.parameterTypes[1] == "Lorg/telegram/tgnet/RequestDelegate;"
                    ) {
                        val fi = insn as? FiveRegisterInstruction ?: continue
                        val cmReg = fi.registerC
                        val reqReg = fi.registerD
                        val cbReg = fi.registerE
                        val reqParamType = ref.parameterTypes[0]
                        if (cmReg in 0..15 && reqReg in 0..15 && cbReg in 0..15) {
                            regMethod.replaceInstruction(
                                k,
                                """
                                invoke-static {}, $HOOKS_CLASS->isDisableAnalyticsEnabled()Z
                                move-result v$cbReg
                                if-nez v$cbReg, :vg_skip_applog_send
                                const/4 v$cbReg, 0x0
                                invoke-virtual {v$cmReg, v$reqReg, v$cbReg}, Lorg/telegram/tgnet/ConnectionsManager;->sendRequest(${reqParamType}Lorg/telegram/tgnet/RequestDelegate;)I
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
                    ref is TypeReference && ref.type == tlGetSponsoredMessagesType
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
                            ref.definingClass == tlCodeSettingsType &&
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
                            ref.definingClass == tlCodeSettingsType &&
                                ref.name == "allow_app_hash"
                        } == true
                }
                if (appHashIdx < 0) continue
                // If allow_firebase is set right before allow_app_hash using the same register, hook before allow_firebase so both become false.
                val appHashReg = (insns[appHashIdx] as TwoRegisterInstruction).registerA
                val insertIdx = if (appHashIdx > 0 &&
                    insns[appHashIdx - 1].opcode == Opcode.IPUT_BOOLEAN &&
                    ((insns[appHashIdx - 1] as? ReferenceInstruction)?.reference as? FieldReference)?.let { ref ->
                        ref.definingClass == tlCodeSettingsType &&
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
                        if (fRef.definingClass == tlUserType &&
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
                // Hook Theme.getColor(boolean[], int, boolean) -> x0 (Material You + AMOLED Black)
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
                    invoke-static {p1, v0}, $HOOKS_CLASS->getThemeOverrideColor(IZ)I
                    move-result v0
                    if-eqz v0, :vg_theme_skip
                    return v0
                    :vg_theme_skip
                    nop
                    """.trimIndent(),
                )
                // Hook Theme.getColor(int, ResourcesProvider) -> w0 (dark mode AMOLED/Monet override; light default flows through x0)
                themeGetColorProvider?.addInstructions(
                    0,
                    """
                    invoke-static {}, $themeType->$themeIsDarkMethod()Z
                    move-result v0
                    if-eqz v0, :vg_theme_w0_skip
                    invoke-static {p0, v0}, $HOOKS_CLASS->getThemeOverrideColor(IZ)I
                    move-result v0
                    if-eqz v0, :vg_theme_w0_skip
                    return v0
                    :vg_theme_w0_skip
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
            // Guard DialogsRecyclerView.onMeasure(II)V against stuck 81dp stories padding and stuck viewsOffset
            val rvMeasureM = mutableClassDefBy(dialogsRvType!!).methods.firstOrNull {
                it.name == "onMeasure" &&
                    it.parameters.size == 2 &&
                    it.parameters[0].type == "I" &&
                    it.parameters[1].type == "I" &&
                    it.returnType == "V"
            }
            if (rvMeasureM?.implementation != null) {
                val mInsns = rvMeasureM.implementation!!.instructions.toList()
                // Find: iget-boolean vFlag, vDlg, <DialogsActivity>->O:Z ; const/high16 vH, 0x42a20000 (81.0f) ; if-eqz vFlag, :skip
                var storiesPadIfIdx = -1
                var storiesFlagReg = -1
                for (idx in 0 until mInsns.size - 2) {
                    if (mInsns[idx].opcode == Opcode.IGET_BOOLEAN &&
                        mInsns[idx + 1].opcode == Opcode.CONST_HIGH16 &&
                        (mInsns[idx + 1] as? NarrowLiteralInstruction)?.narrowLiteral == 0x42a20000 &&
                        mInsns[idx + 2].opcode == Opcode.IF_EQZ
                    ) {
                        val rFlag = (mInsns[idx] as TwoRegisterInstruction).registerA
                        val rIf = (mInsns[idx + 2] as OneRegisterInstruction).registerA
                        if (rFlag == rIf && rFlag in 0..15) {
                            storiesPadIfIdx = idx + 2
                            storiesFlagReg = rFlag
                            break
                        }
                    }
                }
                if (storiesPadIfIdx > 0 && storiesFlagReg in 0..15) {
                    rvMeasureM.addInstructions(
                        storiesPadIfIdx,
                        """
                        if-eqz v$storiesFlagReg, :vg_stories_pad_done
                        invoke-static {}, $HOOKS_CLASS->isHideStoriesEnabled()Z
                        move-result v$storiesFlagReg
                        xor-int/lit8 v$storiesFlagReg, v$storiesFlagReg, 0x1
                        :vg_stories_pad_done
                        nop
                        """.trimIndent(),
                    )
                }
                rvMeasureM.addInstructions(
                    0,
                    "invoke-static/range {p0 .. p0}, $HOOKS_CLASS->guardDialogsRecyclerViewOffset(Landroid/view/View;)V",
                )
            }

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
                    method.returnType == tlDialogType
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
                    it.returnType == tlDialogType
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
                            ref.definingClass == tlChatType &&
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
                            ref.definingClass == tlChatType &&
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
                                    prevRef.parameterTypes == listOf(tlChatType) &&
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
                                if (nextRef is FieldReference && nextRef.type == tlUserType) {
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
            if (cls.type == tlForwardMessagesType) {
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
                iput-boolean v0, p0, $tlForwardMessagesType->drop_author:Z
                :vg_keep_fwd_author
                nop
                """.trimIndent(),
            )
        }

        // 45. Chats: Persist Custom Emoji in Folder Titles across server sync / cold starts
        run {
            val updateFilterDef = classDefByOrNull(tlUpdateDialogFilterType)
            if (updateFilterDef != null) {
                mutableClassDefBy(updateFilterDef).methods.firstOrNull {
                    it.name == "serializeToStream" &&
                        it.parameters.size == 1 &&
                        it.parameters[0].type == "Lorg/telegram/tgnet/OutputSerializedData;" &&
                        it.returnType == "V"
                }?.addInstructions(
                    0,
                    "invoke-static {p0}, $HOOKS_CLASS->onUpdateDialogFilterSend(Ljava/lang/Object;)V",
                )
            }

            val chatlistFilterDef = classDefByOrNull(tlDialogFilterChatlistType)
            if (chatlistFilterDef != null) {
                mutableClassDefBy(chatlistFilterDef).methods.firstOrNull {
                    it.name == "serializeToStream" &&
                        it.parameters.size == 1 &&
                        it.parameters[0].type == "Lorg/telegram/tgnet/OutputSerializedData;" &&
                        it.returnType == "V"
                }?.addInstructions(
                    0,
                    "invoke-static {p0}, $HOOKS_CLASS->onDialogFilterChatlistSend(Ljava/lang/Object;)V",
                )
            }

            val filterTypes = listOf(
                tlDialogFilterType,
                tlDialogFilterChatlistType,
            )
            for (ft in filterTypes) {
                val fDef = classDefByOrNull(ft) ?: continue
                val readM = mutableClassDefBy(fDef).methods.firstOrNull {
                    it.name == "readParams" &&
                        it.parameters.size == 2 &&
                        it.parameters[0].type == "Lorg/telegram/tgnet/InputSerializedData;" &&
                        it.parameters[1].type == "Z" &&
                        it.returnType == "V"
                } ?: continue
                val insns = readM.implementation?.instructions?.toList() ?: continue
                val retIdx = insns.indexOfLast { it.opcode == Opcode.RETURN_VOID }
                if (retIdx >= 0) {
                    readM.addInstructions(
                        retIdx,
                        "invoke-static {p0}, $HOOKS_CLASS->onDialogFilterDeserialized(Ljava/lang/Object;)V",
                    )
                }
            }
        }

        // 46. Appearance: One UI 8 glass active folder tab chip (FilterTabsView.drawChild -> GradientDrawable.draw)
        run {
            var filterTabsType: String? = null
            classDefForEach { cls ->
                if (filterTabsType != null) return@classDefForEach
                val hasFirstTab = cls.methods.any { it.name == "getFirstTabId" && it.parameters.isEmpty() && it.returnType == "I" }
                val hasSelector = cls.methods.any {
                    it.name == "getSelectorDrawable" &&
                        it.parameters.isEmpty() &&
                        it.returnType == "Landroid/graphics/drawable/Drawable;"
                }
                if (hasFirstTab && hasSelector) {
                    filterTabsType = cls.type
                }
            }
            if (filterTabsType != null) {
                val drawChildM = mutableClassDefBy(filterTabsType!!).methods.firstOrNull {
                    it.name == "drawChild" &&
                        it.parameters.size == 3 &&
                        it.parameters[0].type == "Landroid/graphics/Canvas;" &&
                        it.parameters[1].type == "Landroid/view/View;" &&
                        it.parameters[2].type == "J" &&
                        it.returnType == "Z"
                }
                val insns = drawChildM?.implementation?.instructions?.toList()
                if (drawChildM != null && insns != null) {
                    val drawIdx = insns.indexOfLast { insn ->
                        if (insn.opcode != Opcode.INVOKE_VIRTUAL) return@indexOfLast false
                        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@indexOfLast false
                        ref.definingClass == "Landroid/graphics/drawable/GradientDrawable;" &&
                            ref.name == "draw" &&
                            ref.parameterTypes == listOf("Landroid/graphics/Canvas;") &&
                            ref.returnType == "V"
                    }
                    if (drawIdx >= 0) {
                        val fi = insns[drawIdx] as FiveRegisterInstruction
                        val drReg = fi.registerC
                        val canvasReg = fi.registerD
                        if (drReg in 0..15 && canvasReg in 0..15) {
                            drawChildM.replaceInstruction(
                                drawIdx,
                                "invoke-static {v$drReg, v$canvasReg}, $HOOKS_CLASS->drawFolderTabSelector(Landroid/graphics/drawable/GradientDrawable;Landroid/graphics/Canvas;)V",
                            )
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
            val hasChatField = cls.fields.any { it.type == tlChatType }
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
                        if (ref.type == tlChatType && foundChatFld == null) {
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
                        move-object/from16 v$regScratch, p0
                        invoke-static {v$regScratch, v$regMsgObj}, $INPUT_TOOLS_CLASS->onPinnedMessageCheck(Ljava/lang/Object;Ljava/lang/Object;)Z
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
                    method.parameters[0].type == tlUserType &&
                    method.parameters[1].type == "Z" &&
                    method.parameters[2].type == "Z" &&
                    method.parameters[3].type == "Landroid/app/Activity;" &&
                    method.parameters[4].type == tlUserFullType &&
                    method.parameters[5].type.startsWith("L") &&
                    method.returnType == "V" &&
                    method.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is FieldReference &&
                            ref.definingClass == tlUserFullType &&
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
                    it.parameters[0].type == tlUserType &&
                    it.parameters[1].type == "Z" &&
                    it.parameters[2].type == "Z" &&
                    it.parameters[3].type == "Landroid/app/Activity;" &&
                    it.parameters[4].type == tlUserFullType &&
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

            // 1. hide_promo_banners: checkPromoInfo(Z)V referencing TL_help_getPromoData or "nextPromoInfoCheckTime"
            mMc.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "Z" &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        (ref as? TypeReference)?.type == "Lorg/telegram/tgnet/TLRPC\$TL_help_getPromoData;" ||
                            (ref as? StringReference)?.string == "nextPromoInfoCheckTime"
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
                            tlGetChannelRecommendationsType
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
                            tlGetPopularAppBotsType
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
                            tlContactsGetSponsoredPeersType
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
                            tlContactsGetSponsoredPeersType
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
                    val gameF = pCls.fields.firstOrNull { it.type == tlGameType }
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
                        ref != null && ref.definingClass == tlMessageFwdHeaderType && ref.name == "saved_out"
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
                        "invoke-static {}, $LONG_POSTS_CLASS->afterDrawMessageText()V",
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
                        "invoke-static {}, $LONG_POSTS_CLASS->$target()V",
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
                        method.parameters[8].type != tlWebPageType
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

            val qolBridgeStatus = "paste=$pasteHookStatus,url=$urlHookStatus,pinBack=$pinBackHookStatus,floatDate=$floatDateHookStatus"
            val pinnedBridgeExtra = "${updatePinnedMethodName ?: ""}|${currentChatFieldName ?: ""}|$chatMessageCellClassName"

            // Stage 3.3 (0.1.0-test68): Hook Notification.Builder.setSmallIcon(I) & setSmallIcon(II)
            var notifIconHookCount = 0
            val notifIconTargets = mutableListOf<String>()
            classDefForEach { cls ->
                if (cls.type.startsWith("Ldev/vortexnode/vortexgram/")) return@classDefForEach
                val hasCall = cls.methods.any { m ->
                    m.implementation?.instructions?.any { insn ->
                        if (insn.opcode != Opcode.INVOKE_VIRTUAL && insn.opcode != Opcode.INVOKE_VIRTUAL_RANGE) {
                            return@any false
                        }
                        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@any false
                        ref.definingClass == "Landroid/app/Notification\$Builder;" &&
                            ref.name == "setSmallIcon" &&
                            ref.returnType == "Landroid/app/Notification\$Builder;" &&
                            (ref.parameterTypes == listOf("I") || ref.parameterTypes == listOf("I", "I"))
                    } == true
                }
                if (hasCall) notifIconTargets.add(cls.type)
            }
            for (clsType in notifIconTargets) {
                val mCls = mutableClassDefBy(clsType)
                for (m in mCls.methods) {
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    for (idx in insns.indices) {
                        val insn = insns[idx]
                        if (insn.opcode != Opcode.INVOKE_VIRTUAL && insn.opcode != Opcode.INVOKE_VIRTUAL_RANGE) continue
                        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                        if (ref.definingClass != "Landroid/app/Notification\$Builder;" ||
                            ref.name != "setSmallIcon" ||
                            ref.returnType != "Landroid/app/Notification\$Builder;"
                        ) continue
                        val isOneInt = ref.parameterTypes == listOf("I")
                        val isTwoInt = ref.parameterTypes == listOf("I", "I")
                        if (!isOneInt && !isTwoInt) continue
                        val targetSig = if (isOneInt) {
                            "$ICONS_CLASS->applySmallIcon(Landroid/app/Notification\$Builder;I)Landroid/app/Notification\$Builder;"
                        } else {
                            "$ICONS_CLASS->applySmallIcon(Landroid/app/Notification\$Builder;II)Landroid/app/Notification\$Builder;"
                        }
                        if (insn.opcode == Opcode.INVOKE_VIRTUAL && insn is FiveRegisterInstruction) {
                            val regs = if (isOneInt) {
                                "v${insn.registerC}, v${insn.registerD}"
                            } else {
                                "v${insn.registerC}, v${insn.registerD}, v${insn.registerE}"
                            }
                            m.replaceInstruction(idx, "invoke-static {$regs}, $targetSig")
                            notifIconHookCount++
                        } else if (insn.opcode == Opcode.INVOKE_VIRTUAL_RANGE && insn is RegisterRangeInstruction) {
                            val start = insn.startRegister
                            val end = start + insn.registerCount - 1
                            m.replaceInstruction(idx, "invoke-static/range {v$start .. v$end}, $targetSig")
                            notifIconHookCount++
                        }
                    }
                }
            }

            // Stage 3.3 (0.1.0-test68-fix5): Guard LauncherIconController.setIcon(Icon) against startup reset to DefaultIcon
            var iconResetGuardStatus = "miss"
            var launcherIconSetClass: String? = null
            var launcherIconSetMethod: String? = null
            var launcherIconSetParam: String? = null
            classDefForEach { cls ->
                if (launcherIconSetClass != null) return@classDefForEach
                if (cls.type.startsWith("Ldev/vortexnode/vortexgram/")) return@classDefForEach
                for (m in cls.methods) {
                    if (m.parameters.size != 1 || m.returnType != "V") continue
                    if ((m.accessFlags and com.android.tools.smali.dexlib2.AccessFlags.STATIC.value) == 0) continue
                    val callsSetComponent = m.implementation?.instructions?.any { insn ->
                        if (insn.opcode != Opcode.INVOKE_VIRTUAL && insn.opcode != Opcode.INVOKE_VIRTUAL_RANGE) {
                            return@any false
                        }
                        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@any false
                        ref.definingClass == "Landroid/content/pm/PackageManager;" &&
                            ref.name == "setComponentEnabledSetting" &&
                            ref.parameterTypes == listOf("Landroid/content/ComponentName;", "I", "I")
                    } == true
                    if (callsSetComponent) {
                        launcherIconSetClass = cls.type
                        launcherIconSetMethod = m.name
                        launcherIconSetParam = m.parameters[0].type
                        break
                    }
                }
            }
            if (launcherIconSetClass != null && launcherIconSetMethod != null && launcherIconSetParam != null) {
                val targetCls = mutableClassDefBy(launcherIconSetClass!!)
                val targetMethod = targetCls.methods.firstOrNull {
                    it.name == launcherIconSetMethod &&
                        it.parameters.size == 1 &&
                        it.parameters[0].type == launcherIconSetParam &&
                        it.returnType == "V"
                }
                if (targetMethod != null) {
                    targetMethod.addInstructions(
                        0,
                        """
                        invoke-static {}, $ICONS_CLASS->shouldBlockStockIconReset()Z
                        move-result v0
                        if-eqz v0, :vg_allow_stock_icon
                        return-void
                        :vg_allow_stock_icon
                        nop
                        """.trimIndent(),
                    )
                    iconResetGuardStatus = "ok"
                }
            }

            // 23. Built-in Core Search Filter ("Only in my chats" inline checkbox under search tabs, all 4 tabs)
            var searchPagerType: String? = null
            var searchDispatchMethod = ""
            var searchChannelsField = ""
            var searchBotsField = ""
            var searchPostsField = ""
            var searchChannelsQueryField = ""
            var searchBotsQueryField = ""
            var searchPostsQueryField = ""
            var dialogsSearchHelperClass = ""

            // 23a. Resolve TL_contacts_found (my_results, results, chats, users) & TL_channels_searchPosts (allow_paid_stars, hashtag, query)
            var tlContactsFoundType: String? = null
            var tlContactsSearchType: String? = null
            var tlSearchPostsType: String? = null
            classDefForEach { cls ->
                if (tlContactsFoundType == null) {
                    val fNames = cls.fields.map { it.name }.toSet()
                    if ("my_results" in fNames && "results" in fNames && "chats" in fNames && "users" in fNames) {
                        tlContactsFoundType = cls.type
                    }
                }
                if (tlContactsSearchType == null && cls.superclass == "Lorg/telegram/tgnet/TLMethod;") {
                    val fNames = cls.fields.map { it.name }.toSet()
                    if ("broadcasts" in fNames && "bots" in fNames && "q" in fNames && "limit" in fNames) {
                        tlContactsSearchType = cls.type
                    }
                }
                if (tlSearchPostsType == null && cls.superclass == "Lorg/telegram/tgnet/TLMethod;") {
                    val fNames = cls.fields.map { it.name }.toSet()
                    if ("allow_paid_stars" in fNames && "hashtag" in fNames && "query" in fNames) {
                        tlSearchPostsType = cls.type
                    }
                }
            }

            // 23b. Resolve SearchViewPager structurally (getTabsView + getCurrentSearchFilters + getDownloadsContainer)
            classDefForEach { cls ->
                if (searchPagerType != null) return@classDefForEach
                val mNames = cls.methods.map { it.name }.toSet()
                if ("getTabsView" in mNames && "getCurrentSearchFilters" in mNames && "getDownloadsContainer" in mNames) {
                    searchPagerType = cls.type
                }
            }

            // 23c. Resolve Channels (Ljh3;), Apps/Bots (Lhh3;), and Posts (Lyi8;) adapters + callback class (Lcc2;)
            var channelsAdapterType: String? = null
            var botsAdapterType: String? = null
            var postsAdapterType: String? = null
            val peersCallbackTypes = mutableSetOf<String>()

            classDefForEach { cls ->
                for (m in cls.methods) {
                    if (m.parameters.size != 1 || m.parameters[0].type != "Z" || m.returnType != "V") continue
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    if (tlContactsSearchType != null) {
                        var setsBroadcasts = false
                        var setsBots = false
                        var hasSendTyped = false
                        var cbType: String? = null
                        for (i in insns.indices) {
                            val insn = insns[i]
                            if (insn.opcode == Opcode.IPUT_BOOLEAN) {
                                val fRef = (insn as? ReferenceInstruction)?.reference as? FieldReference
                                if (fRef != null && fRef.definingClass == tlContactsSearchType) {
                                    if (fRef.name == "broadcasts") setsBroadcasts = true
                                    if (fRef.name == "bots") setsBots = true
                                }
                            }
                            if (insn.opcode == Opcode.INVOKE_VIRTUAL) {
                                val mRef = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                if (mRef != null && mRef.name == "sendRequestTyped" && mRef.definingClass == "Lorg/telegram/tgnet/ConnectionsManager;") {
                                    hasSendTyped = true
                                    // Look backwards 1..6 insns for new-instance of callback
                                    for (k in i - 1 downTo maxOf(0, i - 8)) {
                                        if (insns[k].opcode == Opcode.NEW_INSTANCE) {
                                            val tRef = (insns[k] as? ReferenceInstruction)?.reference as? TypeReference
                                            if (tRef != null) {
                                                cbType = tRef.type
                                                break
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (hasSendTyped && setsBroadcasts && channelsAdapterType == null) {
                            channelsAdapterType = cls.type
                            searchChannelsQueryField = cls.fields.firstOrNull { it.type == "Ljava/lang/String;" }?.name.orEmpty()
                            if (cbType != null) peersCallbackTypes.add(cbType)
                        }
                        if (hasSendTyped && setsBots && botsAdapterType == null) {
                            botsAdapterType = cls.type
                            searchBotsQueryField = cls.fields.firstOrNull { it.type == "Ljava/lang/String;" }?.name.orEmpty()
                            if (cbType != null) peersCallbackTypes.add(cbType)
                        }
                    }
                    if (tlSearchPostsType != null && postsAdapterType == null) {
                        val usesPostsReq = insns.any { insn ->
                            insn.opcode == Opcode.NEW_INSTANCE &&
                                ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type == tlSearchPostsType
                        }
                        if (usesPostsReq) {
                            postsAdapterType = cls.type
                            searchPostsQueryField = cls.fields.firstOrNull { it.type == "Ljava/lang/String;" }?.name.orEmpty()
                            // Hook Tab 4 ("Posts"): skip channels.searchPosts when Only in my chats is checked
                            val mutPosts = mutableClassDefBy(cls)
                            val mutSearchM = mutPosts.methods.firstOrNull {
                                it.name == m.name && it.parameters == m.parameters && it.returnType == m.returnType
                            }
                            mutSearchM?.addInstructions(
                                0,
                                """
                                invoke-static {}, $SEARCH_FILTER_CLASS->shouldBlockGlobalPostsSearch()Z
                                move-result v0
                                if-eqz v0, :vg_allow_posts_search
                                return-void
                                :vg_allow_posts_search
                                nop
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }

            // 23d. Hook Tab 2 ("Channels") & Tab 3 ("Apps"): filter TL_contacts_found.results in sendRequestTyped callback(s)
            if (tlContactsFoundType != null && peersCallbackTypes.isNotEmpty()) {
                for (cbType in peersCallbackTypes) {
                    val mutCb = mutableClassDefBy(cbType)
                    for (m in mutCb.methods) {
                        val insns = m.implementation?.instructions?.toList() ?: continue
                        val resSites = mutableListOf<Pair<Int, Int>>()
                        for (i in insns.indices) {
                            if (insns[i].opcode == Opcode.IGET_OBJECT) {
                                val fRef = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                                if (fRef != null && fRef.definingClass == tlContactsFoundType && fRef.name == "results" && fRef.type == "Ljava/util/ArrayList;") {
                                    val destReg = (insns[i] as TwoRegisterInstruction).registerA
                                    resSites.add(i to destReg)
                                }
                            }
                        }
                        for ((idx, destReg) in resSites.reversed()) {
                            m.addInstructions(
                                idx + 1,
                                """
                                invoke-static/range {v$destReg .. v$destReg}, $SEARCH_FILTER_CLASS->filterGlobalPeersList(Ljava/util/ArrayList;)Ljava/util/ArrayList;
                                move-result-object v$destReg
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }

            // 23e. Hook Tab 1 ("Chats"): SearchAdapterHelper contacts.search RequestDelegate.run (scoped to DialogsSearchAdapter helper subclass)
            val dlgTypeForSearch = dialogsType ?: dialogsActivityType
            if (dlgTypeForSearch != null) {
                var allowGlobalSearchField = ""
                classDefByOrNull(dlgTypeForSearch)?.methods?.firstOrNull { it.name == "onFragmentCreate" }
                    ?.implementation?.instructions?.toList()?.let { insns ->
                        for (i in insns.indices) {
                            val sRef = (insns[i] as? ReferenceInstruction)?.reference as? StringReference
                            if (sRef?.string == "allowGlobalSearch") {
                                for (j in i + 1 until minOf(insns.size, i + 8)) {
                                    if (insns[j].opcode == Opcode.IPUT_BOOLEAN) {
                                        val fRef = (insns[j] as? ReferenceInstruction)?.reference as? FieldReference
                                        if (fRef != null && fRef.definingClass == dlgTypeForSearch) {
                                            allowGlobalSearchField = fRef.name
                                            break
                                        }
                                    }
                                }
                                break
                            }
                        }
                    }
                if (allowGlobalSearchField.isNotEmpty()) {
                    var dialogsSearchAdapterSuper = ""
                    classDefForEach { cls ->
                        if (dialogsSearchAdapterSuper.isNotEmpty()) return@classDefForEach
                        val initM = cls.methods.firstOrNull {
                            it.name == "<init>" && it.parameters.any { p -> p.type == dlgTypeForSearch }
                        } ?: return@classDefForEach
                        val insns = initM.implementation?.instructions?.toList() ?: return@classDefForEach
                        for (i in insns.indices) {
                            if (insns[i].opcode == Opcode.IGET_BOOLEAN) {
                                val fRef = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                                if (fRef != null && fRef.definingClass == dlgTypeForSearch && fRef.name == allowGlobalSearchField) {
                                    for (k in maxOf(0, i - 4) until i) {
                                        if (insns[k].opcode == Opcode.NEW_INSTANCE) {
                                            val tRef = (insns[k] as? ReferenceInstruction)?.reference as? TypeReference
                                            if (tRef != null) {
                                                val subDef = classDefByOrNull(tRef.type)
                                                if (subDef?.superclass != null && subDef.superclass != "Ljava/lang/Object;") {
                                                    dialogsSearchAdapterSuper = subDef.superclass!!
                                                    break
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (dialogsSearchAdapterSuper.isNotEmpty()) {
                        var searchHelperClass = ""
                        var allowGlobalResultsField = ""
                        classDefByOrNull(dialogsSearchAdapterSuper)?.let { adapterDef ->
                            val initM = adapterDef.methods.firstOrNull {
                                it.name == "<init>" && it.parameters.size >= 6 &&
                                    it.parameters.last().type == "Z" &&
                                    it.parameters.any { p -> p.type == dlgTypeForSearch }
                            }
                            val insns = initM?.implementation?.instructions?.toList().orEmpty()
                            for (i in insns.indices) {
                                if (insns[i].opcode == Opcode.IPUT_BOOLEAN) {
                                    val fRef = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                                    if (fRef != null && fRef.definingClass != dialogsSearchAdapterSuper && fRef.type == "Z") {
                                        searchHelperClass = fRef.definingClass
                                        allowGlobalResultsField = fRef.name
                                        for (k in i - 1 downTo maxOf(0, i - 15)) {
                                            if (insns[k].opcode == Opcode.NEW_INSTANCE) {
                                                val tRef = (insns[k] as? ReferenceInstruction)?.reference as? TypeReference
                                                if (tRef != null) {
                                                    val cand = classDefByOrNull(tRef.type)
                                                    if (cand?.superclass == searchHelperClass) {
                                                        dialogsSearchHelperClass = tRef.type.removePrefix("L").removeSuffix(";").replace('/', '.')
                                                        break
                                                    }
                                                }
                                            }
                                        }
                                        break
                                    }
                                }
                            }
                        }
                        if (searchHelperClass.isNotEmpty() && allowGlobalResultsField.isNotEmpty()) {
                            var hookedSearchCb = false
                            classDefForEach { cls ->
                                if (hookedSearchCb) return@classDefForEach
                                val runM = cls.methods.firstOrNull {
                                    it.name == "run" && it.parameters.size == 2 &&
                                        it.parameters[0].type == "Lorg/telegram/tgnet/TLObject;" &&
                                        it.returnType == "V"
                                } ?: return@classDefForEach
                                val insns = runM.implementation?.instructions?.toList() ?: return@classDefForEach
                                val matchIndices = mutableListOf<Triple<Int, Int, Int>>()
                                for (i in insns.indices) {
                                    if (insns[i].opcode == Opcode.IGET_BOOLEAN) {
                                        val fRef = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                                        if (fRef != null && fRef.definingClass == searchHelperClass && fRef.name == allowGlobalResultsField) {
                                            val two = insns[i] as TwoRegisterInstruction
                                            if (two.registerA in 0..15 && two.registerB in 0..15) {
                                                matchIndices.add(Triple(i, two.registerA, two.registerB))
                                            }
                                        }
                                    }
                                }
                                if (matchIndices.size >= 2) {
                                    val mutRun = mutableClassDefBy(cls).methods.first {
                                        it.name == runM.name && it.parameters == runM.parameters && it.returnType == runM.returnType
                                    }
                                    for ((idx, destReg, objReg) in matchIndices.reversed()) {
                                        mutRun.addInstructions(
                                            idx + 1,
                                            """
                                            invoke-static {v$destReg, v$objReg}, $SEARCH_FILTER_CLASS->filterAllowGlobalResults(ZLjava/lang/Object;)Z
                                            move-result v$destReg
                                            """.trimIndent(),
                                        )
                                    }
                                    hookedSearchCb = true
                                }
                            }
                        }
                    }
                }
            }

            // 23f. Hook SearchViewPager: attach Variant B inline checkbox strip, add +36dp page top padding, track active search
            if (searchPagerType != null) {
                val mutPager = mutableClassDefBy(searchPagerType!!)
                // Resolve adapter fields on SearchViewPager (subclasses of channelsAdapterType, botsAdapterType, or exact postsAdapterType)
                for (f in mutPager.fields) {
                    val fCls = classDefByOrNull(f.type)
                    if (channelsAdapterType != null && searchChannelsField.isEmpty() &&
                        (f.type == channelsAdapterType || fCls?.superclass == channelsAdapterType)
                    ) {
                        searchChannelsField = f.name
                    }
                    if (botsAdapterType != null && searchBotsField.isEmpty() &&
                        (f.type == botsAdapterType || fCls?.superclass == botsAdapterType)
                    ) {
                        searchBotsField = f.name
                    }
                    if (postsAdapterType != null && searchPostsField.isEmpty() &&
                        (f.type == postsAdapterType || fCls?.superclass == postsAdapterType)
                    ) {
                        searchPostsField = f.name
                    }
                }

                // Hook onAttachedToWindow()V at index 0 (R8 clobbers p0 before return-void!)
                val attachM = mutPager.methods.firstOrNull {
                    it.name == "onAttachedToWindow" && it.parameters.isEmpty() && it.returnType == "V"
                }
                attachM?.addInstructions(
                    0,
                    "invoke-static/range {p0 .. p0}, $SEARCH_FILTER_CLASS->attachFilterBar(Landroid/widget/FrameLayout;)V",
                )

                // Resolve static page-padding helper on SearchViewPager (FrameLayout, RecyclerListView, int, int, boolean)V
                // and hook DialogsActivity's (Z)V padding updater right before storing SearchViewPager.topPadding (Z0),
                // so ALL 10 search tabs (Chats, Channels, Apps, Posts, Media, Downloads, Links, Files, Music, Voice) get +36dp cleanly.
                val padM = mutPager.methods.firstOrNull {
                    (it.accessFlags and AccessFlags.STATIC.value) != 0 &&
                        it.parameters.size == 5 &&
                        it.parameters[0].type == "Landroid/widget/FrameLayout;" &&
                        it.parameters[2].type == "I" &&
                        it.parameters[3].type == "I" &&
                        it.parameters[4].type == "Z" &&
                        it.returnType == "V"
                }
                if (padM != null && dlgTypeForSearch != null) {
                    val mutDlgForPad = mutableClassDefBy(dlgTypeForSearch)
                    val padUpdater = mutDlgForPad.methods.firstOrNull { m ->
                        m.parameters.size == 1 && m.parameters[0].type == "Z" && m.returnType == "V" &&
                            (m.implementation?.instructions?.any { insn ->
                                insn.opcode == Opcode.INVOKE_STATIC &&
                                    ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.let { mr ->
                                        mr.definingClass == searchPagerType && mr.name == padM.name && mr.parameterTypes.size == 5
                                    } == true
                            } == true)
                    }
                    if (padUpdater != null) {
                        val pInsns = padUpdater.implementation?.instructions?.toList().orEmpty()
                        for (i in pInsns.indices) {
                            if (pInsns[i].opcode == Opcode.IPUT) {
                                val fRef = (pInsns[i] as? ReferenceInstruction)?.reference as? FieldReference
                                if (fRef != null && fRef.definingClass == searchPagerType && fRef.type == "I") {
                                    val two = pInsns[i] as TwoRegisterInstruction
                                    val valReg = two.registerA
                                    val pagerReg = two.registerB
                                    if (valReg in 0..15 && pagerReg in 0..15) {
                                        padUpdater.addInstructions(
                                            i,
                                            """
                                            invoke-static {v$pagerReg, v$valReg}, $SEARCH_FILTER_CLASS->adjustSearchPageTopPadding(Landroid/view/View;I)I
                                            move-result v$valReg
                                            """.trimIndent(),
                                        )
                                    }
                                    break
                                }
                            }
                        }
                    }
                }

                // Hook search dispatch method (View, int, String, boolean)V
                val dispatchM = mutPager.methods.firstOrNull {
                    it.parameters.size == 4 &&
                        it.parameters[0].type == "Landroid/view/View;" &&
                        it.parameters[1].type == "I" &&
                        it.parameters[2].type == "Ljava/lang/String;" &&
                        it.parameters[3].type == "Z" &&
                        it.returnType == "V"
                }
                if (dispatchM != null) {
                    searchDispatchMethod = dispatchM.name
                    dispatchM.addInstructions(
                        0,
                        "invoke-static/range {p0 .. p3}, $SEARCH_FILTER_CLASS->onSearchDispatched(Ljava/lang/Object;Landroid/view/View;ILjava/lang/String;)V",
                    )
                }
            }

            val searchFilterMeta = "$dialogsSearchHelperClass|$searchDispatchMethod|$searchChannelsField|$searchBotsField|$searchPostsField|$searchChannelsQueryField|$searchBotsQueryField|$searchPostsQueryField"

            // System Font (Appearance): hook AndroidUtilities.getTypeface(String)
            var sysFontBridgeStatus = "miss"
            classDefForEach { clsDef ->
                if (sysFontBridgeStatus != "miss") return@classDefForEach
                if (clsDef.type.startsWith("Ldev/vortexnode/")) return@classDefForEach
                val targetM = clsDef.methods.firstOrNull { m ->
                    (m.accessFlags and 0x8) != 0 &&
                        m.parameters.size == 1 &&
                        m.parameters[0].type == "Ljava/lang/String;" &&
                        m.returnType == "Landroid/graphics/Typeface;" &&
                        m.implementation?.instructions?.any { insn ->
                            ((insn as? ReferenceInstruction)?.reference as? StringReference)
                                ?.string?.contains("Could not get typeface") == true
                        } == true &&
                        m.implementation?.instructions?.any { insn ->
                            val mRef = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            mRef != null && (
                                (mRef.definingClass == "Landroid/graphics/Typeface;" && mRef.name == "createFromAsset") ||
                                    mRef.definingClass == "Landroid/graphics/Typeface\$Builder;"
                                )
                        } == true
                }
                if (targetM != null) {
                    val mutCls = mutableClassDefBy(clsDef)
                    val mutM = mutCls.methods.firstOrNull {
                        it.name == targetM.name &&
                            it.parameters.size == 1 &&
                            it.parameters[0].type == "Ljava/lang/String;" &&
                            it.returnType == "Landroid/graphics/Typeface;"
                    }
                    if (mutM?.implementation != null) {
                        mutM.addInstructions(
                            0,
                            """
                            invoke-static {p0}, $HOOKS_CLASS->getSystemTypefaceOrNull(Ljava/lang/String;)Landroid/graphics/Typeface;
                            move-result-object v0
                            if-eqz v0, :vg_sys_font_skip
                            return-object v0
                            :vg_sys_font_skip
                            """.trimIndent(),
                        )
                        sysFontBridgeStatus = "ok(${clsDef.type.removePrefix("L").removeSuffix(";")}.${mutM.name})"
                    }
                }
            }

            // Stage 5.3: 4-mode Forum View + Channel Bottom Buttons + Hide Blocked Messages in Groups
            var forumTabsHookCount = 0
            var forumAsMsgHookCount = 0
            var chGiftHookCount = 0
            var chSuggestHookCount = 0
            var chMuteHookCount = 0
            var blockedHookCount = 0
            var blockedChatFieldName = ""
            var blockedPeersFieldName = ""
            var blockedFromChatIdMethodName = ""

            var chatTypeDesc = ""
            var chatActivityClsDef: ClassDef? = null
            var updateBottomOverlayMName = ""

            // A. Forum View Mode: ChatObject.isForumTabs(TLRPC$Chat)Z + view_forum_as_messages reads
            classDefForEach { clsDef ->
                if (clsDef.type.startsWith("Ldev/vortexnode/")) return@classDefForEach
                for (m in clsDef.methods) {
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    // A1. ChatObject.isForumTabs(TLRPC$Chat)Z
                    if ((m.accessFlags and 0x8) != 0 &&
                        m.parameters.size == 1 &&
                        m.returnType == "Z" &&
                        insns.any {
                            val fr = (it as? ReferenceInstruction)?.reference as? FieldReference
                            fr != null && fr.name == "forum_tabs" && fr.type == "Z"
                        }
                    ) {
                        val mutCls = mutableClassDefBy(clsDef)
                        val mutM = mutCls.methods.firstOrNull {
                            it.name == m.name && it.parameters.size == 1 && it.returnType == "Z" &&
                                it.parameters[0].type == m.parameters[0].type
                        }
                        val impl = mutM?.implementation
                        if (impl != null) {
                            val p0Reg = impl.registerCount - 1
                            val list = impl.instructions.toList()
                            for (idx in list.indices.reversed()) {
                                val insn = list[idx]
                                if (insn.opcode == Opcode.RETURN) {
                                    val retReg = (insn as OneRegisterInstruction).registerA
                                    if (p0Reg < 16 && retReg < 16) {
                                        mutM.addInstructions(
                                            idx,
                                            """
                                            invoke-static {v$p0Reg, v$retReg}, $HOOKS_CLASS->resolveForumTabs(Ljava/lang/Object;Z)Z
                                            move-result v$retReg
                                            """.trimIndent(),
                                        )
                                        forumTabsHookCount++
                                    }
                                }
                            }
                        }
                    }

                    // A2. DialogsActivity / TopicsFragment: iget-boolean vX, vY, ...->view_forum_as_messages:Z
                    val vfIndices = mutableListOf<Pair<Int, Int>>()
                    for ((idx, insn) in insns.withIndex()) {
                        if (insn.opcode == Opcode.IGET_BOOLEAN) {
                            val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            if (fr != null && fr.name == "view_forum_as_messages" && fr.type == "Z") {
                                val regA = (insn as TwoRegisterInstruction).registerA
                                if (regA < 16) vfIndices.add(idx to regA)
                            }
                        }
                    }
                    if (vfIndices.isNotEmpty()) {
                        val mutCls = mutableClassDefBy(clsDef)
                        val mutM = mutCls.methods.firstOrNull {
                            it.name == m.name && it.returnType == m.returnType &&
                                it.parameters.map { p -> p.type } == m.parameters.map { p -> p.type }
                        }
                        if (mutM?.implementation != null) {
                            for ((idx, regA) in vfIndices.asReversed()) {
                                mutM.addInstructions(
                                    idx + 1,
                                    """
                                    invoke-static {v$regA}, $HOOKS_CLASS->resolveViewForumAsMessages(Z)Z
                                    move-result v$regA
                                    """.trimIndent(),
                                )
                                forumAsMsgHookCount++
                            }
                        }
                    }

                    // B. Locate ChatActivity.updateBottomOverlay(Z)V
                    if (chatActivityClsDef == null &&
                        m.parameters.size == 1 &&
                        m.parameters[0].type == "Z" &&
                        m.returnType == "V"
                    ) {
                        var hasGift = false
                        var hasSuggest = false
                        var hasMutedStr = false
                        var foundChatType = ""
                        for (insn in insns) {
                            val ref = (insn as? ReferenceInstruction)?.reference
                            if (ref is FieldReference) {
                                if (ref.name == "stargifts_available" && ref.type == "Z") hasGift = true
                                if (ref.name == "broadcast_messages_allowed" && ref.type == "Z") {
                                    hasSuggest = true
                                    foundChatType = ref.definingClass
                                }
                            } else if (ref is StringReference && ref.string == "_muted") {
                                hasMutedStr = true
                            }
                        }
                        if (hasGift && hasSuggest && hasMutedStr) {
                            chatActivityClsDef = clsDef
                            updateBottomOverlayMName = m.name
                            chatTypeDesc = foundChatType
                        }
                    }

                    // C. Locate MessageObject.getFromChatId()J
                    if (blockedFromChatIdMethodName.isEmpty() &&
                        (m.accessFlags and 0x8) == 0 &&
                        m.parameters.isEmpty() &&
                        m.returnType == "J" &&
                        insns.size <= 12 &&
                        clsDef.fields.any { it.type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;" }
                    ) {
                        var readsFromId = false
                        var callsStaticPeerLong = false
                        for (insn in insns) {
                            val ref = (insn as? ReferenceInstruction)?.reference
                            if (ref is FieldReference &&
                                ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Message;" &&
                                ref.name == "from_id"
                            ) {
                                readsFromId = true
                            } else if (insn.opcode == Opcode.INVOKE_STATIC && ref is MethodReference &&
                                ref.definingClass == clsDef.type &&
                                ref.parameterTypes.size == 1 &&
                                ref.returnType == "J"
                            ) {
                                callsStaticPeerLong = true
                            }
                        }
                        if (readsFromId && callsStaticPeerLong) {
                            blockedFromChatIdMethodName = m.name
                        }
                    }
                }
            }

            // B2. Patch ChatActivity.updateBottomOverlay(Z)V (Gift, Suggest, Mute protection)
            val caDef = chatActivityClsDef
            if (caDef != null && updateBottomOverlayMName.isNotEmpty()) {
                val mutCa = mutableClassDefBy(caDef)
                val fdM = mutCa.methods.firstOrNull {
                    it.name == updateBottomOverlayMName &&
                        it.parameters.size == 1 &&
                        it.parameters[0].type == "Z" &&
                        it.returnType == "V"
                }
                val fdImpl = fdM?.implementation
                if (fdM != null && fdImpl != null) {
                    val insns = fdImpl.instructions.toList()
                    val edits = mutableListOf<Pair<Int, String>>()

                    // Resolve ChatActivity.currentChat field (type == chatTypeDesc)
                    for (insn in insns) {
                        val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        if (fr != null && fr.definingClass == caDef.type && fr.type == chatTypeDesc) {
                            blockedChatFieldName = fr.name
                            break
                        }
                    }

                    // Resolve bottomOverlayChatText (first iget-object followed immediately by if-eqz)
                    var bottomBtnField: FieldReference? = null
                    for (i in 0 until minOf(12, insns.size - 1)) {
                        if (insns[i].opcode == Opcode.IGET_OBJECT && insns[i + 1].opcode == Opcode.IF_EQZ) {
                            val fr = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                            val regA = (insns[i] as TwoRegisterInstruction).registerA
                            if (fr != null && fr.definingClass == caDef.type && regA < 16) {
                                bottomBtnField = fr
                                edits.add(
                                    (i + 2) to "invoke-static {v$regA}, $HOOKS_CLASS->resetChannelBottomButton(Landroid/view/View;)V",
                                )
                                break
                            }
                        }
                    }

                    // Gift & Suggest button hooks
                    for ((idx, insn) in insns.withIndex()) {
                        if (insn.opcode == Opcode.IGET_BOOLEAN) {
                            val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            val regA = (insn as TwoRegisterInstruction).registerA
                            if (fr != null && regA < 16) {
                                if (fr.name == "stargifts_available" && fr.type == "Z") {
                                    edits.add(
                                        (idx + 1) to """
                                        invoke-static {v$regA}, $HOOKS_CLASS->filterChannelGiftButton(Z)Z
                                        move-result v$regA
                                        """.trimIndent(),
                                    )
                                    chGiftHookCount++
                                } else if (fr.name == "broadcast_messages_allowed" && fr.type == "Z") {
                                    edits.add(
                                        (idx + 1) to """
                                        invoke-static {v$regA}, $HOOKS_CLASS->filterChannelSuggestButton(Z)Z
                                        move-result v$regA
                                        """.trimIndent(),
                                    )
                                    chSuggestHookCount++
                                }
                            }
                        }
                    }

                    // Mute / Unmute / "Added to chats" button protection hooks
                    if (bottomBtnField != null) {
                        val mutedStrIdx = insns.indexOfFirst {
                            ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "_muted"
                        }
                        if (mutedStrIdx >= 0) {
                            // Branch 1: "Added to chats" (first setEnabled on bottomBtnField within 30 insns after "_muted")
                            var branch1End = -1
                            for (i in mutedStrIdx until minOf(insns.size, mutedStrIdx + 30)) {
                                if (insns[i].opcode == Opcode.IGET_OBJECT) {
                                    val fr = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                                    if (fr != null && fr.definingClass == bottomBtnField.definingClass && fr.name == bottomBtnField.name) {
                                        val btnReg = (insns[i] as TwoRegisterInstruction).registerA
                                        for (j in i + 1 until minOf(insns.size, i + 8)) {
                                            val mr = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference
                                            if (mr != null && mr.definingClass == "Landroid/view/View;" && mr.name == "setEnabled") {
                                                if (btnReg < 16) {
                                                    edits.add(
                                                        (j + 1) to "invoke-static {v$btnReg}, $HOOKS_CLASS->applyChannelMuteProtection(Landroid/view/View;)V",
                                                    )
                                                    chMuteHookCount++
                                                    branch1End = j
                                                }
                                                break
                                            }
                                        }
                                        if (branch1End >= 0) break
                                    }
                                }
                            }
                            // Branch 2: classic Mute / Unmute (after isDialogMuted(JJ<chatType>;)Z following branch1End)
                            if (branch1End >= 0 && chatTypeDesc.isNotEmpty()) {
                                var isMutedCallIdx = -1
                                for (i in branch1End + 1 until minOf(insns.size, branch1End + 25)) {
                                    val mr = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
                                    if (mr != null &&
                                        mr.returnType == "Z" &&
                                        mr.parameterTypes.size == 3 &&
                                        mr.parameterTypes[0].toString() == "J" &&
                                        mr.parameterTypes[1].toString() == "J" &&
                                        mr.parameterTypes[2].toString() == chatTypeDesc
                                    ) {
                                        isMutedCallIdx = i
                                        break
                                    }
                                }
                                if (isMutedCallIdx >= 0) {
                                    var found2 = 0
                                    for (i in isMutedCallIdx + 1 until minOf(insns.size, isMutedCallIdx + 35)) {
                                        if (insns[i].opcode == Opcode.IGET_OBJECT) {
                                            val fr = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                                            if (fr != null && fr.definingClass == bottomBtnField.definingClass && fr.name == bottomBtnField.name) {
                                                val btnReg = (insns[i] as TwoRegisterInstruction).registerA
                                                if (i + 1 < insns.size) {
                                                    val mr = (insns[i + 1] as? ReferenceInstruction)?.reference as? MethodReference
                                                    if (mr != null && mr.definingClass == "Landroid/view/View;" && mr.name == "setEnabled" && btnReg < 16) {
                                                        edits.add(
                                                            (i + 2) to "invoke-static {v$btnReg}, $HOOKS_CLASS->applyChannelMuteProtection(Landroid/view/View;)V",
                                                        )
                                                        chMuteHookCount++
                                                        found2++
                                                        if (found2 >= 2) break
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Apply all fd(Z)V edits in strictly descending instruction index order
                    for ((idx, smali) in edits.sortedByDescending { it.first }) {
                        fdM.addInstructions(idx, smali)
                    }
                }

                // C2. Resolve MessagesController.blockedPeers field from ChatActivity
                for (m in mutCa.methods) {
                    if (blockedPeersFieldName.isNotEmpty()) break
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    for ((i, insn) in insns.withIndex()) {
                        if (insn.opcode == Opcode.IGET_OBJECT) {
                            val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            if (fr != null &&
                                fr.type == "Lorg/telegram/messenger/support/LongSparseIntArray;" &&
                                fr.definingClass != caDef.type
                            ) {
                                val hasIndexOfKey = (i + 1 until minOf(insns.size, i + 10)).any { j ->
                                    val mr = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference
                                    mr != null &&
                                        mr.definingClass == "Lorg/telegram/messenger/support/LongSparseIntArray;" &&
                                        mr.name == "indexOfKey"
                                }
                                if (hasIndexOfKey) {
                                    blockedPeersFieldName = fr.name
                                    break
                                }
                            }
                        }
                    }
                }

                // C3. Hook ChatActivity.processLoadedMessages([Ljava/lang/Object;)V & didReceivedNotification(II[Ljava/lang/Object;)V
                if (blockedChatFieldName.isNotEmpty() && blockedPeersFieldName.isNotEmpty() && blockedFromChatIdMethodName.isNotEmpty()) {
                    // C3a. processLoadedMessages
                    val b6M = mutCa.methods.firstOrNull { m ->
                        m.parameters.size == 1 &&
                            m.parameters[0].type == "[Ljava/lang/Object;" &&
                            m.returnType == "V" &&
                            m.implementation?.instructions?.any {
                                val fr = (it as? ReferenceInstruction)?.reference as? FieldReference
                                fr != null && fr.name == "classGuid"
                            } == true
                    }
                    if (b6M?.implementation != null) {
                        val insns = b6M.implementation!!.instructions.toList()
                        val first = insns.firstOrNull()
                        val thisReg = if (first != null && (first.opcode == Opcode.MOVE_OBJECT_FROM16 || first.opcode == Opcode.MOVE_OBJECT)) {
                            (first as TwoRegisterInstruction).registerA
                        } else {
                            -1
                        }
                        val castIdx = insns.indexOfFirst {
                            it.opcode == Opcode.CHECK_CAST &&
                                ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type == "Ljava/util/ArrayList;"
                        }
                        if (thisReg in 0..15 && castIdx >= 0) {
                            val listReg = (insns[castIdx] as OneRegisterInstruction).registerA
                            if (listReg in 0..15) {
                                b6M.addInstructions(
                                    castIdx + 1,
                                    """
                                    invoke-static {v$thisReg, v$listReg}, $HOOKS_CLASS->filterBlockedGroupMessages(Ljava/lang/Object;Ljava/util/ArrayList;)Ljava/util/ArrayList;
                                    move-result-object v$listReg
                                    """.trimIndent(),
                                )
                                blockedHookCount++
                            }
                        }
                    }

                    // C3b. didReceivedNotification (didReceiveNewMessages)
                    val drnM = mutCa.methods.firstOrNull { m ->
                        m.name == "didReceivedNotification" &&
                            m.parameters.size == 3 &&
                            m.parameters[2].type == "[Ljava/lang/Object;"
                    }
                    if (drnM?.implementation != null) {
                        val insns = drnM.implementation!!.instructions.toList()
                        val first = insns.firstOrNull()
                        val thisReg = if (first != null && (first.opcode == Opcode.MOVE_OBJECT_FROM16 || first.opcode == Opcode.MOVE_OBJECT)) {
                            (first as TwoRegisterInstruction).registerA
                        } else {
                            -1
                        }
                        if (thisReg in 0..15) {
                            for ((idx, insn) in insns.withIndex()) {
                                if (insn.opcode == Opcode.CHECK_CAST &&
                                    ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type == "Ljava/util/ArrayList;"
                                ) {
                                    val precededByLongVal = (maxOf(0, idx - 6) until idx).any { j ->
                                        val mr = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference
                                        mr != null && mr.definingClass == "Ljava/lang/Long;" && mr.name == "longValue"
                                    }
                                    if (precededByLongVal) {
                                        val listReg = (insn as OneRegisterInstruction).registerA
                                        if (listReg in 0..15) {
                                            drnM.addInstructions(
                                                idx + 1,
                                                """
                                                invoke-static {v$thisReg, v$listReg}, $HOOKS_CLASS->filterBlockedGroupMessages(Ljava/lang/Object;Ljava/util/ArrayList;)Ljava/util/ArrayList;
                                                move-result-object v$listReg
                                                """.trimIndent(),
                                            )
                                            blockedHookCount++
                                            break
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val stage53Summary = "forum=${forumTabsHookCount}+${forumAsMsgHookCount},ch=${chMuteHookCount}/${chGiftHookCount}/${chSuggestHookCount},blocked=${blockedHookCount}"
            val packedStage53 = "$stage53Summary|$blockedChatFieldName|$blockedPeersFieldName|$blockedFromChatIdMethodName"

            mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                """
                const-string v0, "$packedLpBridge"
                invoke-static {v0}, $LONG_POSTS_CLASS->registerBridge(Ljava/lang/String;)V
                const-string v0, "$stickersBridgeStatus"
                invoke-static {v0}, $HOOKS_CLASS->registerStickersBridge(Ljava/lang/String;)V
                const-string v0, "$sysFontBridgeStatus"
                invoke-static {v0}, $HOOKS_CLASS->registerSystemFontBridge(Ljava/lang/String;)V
                const-string v0, "$packedStage53"
                invoke-static {v0}, $HOOKS_CLASS->registerStage53Bridge(Ljava/lang/String;)V
                const-string v0, "$qolBridgeStatus|$chatScrollMethodName|$pinnedBridgeExtra"
                invoke-static {v0}, $INPUT_TOOLS_CLASS->registerQolBridge(Ljava/lang/String;)V
                const-string v0, "notif_hooks=$notifIconHookCount,reset_guard=$iconResetGuardStatus"
                invoke-static {v0}, $ICONS_CLASS->registerBridge(Ljava/lang/String;)V
                const-string v0, "$searchFilterMeta"
                invoke-static {v0}, $SEARCH_FILTER_CLASS->registerMeta(Ljava/lang/String;)V
                """.trimIndent(),
            )
        }

    }
}


