package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val LOCAL_PREMIUM_HOOKS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramHooks;"

@Suppress("unused")
val localTelegramPremiumPatch = bytecodePatch(
    name = "Local Telegram Premium",
    description = "Client-side Telegram Premium features (toggles start OFF):\n• Native top chat & channel translation bar (8-message batching + instant fallback)\n• Optional translation of own outgoing messages\n• Premium app icons & local Premium UI options\nNote: Server-side limits (4 GB uploads, voice transcription, badge, >10 folders) stay enforced by Telegram.",
    default = true,
) {
    compatibleWith(TELEGRAM_COMPAT)
    dependsOn(vortexGramCorePatch)

    execute {
        // 1. Mark patch as present inside ApplicationLoader.onCreate()V so Settings shows the toggles
        val appLoaderDef = findApplicationLoaderDef()
        mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        }?.addInstructions(
            0,
            "invoke-static {}, $LOCAL_PREMIUM_HOOKS_CLASS->markLocalPremiumPatched()V",
        )

        // 2. Dynamically locate UserConfig ("userconfig") and its isPremium()Z method reading TLRPC$User.premium
        //    This keeps Telegram's native top "Translate" bar active in channels/chats without forcing
        //    background auto-translation across every unopened/unrequested foreign chat.
        val tlUserType = findTlUserType()
        val tlTranslateTextType = findTlTranslateTextType()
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
                                ref.definingClass == tlUserType &&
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
                            ref.definingClass == tlUserType &&
                                ref.name == "premium" &&
                                ref.type == "Z"
                        } == true
                }
                if (igetIdx >= 0) {
                    val reg = (insns[igetIdx] as TwoRegisterInstruction).registerA
                    isPremMethod.addInstructions(
                        igetIdx + 1,
                        """
                        invoke-static {v$reg}, $LOCAL_PREMIUM_HOOKS_CLASS->resolveLocalPremium(Z)Z
                        move-result v$reg
                        """.trimIndent(),
                    )
                }
            }
        }

        // 3. Dynamically locate TranslateController ("translate_chat_button"):
        //    Keep Telegram's native 20-message (0x14) / 25000-char (0x61a8) batching intact so channels
        //    translate in minimal RPCs without triggering server-side FLOOD_WAIT, and hook
        //    isTranslatable(MessageObject) so the optional "Translate my messages" toggle works.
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

            // Restore stabilized 8-message batch cap (0x14 -> 0x8) in ALL TranslateController batching methods
            // (both text-batch and message-batch methods contain 0x61a8 + 0x14)
            mTranslateCtrl.methods.filter { m ->
                m.implementation?.instructions?.any { insn ->
                    (insn as? NarrowLiteralInstruction)?.narrowLiteral == 0x61a8
                } == true &&
                    m.implementation?.instructions?.any { insn ->
                        (insn as? NarrowLiteralInstruction)?.narrowLiteral == 0x14
                    } == true
            }.forEach { batchMethod ->
                val batchInsns = batchMethod.implementation?.instructions?.toList() ?: return@forEach
                val limitIdx = batchInsns.indexOfFirst { insn ->
                    (insn as? NarrowLiteralInstruction)?.narrowLiteral == 0x14
                }
                if (limitIdx >= 0) {
                    val reg = (batchInsns[limitIdx] as OneRegisterInstruction).registerA
                    if (reg in 0..15) {
                        batchMethod.replaceInstruction(limitIdx, "const/16 v$reg, 0x8")
                    }
                }
            }

            // Hook TranslateController.isTranslatable(MessageObject) to optionally include own outgoing messages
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

        // 4. Route Local Premium auto-translate directly to Telegram's built-in "alternative"
        //    translator (Google Translate translate.googleapis.com/translate_a/single?client=gtx),
        //    matching how Nekogram/exteraGram/Cherrygram provide instant, quota-free chat translation
        //    without Telegram's server-side Premium checks or peer+id stalls.
        var hookedAltTranslate = false
        classDefForEach { cls ->
            if (hookedAltTranslate) return@classDefForEach
            val targetM = cls.methods.firstOrNull { m ->
                val mInsns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
                val hasAlt = mInsns.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "alternative" }
                val hasSys = mInsns.any { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "system" }
                val hasReq = mInsns.any { ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type == tlTranslateTextType }
                hasAlt && hasSys && hasReq
            } ?: return@classDefForEach
            val mMut = mutableClassDefBy(cls.type).methods.firstOrNull {
                it.name == targetM.name && it.parameterTypes == targetM.parameterTypes && it.returnType == targetM.returnType
            } ?: return@classDefForEach
            val mInsns = mMut.implementation?.instructions?.toList() ?: return@classDefForEach
            val altIdx = mInsns.indexOfFirst {
                ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "alternative"
            }
            if (altIdx >= 0) {
                for (j in (altIdx + 1) until minOf(mInsns.size, altIdx + 6)) {
                    if (mInsns[j].opcode == Opcode.MOVE_RESULT) {
                        val eqReg = (mInsns[j] as? OneRegisterInstruction)?.registerA ?: -1
                        if (eqReg in 0..15) {
                            mMut.addInstructions(
                                j + 1,
                                """
                                if-nez v$eqReg, :vg_alt_direct_ready
                                invoke-static {}, $LOCAL_PREMIUM_HOOKS_CLASS->shouldUseAltTranslateNow()Z
                                move-result v$eqReg
                                :vg_alt_direct_ready
                                nop
                                """.trimIndent(),
                            )
                            hookedAltTranslate = true
                        }
                        break
                    }
                }
            }
        }

        // 5. Keep Telegram's free on-device voice transcription (DictationAsr / TinyASR) active by default
        //    when Local Premium is enabled on a non-Premium account (without overriding real paid Premium users).
        var hookedDictationAsr = false
        classDefForEach { cls ->
            if (hookedDictationAsr) return@classDefForEach
            if (!cls.type.endsWith("/DictationAsr;")) return@classDefForEach
            val asrMethod = cls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "I" &&
                    m.returnType == "Z" &&
                    m.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "asr_local_premium"
                    } == true
            } ?: return@classDefForEach
            val mMut = mutableClassDefBy(cls.type).methods.firstOrNull {
                it.name == asrMethod.name && it.parameterTypes == asrMethod.parameterTypes && it.returnType == asrMethod.returnType
            } ?: return@classDefForEach
            mMut.addInstructions(
                0,
                """
                invoke-static {}, $LOCAL_PREMIUM_HOOKS_CLASS->shouldForceLocalTranscription()Z
                move-result v0
                if-eqz v0, :vg_orig_asr_mode
                const/4 v0, 0x1
                return v0
                :vg_orig_asr_mode
                nop
                """.trimIndent(),
            )
            hookedDictationAsr = true
        }

        // 6. Suppress server-only Saved Messages tag-picker bar ("You can add a tag to this message")
        //    in BulletinFactory when Local Premium is enabled on a non-Premium account, while keeping
        //    native Saved Messages tag picking 100% intact for real paid Telegram Premium accounts.
        if (userConfigType != null && isPremiumMethodName != null) {
            var bulletinFactoryType: String? = null
            classDefForEach { cls ->
                if (bulletinFactoryType != null) return@classDefForEach
                val hasSavedTagAnchor = cls.methods.any { m ->
                    m.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "SavedTagMessagesTagged"
                    } == true
                }
                if (hasSavedTagAnchor) {
                    bulletinFactoryType = cls.type
                }
            }
            if (bulletinFactoryType != null) {
                val mBulletinFactory = mutableClassDefBy(bulletinFactoryType!!)
                mBulletinFactory.methods.forEach { m ->
                    val mInsns = m.implementation?.instructions?.toList() ?: return@forEach
                    for (i in (mInsns.size - 2) downTo 0) {
                        val insn = mInsns[i]
                        if (insn.opcode == Opcode.INVOKE_VIRTUAL &&
                            mInsns[i + 1].opcode == Opcode.MOVE_RESULT
                        ) {
                            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            if (ref != null &&
                                ref.definingClass == userConfigType &&
                                ref.name == isPremiumMethodName &&
                                ref.parameterTypes.isEmpty() &&
                                ref.returnType == "Z"
                            ) {
                                val reg = (mInsns[i + 1] as OneRegisterInstruction).registerA
                                if (reg in 0..15) {
                                    m.addInstructions(
                                        i + 2,
                                        """
                                        invoke-static {v$reg}, $LOCAL_PREMIUM_HOOKS_CLASS->shouldAllowServerPremiumUi(Z)Z
                                        move-result v$reg
                                        """.trimIndent(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
