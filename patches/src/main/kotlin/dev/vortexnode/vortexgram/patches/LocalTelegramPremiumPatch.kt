package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val LOCAL_PREMIUM_HOOKS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramHooks;"

@Suppress("unused")
val localTelegramPremiumPatch = bytecodePatch(
    name = "Local Telegram Premium",
    description = "Unlocks client-side Telegram Premium features (whole-chat native auto-translation respecting language exclusions, Premium app icons, and local UI options). Enabled by default when patching, while the switch starts OFF and must be enabled manually in VortexGram Settings. Server-side features (4 GB uploads, voice transcription, public badge, >10 folders) remain enforced by Telegram servers.",
    default = true,
) {
    compatibleWith(TELEGRAM_COMPAT)
    dependsOn(vortexGramCorePatch)

    execute {
        // 1. Mark patch as present inside ApplicationLoader.onCreate()V so Settings shows the toggle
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
                    // Zero extra registers: inject after reading user.premium into v$reg (boolean)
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

        // 3. Auto-enable native whole-chat/channel auto-translation for translatable dialogs
        //    (already filtered by TranslateController against user's "Do Not Translate" list)
        //    when Local Telegram Premium is enabled, while still respecting per-chat "Show Original".
        var translateCtrlType: String? = null
        var autoTranslateMethodName: String? = null
        classDefForEach { cls ->
            if (translateCtrlType != null) return@classDefForEach
            val hasTranslateAnchor = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "translate_chat_button"
                } == true
            }
            if (!hasTranslateAnchor) return@classDefForEach

            val targetMethod = cls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "J" &&
                    m.returnType == "Z" &&
                    m.implementation?.instructions?.let { mInsns ->
                        val readsAutoTrans = mInsns.any { insn ->
                            insn.opcode == Opcode.IGET_BOOLEAN &&
                                ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let { ref ->
                                    ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Chat;" &&
                                        ref.name == "autotranslation" &&
                                        ref.type == "Z"
                                } == true
                        }
                        val callsDialogTranslatable = mInsns.any { insn ->
                            insn.opcode == Opcode.INVOKE_VIRTUAL &&
                                ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.let { ref ->
                                    ref.definingClass == cls.type &&
                                        ref.parameterTypes.size == 1 &&
                                        ref.parameterTypes[0].toString() == "J" &&
                                        ref.returnType == "Z"
                                } == true
                        }
                        readsAutoTrans && callsDialogTranslatable
                    } == true
            }
            if (targetMethod != null) {
                translateCtrlType = cls.type
                autoTranslateMethodName = targetMethod.name
            }
        }

        if (translateCtrlType != null && autoTranslateMethodName != null) {
            val autoTransMethod = mutableClassDefBy(translateCtrlType!!).methods.firstOrNull {
                it.name == autoTranslateMethodName &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "J" &&
                    it.returnType == "Z"
            }
            val insns = autoTransMethod?.implementation?.instructions?.toList()
            if (autoTransMethod != null && insns != null) {
                // The final `return v1` is reached ONLY when isDialogTranslatable(dialogId) == true
                // (foreign language not in user's "Do Not Translate" list) and chat.autotranslation is false/null.
                val lastReturnIdx = insns.indexOfLast { it.opcode == Opcode.RETURN }
                if (lastReturnIdx > 0) {
                    val reg = (insns[lastReturnIdx] as OneRegisterInstruction).registerA
                    autoTransMethod.addInstructions(
                        lastReturnIdx,
                        """
                        invoke-static {}, $LOCAL_PREMIUM_HOOKS_CLASS->isLocalPremiumEnabled()Z
                        move-result v$reg
                        """.trimIndent(),
                    )
                }
            }
        }
    }
}
