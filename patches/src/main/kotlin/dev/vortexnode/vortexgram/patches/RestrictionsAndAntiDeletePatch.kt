package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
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
    description = "Bypasses channel and group content restrictions (copy, save media, forward), allows screenshots everywhere (strips FLAG_SECURE), disables screenshot notifications, and keeps deleted messages with a localized deleted mark. Enabled by default when patching; individual toggles start OFF in VortexGram Settings.",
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

        // 5. Anti-Delete: intercept TL_updateDeleteMessages & TL_updateDeleteChannelMessages in MessagesController
        var msgCtrlType: String? = null
        var processUpdatesMethodName: String? = null
        classDefForEach { cls ->
            if (msgCtrlType != null) return@classDefForEach
            val target = cls.methods.firstOrNull { m ->
                val insns = m.implementation?.instructions ?: return@firstOrNull false
                var hasDelMsg = false
                var hasDelChan = false
                for (insn in insns) {
                    if (insn.opcode == Opcode.IGET_OBJECT) {
                        val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                        if (ref.name == "messages" && ref.type == "Ljava/util/ArrayList;") {
                            if (ref.definingClass == "Lorg/telegram/tgnet/tl/TL_update${'$'}TL_updateDeleteMessages;") {
                                hasDelMsg = true
                            } else if (ref.definingClass == "Lorg/telegram/tgnet/tl/TL_update${'$'}TL_updateDeleteChannelMessages;") {
                                hasDelChan = true
                            }
                        }
                    }
                }
                hasDelMsg && hasDelChan
            }
            if (target != null) {
                msgCtrlType = cls.type
                processUpdatesMethodName = target.name
            }
        }

        if (msgCtrlType != null && processUpdatesMethodName != null) {
            val mCls = mutableClassDefBy(msgCtrlType!!)
            val m = mCls.methods.firstOrNull { it.name == processUpdatesMethodName && it.implementation != null }
            val insns = m?.implementation?.instructions?.toList()
            if (m != null && insns != null) {
                // Collect (indexAfterIget, smaliBlock) and insert in descending index order
                val insertions = mutableListOf<Pair<Int, String>>()
                for (k in insns.indices) {
                    val insn = insns[k]
                    if (insn.opcode != Opcode.IGET_OBJECT) continue
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    if (ref.name != "messages" || ref.type != "Ljava/util/ArrayList;") continue

                    if (ref.definingClass == "Lorg/telegram/tgnet/tl/TL_update${'$'}TL_updateDeleteMessages;") {
                        val msgReg = (insn as TwoRegisterInstruction).registerA
                        if (msgReg in 0..15) {
                            insertions.add(
                                (k + 1) to """
                                invoke-static {v$msgReg}, $RESTRICTIONS_HOOKS_CLASS->filterDeletedMessages(Ljava/util/ArrayList;)Ljava/util/ArrayList;
                                move-result-object v$msgReg
                                """.trimIndent(),
                            )
                        }
                    } else if (ref.definingClass == "Lorg/telegram/tgnet/tl/TL_update${'$'}TL_updateDeleteChannelMessages;") {
                        val msgReg = (insn as TwoRegisterInstruction).registerA
                        // Look back up to 15 instructions for NEG_LONG of channel_id (already holds -channel_id)
                        var chanReg = -1
                        val start = maxOf(0, k - 15)
                        for (j in (k - 1) downTo start) {
                            if (insns[j].opcode == Opcode.NEG_LONG) {
                                chanReg = (insns[j] as TwoRegisterInstruction).registerA
                                break
                            }
                        }
                        if (msgReg in 0..15 && chanReg in 0..14) {
                            insertions.add(
                                (k + 1) to """
                                invoke-static {v$chanReg, v${chanReg + 1}, v$msgReg}, $RESTRICTIONS_HOOKS_CLASS->filterDeletedChannelMessages(JLjava/util/ArrayList;)Ljava/util/ArrayList;
                                move-result-object v$msgReg
                                """.trimIndent(),
                            )
                        }
                    }
                }
                for ((idx, code) in insertions.sortedByDescending { it.first }) {
                    m.addInstructions(idx, code)
                }
            }
        }

        // 6. Anti-Delete UI mark: decorate time string in ChatMessageCell.measureTime (after L3 time formatter)
        var cellType: String? = null
        var measureTimeName: String? = null
        classDefForEach { cls ->
            if (cellType != null) return@classDefForEach
            val isChatMessageCell = cls.methods.any {
                it.name == "getPrimaryMessageObject" && it.parameters.isEmpty()
            }
            if (!isChatMessageCell) return@classDefForEach
            val target = cls.methods.firstOrNull { m ->
                if (m.parameters.size != 1 ||
                    m.parameters[0].type == "Lorg/telegram/tgnet/OutputSerializedData;" ||
                    m.returnType != "V"
                ) return@firstOrNull false
                val insns = m.implementation?.instructions ?: return@firstOrNull false
                var hasVideoPending = false
                var hasViaBusinessBot = false
                for (insn in insns) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    if (ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Message;") {
                        if (ref.name == "video_processing_pending" && ref.type == "Z") hasVideoPending = true
                        if (ref.name == "via_business_bot_id" && ref.type == "J") hasViaBusinessBot = true
                    }
                }
                hasVideoPending && hasViaBusinessBot
            }
            if (target != null) {
                cellType = cls.type
                measureTimeName = target.name
            }
        }

        var timeMarkHooked = false
        if (cellType != null && measureTimeName != null) {
            val mCls = mutableClassDefBy(cellType!!)
            val m = mCls.methods.firstOrNull {
                it.name == measureTimeName && it.parameters.size == 1 && it.returnType == "V"
            }
            val insns = m?.implementation?.instructions?.toList()
            if (m != null && insns != null) {
                for (k in insns.indices) {
                    val insn = insns[k]
                    if (insn.opcode != Opcode.INVOKE_STATIC) continue
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (ref.definingClass != cellType ||
                        ref.returnType != "Ljava/lang/String;" ||
                        ref.parameterTypes.size != 4 ||
                        ref.parameterTypes[2].toString() != "Z" ||
                        ref.parameterTypes[3].toString() != "I"
                    ) continue
                    if (k + 1 >= insns.size || insns[k + 1].opcode != Opcode.MOVE_RESULT_OBJECT) continue

                    // Verify video_processing_pending is read within next 10 instructions
                    val end = minOf(insns.size - 1, k + 10)
                    val followedByVideoPending = (k + 2..end).any { j ->
                        ((insns[j] as? ReferenceInstruction)?.reference as? FieldReference)?.let { fRef ->
                            fRef.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Message;" &&
                                fRef.name == "video_processing_pending"
                        } == true
                    }
                    if (!followedByVideoPending) continue

                    val fi = insn as? FiveRegisterInstruction ?: continue
                    val msgObjReg = fi.registerD
                    val strReg = (insns[k + 1] as OneRegisterInstruction).registerA
                    if (msgObjReg in 0..15 && strReg in 0..15) {
                        m.addInstructions(
                            k + 2,
                            """
                            invoke-static {v$msgObjReg, v$strReg}, $RESTRICTIONS_HOOKS_CLASS->decorateDeletedTimeString(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;
                            move-result-object v$strReg
                            """.trimIndent(),
                        )
                        timeMarkHooked = true
                        break
                    }
                }
            }
        }
        check(timeMarkHooked) {
            "Failed to hook ChatMessageCell.measureTime for Anti-Delete UI mark (cellType=$cellType, method=$measureTimeName)"
        }
    }
}
