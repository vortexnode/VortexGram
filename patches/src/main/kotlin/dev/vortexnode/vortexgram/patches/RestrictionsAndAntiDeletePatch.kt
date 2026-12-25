package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val RESTRICTIONS_HOOKS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramHooks;"

@Suppress("unused")
val restrictionsAndAntiDeletePatch = bytecodePatch(
    name = "Restrictions & Anti-Delete",
    description = "Bypasses channel and group content restrictions (copy, save media, forward), allows screenshots everywhere (strips FLAG_SECURE), and disables screenshot notifications. Enabled by default when patching; individual toggles start OFF in VortexGram Settings.",
    default = true,
) {
    compatibleWith(TELEGRAM_COMPAT)
    dependsOn(vortexGramCorePatch)

    execute {
        // 1. Mark patch as present inside ApplicationLoader.onCreate()V so Settings shows its toggles
        val appLoaderDef = classDefByOrNull("Lorg/telegram/messenger/a;")
            ?: classDefByOrNull("Lorg/telegram/messenger/ApplicationLoader;")
            ?: error("ApplicationLoader class not found")
        mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        }?.addInstructions(
            0,
            "invoke-static {}, $RESTRICTIONS_HOOKS_CLASS->markRestrictionsPatched()V",
        )

        // 2. Disable screenshot notifications (SendMessagesHelper.sendScreenshotMessage)
        var screenshotHelperType: String? = null
        var screenshotMethodName: String? = null
        classDefForEach { cls ->
            if (screenshotHelperType != null) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                method.parameters.size == 3 &&
                    method.parameters[0].type == "J" &&
                    method.parameters[2].type == "Z" &&
                    method.returnType == "Z" &&
                    method.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is TypeReference && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}TL_messages_sendScreenshotNotification;"
                    } == true
            }
            if (m != null) {
                screenshotHelperType = cls.type
                screenshotMethodName = m.name
            }
        }
        if (screenshotHelperType != null && screenshotMethodName != null) {
            mutableClassDefBy(screenshotHelperType!!).methods.firstOrNull {
                it.name == screenshotMethodName &&
                    it.parameters.size == 3 &&
                    it.parameters[0].type == "J" &&
                    it.parameters[2].type == "Z" &&
                    it.returnType == "Z"
            }?.addInstructions(
                0,
                """
                invoke-static {}, $RESTRICTIONS_HOOKS_CLASS->shouldBlockScreenshotNotification()Z
                move-result v0
                if-eqz v0, :vg_allow_ss
                const/4 v0, 0x0
                return v0
                :vg_allow_ss
                nop
                """.trimIndent(),
            )
        }

        // 3. Allow screenshots everywhere (strip WindowManager.LayoutParams.FLAG_SECURE = 0x2000)
        val secureTargets = mutableListOf<Pair<String, String>>()
        classDefForEach { cls ->
            if (cls.type.startsWith("Ldev/vortexnode/vortexgram/")) return@classDefForEach
            for (m in cls.methods) {
                val insns = m.implementation?.instructions?.toList() ?: continue
                var hasFlagSecure = false
                var hasWindowFlags = false
                for (insn in insns) {
                    if (insn is WideLiteralInstruction && insn.wideLiteral == 0x2000L) {
                        hasFlagSecure = true
                    }
                    val ref = (insn as? ReferenceInstruction)?.reference
                    if (ref is MethodReference && ref.definingClass == "Landroid/view/Window;" &&
                        (ref.name == "setFlags" || ref.name == "addFlags")
                    ) {
                        hasWindowFlags = true
                    }
                }
                if (hasFlagSecure && hasWindowFlags) {
                    secureTargets.add(cls.type to m.name)
                }
            }
        }
        val secureByClass = secureTargets.groupBy({ it.first }, { it.second })
        for ((clsType, methodNames) in secureByClass) {
            val mCls = mutableClassDefBy(clsType)
            val nameSet = methodNames.toSet()
            for (m in mCls.methods) {
                if (m.name !in nameSet) continue
                val insns = m.implementation?.instructions?.toList() ?: continue
                val sites = mutableListOf<Pair<Int, Int>>()
                for (k in insns.indices) {
                    val ref = (insns[k] as? ReferenceInstruction)?.reference
                    if (ref is MethodReference && ref.definingClass == "Landroid/view/Window;" &&
                        (ref.name == "setFlags" || ref.name == "addFlags")
                    ) {
                        val fi = insns[k] as? FiveRegisterInstruction ?: continue
                        val flagsReg = fi.registerD
                        if (flagsReg in 0..15) {
                            sites.add(k to flagsReg)
                        }
                    }
                }
                for ((idx, flagsReg) in sites.sortedByDescending { it.first }) {
                    m.addInstructions(
                        idx,
                        """
                        invoke-static {v$flagsReg}, $RESTRICTIONS_HOOKS_CLASS->filterWindowFlags(I)I
                        move-result v$flagsReg
                        """.trimIndent(),
                    )
                }
            }
        }

        // 4. Bypass channel/group content restrictions (TLRPC$Chat.noforwards & TLRPC$Message.noforwards)
        //    Hooks every UI/controller read (IGET_BOOLEAN) outside tgnet serialization and admin channel editor,
        //    using zero extra registers and reverting instantly when the user toggles the setting OFF.
        val noForwardsTargets = mutableListOf<Pair<String, String>>()
        classDefForEach { cls ->
            val t = cls.type
            if (t.startsWith("Ldev/vortexnode/vortexgram/") ||
                t.startsWith("Lorg/telegram/tgnet/") ||
                t.contains("ChatEditActivity") ||
                t.contains("ChannelCreateActivity")
            ) return@classDefForEach

            for (m in cls.methods) {
                val insns = m.implementation?.instructions ?: continue
                val readsNoForwards = insns.any { insn ->
                    insn.opcode == Opcode.IGET_BOOLEAN &&
                        ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let { ref ->
                            ref.name == "noforwards" &&
                                ref.type == "Z" &&
                                (ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Chat;" ||
                                    ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Message;")
                        } == true
                }
                if (readsNoForwards) {
                    noForwardsTargets.add(t to m.name)
                }
            }
        }
        val nfByClass = noForwardsTargets.groupBy({ it.first }, { it.second })
        for ((clsType, methodNames) in nfByClass) {
            val mCls = mutableClassDefBy(clsType)
            val nameSet = methodNames.toSet()
            for (m in mCls.methods) {
                if (m.name !in nameSet) continue
                val insns = m.implementation?.instructions?.toList() ?: continue
                val sites = mutableListOf<Pair<Int, Int>>()
                for (k in insns.indices) {
                    val insn = insns[k]
                    if (insn.opcode == Opcode.IGET_BOOLEAN) {
                        val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                        if (ref.name == "noforwards" &&
                            ref.type == "Z" &&
                            (ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Chat;" ||
                                ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Message;")
                        ) {
                            val reg = (insn as TwoRegisterInstruction).registerA
                            if (reg in 0..15) {
                                sites.add(k to reg)
                            }
                        }
                    }
                }
                for ((idx, reg) in sites.sortedByDescending { it.first }) {
                    m.addInstructions(
                        idx + 1,
                        """
                        if-eqz v$reg, :vg_nf_ok_$idx
                        invoke-static {}, $RESTRICTIONS_HOOKS_CLASS->shouldBypassRestrictions()Z
                        move-result v$reg
                        xor-int/lit8 v$reg, v$reg, 0x1
                        :vg_nf_ok_$idx
                        nop
                        """.trimIndent(),
                    )
                }
            }
        }
    }
}
