package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val LOCAL_PREMIUM_HOOKS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramHooks;"

@Suppress("unused")
val localTelegramPremiumPatch = bytecodePatch(
    name = "Local Telegram Premium",
    description = "Unlocks client-side Telegram Premium features (native top channel/chat translation bar with fast staged batching, optional translation of own outgoing messages, Premium app icons, and local UI options). Enabled by default when patching, while toggles start OFF and must be enabled manually in VortexGram Settings. Server-side features (4 GB uploads, voice transcription, public badge, >10 folders) remain enforced by Telegram servers.",
    default = true,
) {
    compatibleWith(TELEGRAM_COMPAT)
    dependsOn(vortexGramCorePatch)

    execute {
        // 1. Mark patch as present inside ApplicationLoader.onCreate()V so Settings shows the toggles
        val appLoaderDef = classDefByOrNull("Lorg/telegram/messenger/a;")
            ?: classDefByOrNull("Lorg/telegram/messenger/ApplicationLoader;")
            ?: error("ApplicationLoader class not found")
        mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        }?.addInstructions(
            0,
            "invoke-static {}, $LOCAL_PREMIUM_HOOKS_CLASS->markLocalPremiumPatched()V",
        )

        // 2. Dynamically locate UserConfig ("userconfig") and its isPremium()Z method reading TLRPC$User.premium
        //    This keeps Telegram's native top "Translate" bar active in channels/chats without forcing
        //    background auto-translation across every unopened/unrequested foreign chat.
        var userConfigType: String? = null
        var isPremiumMethodName: String? = null
        classDefForEach { cls ->
            if (userConfigType != null) return@classDefForEach
            val hasUserConfigAnchor = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "userconfig"
                } == true
            }
            if (!hasUserConfigAnchor) return@classDefForEach

            val premMethod = cls.methods.firstOrNull { m ->
                m.parameters.isEmpty() &&
                    m.returnType == "Z" &&
                    m.implementation?.instructions?.any { insn ->
                        insn.opcode == Opcode.IGET_BOOLEAN &&
                            ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let { ref ->
                                ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}User;" &&
                                    ref.name == "premium" &&
                                    ref.type == "Z"
                            } == true
                    } == true
            }
            if (premMethod != null) {
                userConfigType = cls.type
                isPremiumMethodName = premMethod.name
            }
        }

        if (userConfigType != null && isPremiumMethodName != null) {
            val isPremMethod = mutableClassDefBy(userConfigType!!).methods.firstOrNull {
                it.name == isPremiumMethodName && it.parameters.isEmpty() && it.returnType == "Z"
            }
            val insns = isPremMethod?.implementation?.instructions?.toList()
            if (isPremMethod != null && insns != null) {
                val igetIdx = insns.indexOfFirst { insn ->
                    insn.opcode == Opcode.IGET_BOOLEAN &&
                        ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let { ref ->
                            ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}User;" &&
                                ref.name == "premium" &&
                                ref.type == "Z"
                        } == true
                }
                if (igetIdx >= 0) {
                    val reg = (insns[igetIdx] as TwoRegisterInstruction).registerA
                    isPremMethod.addInstructions(
                        igetIdx + 1,
                        """
                        if-nez v$reg, :vg_already_prem
                        invoke-static {}, $LOCAL_PREMIUM_HOOKS_CLASS->isLocalPremiumEnabled()Z
                        move-result v$reg
                        :vg_already_prem
                        nop
                        """.trimIndent(),
                    )
                }
            }
        }

        // 3. Dynamically locate TranslateController ("translate_chat_button"):
        //    (a) Optimize auto-translate batch size from 20 (0x14) down to 6 (0x6) messages per request
        //        so visible messages translate rapidly in small staged packets instead of stalling.
        //    (b) Hook isTranslatable(MessageObject) so the optional "Translate my messages" toggle
        //        allows translating the user's own outgoing messages in channels, groups, and chats.
        var translateCtrlType: String? = null
        classDefForEach { cls ->
            if (translateCtrlType != null) return@classDefForEach
            val hasTranslateAnchor = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "translate_chat_button"
                } == true
            }
            if (hasTranslateAnchor) {
                translateCtrlType = cls.type
            }
        }

        if (translateCtrlType != null) {
            val mTranslateCtrl = mutableClassDefBy(translateCtrlType!!)

            // (a) Stage batch size 20 -> 3 and char cap 25000 (0x61a8) -> 4000 (0xfa0)
            //     so the first visible screen of a newly opened channel translates quickly in light packets.
            for (m in mTranslateCtrl.methods) {
                val insns = m.implementation?.instructions?.toList() ?: continue
                for (i in insns.indices) {
                    val lit = insns[i] as? WideLiteralInstruction ?: continue
                    if (lit.wideLiteral == 0x61a8L &&
                        (lit.opcode == Opcode.CONST_16 || lit.opcode == Opcode.CONST)
                    ) {
                        val charReg = (lit as OneRegisterInstruction).registerA
                        m.replaceInstruction(i, "const/16 v$charReg, 0xfa0")
                        val end = minOf(insns.size - 1, i + 15)
                        for (j in (i + 1)..end) {
                            val batchInsn = insns[j]
                            if (batchInsn is WideLiteralInstruction &&
                                batchInsn.wideLiteral == 0x14L &&
                                (batchInsn.opcode == Opcode.CONST_16 || batchInsn.opcode == Opcode.CONST)
                            ) {
                                val reg = (batchInsn as OneRegisterInstruction).registerA
                                m.replaceInstruction(j, "const/16 v$reg, 0x3")
                                break
                            }
                        }
                    }
                }
            }

            // (b) Hook TranslateController.isTranslatable(MessageObject) to optionally include own outgoing messages
            val isTranslatableMethod = mTranslateCtrl.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.returnType == "Z" &&
                    m.implementation?.instructions?.let { mInsns ->
                        val hasWidget = mInsns.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference
                            ref is TypeReference && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}TL_messageMediaWidget;"
                        }
                        val hasVoiceTrans = mInsns.any { insn ->
                            insn.opcode == Opcode.IGET_BOOLEAN &&
                                ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let { ref ->
                                    ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Message;" &&
                                        ref.name == "voiceTranscriptionOpen" &&
                                        ref.type == "Z"
                                } == true
                        }
                        hasWidget && hasVoiceTrans
                    } == true
            }

            val transInsns = isTranslatableMethod?.implementation?.instructions?.toList()
            if (isTranslatableMethod != null && transInsns != null) {
                // First zero-arg boolean virtual call on MessageObject is isOutOwner()Z
                val outCallIdx = transInsns.indexOfFirst { insn ->
                    insn.opcode == Opcode.INVOKE_VIRTUAL &&
                        ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.let { ref ->
                            ref.parameterTypes.isEmpty() && ref.returnType == "Z"
                        } == true
                }
                if (outCallIdx >= 0 && outCallIdx + 1 < transInsns.size &&
                    transInsns[outCallIdx + 1].opcode == Opcode.MOVE_RESULT
                ) {
                    val reg = (transInsns[outCallIdx + 1] as OneRegisterInstruction).registerA
                    if (reg in 0..15) {
                        isTranslatableMethod.addInstructions(
                            outCallIdx + 2,
                            """
                            if-eqz v$reg, :vg_not_own_msg
                            invoke-static {}, $LOCAL_PREMIUM_HOOKS_CLASS->shouldTranslateOwnMessages()Z
                            move-result v$reg
                            xor-int/lit8 v$reg, v$reg, 0x1
                            :vg_not_own_msg
                            nop
                            """.trimIndent(),
                        )
                    }
                }
            }
        }
    }
}
